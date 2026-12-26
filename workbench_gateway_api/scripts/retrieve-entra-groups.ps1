[CmdletBinding()]
param([string]$OutputPath = ('.local/entra-groups-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.json'))
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    if (!(Test-Path -LiteralPath target/workbench-backend-1.0.0.jar)) { throw 'Build first with ./mvnw.cmd package.' }
    $javaArgs = @()
    if ($IsWindows -or $env:OS -eq 'Windows_NT') { $javaArgs += ('-Djdk.net.unixdomain.tmpdir=' + (Join-Path (Get-Location) '.local/selector-tcp-fallback')) }
    $javaArgs += @('-Dloader.main=com.workbench.tools.ListEntraGroups', '-cp', 'target/workbench-backend-1.0.0.jar', 'org.springframework.boot.loader.launch.PropertiesLauncher', $OutputPath)
    & java @javaArgs
    if ($LASTEXITCODE -ne 0) { throw 'Entra group retrieval did not complete; see the sanitized message above.' }
} finally { Pop-Location }
