[CmdletBinding()]
param([string]$NodePath)
$ErrorActionPreference = 'Stop'

try {
    $workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    $configuration = Join-Path $workspace '.local/rws-processing-20261104/runtime/scheduler.env'
    $compose = Join-Path $workspace 'database/rws/daily-processing/server/docker-compose.yml'
    $definition = Join-Path $PSScriptRoot '../deployment/gold-refresh/rws-outbound/definition.json'
    $runner = Join-Path $workspace 'services/shared_services/batch-export/run.mjs'
    $outbound = Join-Path $workspace 'Dropbox/outbound/RWS'
    $state = Join-Path $workspace '.local/rws-outbound'
    $date = [TimeZoneInfo]::ConvertTimeBySystemTimeZoneId([DateTime]::UtcNow, 'Singapore Standard Time').ToString('yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
    if (-not $NodePath) { $NodePath = (Get-Command node.exe -ErrorAction Stop).Source }
    $docker = (Get-Command docker.exe -ErrorAction Stop).Source
    if (-not (Test-Path -LiteralPath $configuration -PathType Leaf)) { throw 'RWS server job configuration is missing.' }

    $arguments = @($runner, $definition, $date, $outbound, $state, '--', $docker, 'compose',
        '--env-file', $configuration, '-p', 'rws-daily-processing', '-f', $compose,
        'run', '--rm', '--no-deps', '-T', 'rws-outbound', 'outbound', $date)
    # The runner only emits safe counts and error categories. Keep them in the job log.
    $ErrorActionPreference = 'Continue'
    $result = & $NodePath @arguments 2>&1
    $code = $LASTEXITCODE
    $result | ForEach-Object { Write-Output ('RWS outbound ' + $_.ToString()) }
    exit $code
} catch {
    Write-Output 'RWS outbound invocation failed; check the local batch configuration.'
    exit 1
}
