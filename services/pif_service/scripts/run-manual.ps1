param(
    [ValidateRange(1024,65535)][int]$Port = 8086,
    [string]$Maven = 'mvn.cmd',
    [string]$MavenRepository
)
$ErrorActionPreference = 'Stop'
$repoPath = Split-Path $PSScriptRoot -Parent
Push-Location $repoPath
try {
    $buildArgs = @('-B', '-ntp', 'compile', 'dependency:build-classpath', '-DincludeScope=runtime', '-Dmdep.outputFile=target/manual-classpath.txt')
    if ($MavenRepository) { $buildArgs += "-Dmaven.repo.local=$MavenRepository" }
    & $Maven @buildArgs
    if ($LASTEXITCODE -ne 0) { throw 'Build failed. The manual runner was not started.' }
    $dependencies = (Get-Content -Raw 'target/manual-classpath.txt').Trim()
    $classesPath = Join-Path $repoPath 'target/classes'
    Write-Host "PIF test workbench: http://127.0.0.1:$Port (Ctrl+C to stop). No emails will be sent."
    $javaArgs = @()
    # Windows short-name temp paths can break JDK 21's Unix-domain selector wakeup socket.
    if ($env:OS -eq 'Windows_NT') { $javaArgs += "-Djdk.net.unixdomain.tmpdir=$repoPath\target" }
    & java @javaArgs '-cp' "$classesPath;$dependencies" 'com.uobkh.pif.manual.ManualPifApplication' "--server.port=$Port" '--server.address=127.0.0.1'
    if ($LASTEXITCODE -ne 0) { throw 'The manual runner exited with an error.' }
}
finally { Pop-Location }
