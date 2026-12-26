#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateNotNullOrEmpty()][string]$Context,
    [ValidatePattern('^[a-z0-9]([-a-z0-9]*[a-z0-9])?$')][string]$Namespace = 'dev',
    [ValidatePattern('^[a-z0-9]([-a-z0-9.]*[a-z0-9])?$')][string]$SecretName = 'workflow-execution-recovery',
    [string]$KeyFile = (Join-Path $PSScriptRoot '../.local/execution-recovery/gateway.key')
)
$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $KeyFile -PathType Leaf)) { throw 'Existing gateway key file not found. No credential was generated or changed.' }
$keyPath = (Resolve-Path -LiteralPath $KeyFile).Path
$expected = [System.IO.File]::ReadAllText($keyPath).Trim()
if ($expected.Length -lt 32) { throw 'Existing gateway credential must contain at least 32 characters. Nothing changed.' }
Get-Command kubectl -ErrorAction Stop | Out-Null
function Invoke-PrivateKubectl([string[]]$Arguments) {
    $result = @(& kubectl --context $Context --namespace $Namespace @Arguments 2>&1)
    if ($LASTEXITCODE -ne 0) { throw 'Kubernetes operation failed. Check the explicit context, namespace and permissions. No credential output is displayed.' }
    return ($result -join "`n")
}
$existing = Invoke-PrivateKubectl @('get','secret',$SecretName,'--ignore-not-found','-o','json')
if ($existing.Trim()) {
    try { $secret = $existing | ConvertFrom-Json }
    catch { throw 'Existing Secret response could not be read. It was not modified; credential output is suppressed.' }
    $encoded = $secret.data.'gateway.key'
    if (!$encoded) { throw 'Existing Secret has no gateway.key entry. It was not modified.' }
    try { $actual = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($encoded)).Trim() }
    catch { throw 'Existing Secret key could not be read. It was not modified.' }
    if ($actual -cne $expected) { throw 'Existing Secret differs from the supplied gateway key. Refusing to overwrite or rotate it.' }
    Write-Output "Existing Secret '$SecretName' in '$Namespace' already matches; nothing changed."
} else {
    Invoke-PrivateKubectl @('create','secret','generic',$SecretName,"--from-file=gateway.key=$keyPath") | Out-Null
    Write-Output "Created Secret '$SecretName' in '$Namespace' from the existing file; the credential value was not displayed."
}
