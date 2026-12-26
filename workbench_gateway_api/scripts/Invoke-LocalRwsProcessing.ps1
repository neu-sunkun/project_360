[CmdletBinding()]
param([string]$NodePath)
$ErrorActionPreference = 'Stop'

# Server orchestration only: PostgreSQL owns every RWS processing rule.
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$configuration = Join-Path $workspace '.local/rws-processing-20261104/runtime/scheduler.env'
$compose = Join-Path $workspace 'database/rws/daily-processing/server/docker-compose.yml'
$logs = Join-Path $PSScriptRoot '../.local/gold-refresh-logs'
try {
    if (-not (Test-Path -LiteralPath $configuration -PathType Leaf)) { throw 'Private RWS job configuration is missing.' }
    if (-not (Test-Path -LiteralPath $compose -PathType Leaf)) { throw 'RWS server job definition is missing.' }
    $docker = (Get-Command docker.exe -ErrorAction Stop).Source
    New-Item -ItemType Directory -Path $logs -Force | Out-Null
    $stamp = [DateTime]::UtcNow.ToString('yyyy-MM-ddTHH-mm-ss-fffZ')
    $outputLog = Join-Path $logs "rws-$stamp-$PID.log"
    $errorLog = Join-Path $logs "rws-$stamp-$PID.stderr.log"
    # Only trusted paths are quoted; no credentials or SQL appear in arguments.
    $arguments = 'compose --env-file "{0}" -p rws-daily-processing -f "{1}" run --rm --no-deps -T rws-after-gold' -f $configuration, $compose
    $recovery = $env:RECOVERY_MISSED_AT
    if ($recovery) {
        $publication = $env:RECOVERY_GOLD_PUBLICATION
        if ($recovery -cnotmatch '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?Z$' -or
            $publication -cnotmatch '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$') { throw 'Invalid recovery parameters.' }
        $arguments += ' recovery {0} {1}' -f $publication, $recovery
    }
    $job = Start-Process -FilePath $docker -ArgumentList $arguments -WindowStyle Hidden `
        -RedirectStandardOutput $outputLog -RedirectStandardError $errorLog -PassThru -Wait
    Write-Output "RWS completed with exit code $($job.ExitCode); log: $outputLog"
    if ($job.ExitCode -ne 0 -or $recovery) { exit $job.ExitCode }

    $shell = Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
    $utrade = & $shell -NoProfile -NonInteractive -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'Invoke-LocalUtradeImport.ps1')
    $utradeExit = $LASTEXITCODE
    Add-Content -LiteralPath $outputLog -Value $utrade
    Write-Output $utrade
    if ($utradeExit -ne 0) { exit $utradeExit }

    $outboundArguments = @('-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass',
        '-File', (Join-Path $PSScriptRoot 'Invoke-LocalRwsOutbound.ps1'))
    if ($NodePath) { $outboundArguments += @('-NodePath', $NodePath) }
    $outbound = & $shell @outboundArguments
    $outboundExit = $LASTEXITCODE
    Add-Content -LiteralPath $outputLog -Value $outbound
    Write-Output $outbound
    exit $outboundExit
} catch {
    # Do not include native errors, connection details or private file contents.
    Write-Output 'RWS invocation failed; check Docker availability and the protected server configuration.'
    exit 1
}
