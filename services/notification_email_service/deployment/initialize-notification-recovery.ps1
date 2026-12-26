# Initialize the existing SMTP recovery credential; preserve previously provisioned keys.
$ErrorActionPreference = 'Stop'
$notificationRoot = Split-Path -Parent $PSScriptRoot
$keyDirectory = Join-Path $notificationRoot '.local'
# Retain this historical filename so current ignored local.env files remain compatible.
$keyFile = Join-Path $keyDirectory 'dlq-replay.key'
New-Item -ItemType Directory -Force -Path $keyDirectory | Out-Null
if (-not (Test-Path -LiteralPath $keyFile)) {
    $bytes = New-Object byte[] 32
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    [System.IO.File]::WriteAllText($keyFile, ([System.BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant())
}
if (([System.IO.File]::ReadAllText($keyFile).Trim()).Length -lt 32) {
    throw 'The existing Notification recovery key is too short. Provision a valid private key before startup.'
}
Write-Output 'Notification delivery recovery credential is ready; its value was not displayed.'
