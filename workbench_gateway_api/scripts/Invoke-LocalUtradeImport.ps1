[CmdletBinding()]
param([string]$FileDate)
$ErrorActionPreference = 'Stop'

$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$configuration = Join-Path $workspace '.local/rws-processing-20261104/runtime/scheduler.env'
$compose = Join-Path $workspace 'database/rws/daily-processing/server/docker-compose.yml'
$inbox = Join-Path $workspace 'Dropbox/inbound/RWS'
$culture = [Globalization.CultureInfo]::InvariantCulture
$date = ''
$stage = 'CHECK_INPUT'

try {
    if (-not $FileDate) {
        $FileDate = [TimeZoneInfo]::ConvertTimeBySystemTimeZoneId([DateTime]::UtcNow, 'Singapore Standard Time').ToString('yyyy-MM-dd', $culture)
    }
    $parsedDate = [DateTime]::ParseExact($FileDate, 'yyyy-MM-dd', $culture)
    $date = $parsedDate.ToString('yyyy-MM-dd', $culture)
    $file = Join-Path $inbox ('UTRADE_EIP.csv.' + $parsedDate.ToString('yyyyMMdd', $culture))
    if (-not (Test-Path -LiteralPath $inbox -PathType Container)) { throw 'UTRADE inbox is unavailable.' }
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        Write-Output "UTRADE $date NO_FILE"
        exit 0
    }

    $stage = 'READ_FILE'
    Add-Type -AssemblyName Microsoft.VisualBasic
    $rows = New-Object 'System.Collections.Generic.List[object]'
    $stream = [IO.File]::Open($file, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read)
    try {
        $sha = [Security.Cryptography.SHA256]::Create()
        try { $digest = [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-', '').ToLowerInvariant() }
        finally { $sha.Dispose() }
        $stream.Position = 0
        $parser = New-Object Microsoft.VisualBasic.FileIO.TextFieldParser -ArgumentList @($stream, [Text.Encoding]::GetEncoding(1252), $true)
        try {
            $parser.SetDelimiters(',')
            $parser.HasFieldsEnclosedInQuotes = $true
            $parser.TrimWhiteSpace = $false
            while (-not $parser.EndOfData) {
                $fields = $parser.ReadFields()
                if ($fields.Count -ne 6) { throw 'Expected six columns in every UTRADE record.' }
                $rows.Add(@{acctno=$fields[0]; name=$fields[1]; nric=$fields[2]; email=$fields[3]; channel=$fields[4]; ack=$fields[5]})
            }
        } finally { $parser.Dispose() }
    } finally { $stream.Dispose() }

    $stage = 'IMPORT_DATABASE'
    if (-not (Test-Path -LiteralPath $configuration -PathType Leaf)) { throw 'RWS job configuration is missing.' }
    $docker = (Get-Command docker.exe -ErrorAction Stop).Source
    $json = ConvertTo-Json -InputObject ($rows.ToArray()) -Depth 3 -Compress
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($json))
    # COPY keeps raw file contents out of process arguments, SQL text, and job logs.
    $command = @(
        'BEGIN;'
        'CREATE TEMP TABLE utrade_payload(file_date date, digest text, payload text) ON COMMIT DROP;'
        'COPY pg_temp.utrade_payload FROM STDIN;'
        "$date`t$digest`t$encoded"
        '\.'
        "SELECT rws_processing.import_utrade_file(file_date,digest,convert_from(decode(payload,'base64'),'UTF8')::jsonb) FROM pg_temp.utrade_payload;"
        'COMMIT;'
    )
    $previousErrorPreference = $ErrorActionPreference
    try {
        # Compose emits routine progress on stderr. Only its exit code indicates failure.
        $ErrorActionPreference = 'Continue'
        $resultText = $command | & $docker compose --env-file $configuration -p rws-daily-processing -f $compose run --rm --no-deps -T rws-after-gold utrade 2>$null
        $dockerExit = $LASTEXITCODE
    } finally { $ErrorActionPreference = $previousErrorPreference }
    if ($dockerExit -ne 0) { throw 'UTRADE database input failed.' }
    $result = ($resultText -join "`n") | ConvertFrom-Json
    if ($result.status -in @('IMPORTED','ALREADY_IMPORTED')) {
        Write-Output ('UTRADE {0} {1} Gold run {2}, LBUSDT {3}, staged {4}, existing RWS {5}, known-account exceptions {6}, unknown-account exceptions {7}' -f `
            $date, $result.status, $result.gold_run_id, $result.acknowledgment_date, $result.staged_rows, $result.existing_rws, $result.known_exceptions, $result.unknown_exceptions)
        exit 0
    }
    if ($result.status -in @('RWS_PUBLICATION_NOT_READY','FILE_CHANGED')) {
        Write-Output "UTRADE $date $($result.status)"
        exit 1
    }
    throw 'Unexpected UTRADE database result.'
} catch {
    Write-Output "UTRADE $date FAILED $stage"
    exit 1
}
