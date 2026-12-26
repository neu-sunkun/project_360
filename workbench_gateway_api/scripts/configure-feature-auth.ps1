param([string]$WorkspaceRoot = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)))
$ErrorActionPreference = 'Stop'
# Requires JDK 17+ (Java source-file launch); no Maven, network, or credential output.
& java (Join-Path $PSScriptRoot 'GenerateFeatureCredentials.java') $WorkspaceRoot
if ($LASTEXITCODE -ne 0) { throw 'Feature credential provisioning failed. Existing files were not rotated.' }
