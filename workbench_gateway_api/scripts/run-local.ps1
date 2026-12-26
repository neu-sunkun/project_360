[CmdletBinding()]
param([int]$Port = 4000, [switch]$SkipBuild)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
try {
    if (!$SkipBuild) { & ./mvnw.cmd -q -DskipTests package; if ($LASTEXITCODE -ne 0) { throw 'Java build failed' } }
    $javaArgs=@("-DPORT=$Port")
    if ($IsWindows -or $env:OS -eq 'Windows_NT') { $javaArgs+=('-Djdk.net.unixdomain.tmpdir='+(Join-Path $root '.local/selector-tcp-fallback')) }
    $javaArgs+=@('-jar',(Join-Path $root 'target/workbench-backend-1.0.0.jar'))
    & java @javaArgs
    exit $LASTEXITCODE
} finally { Pop-Location }
