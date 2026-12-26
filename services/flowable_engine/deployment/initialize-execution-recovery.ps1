param([string]$SourceRoot = (Split-Path $PSScriptRoot -Parent))
$ErrorActionPreference = 'Stop'
$recoveryDirectory = Join-Path ([IO.Path]::GetFullPath($SourceRoot)) '.local/execution-recovery'
New-Item -ItemType Directory -Path $recoveryDirectory -Force | Out-Null
foreach ($fileName in @('gateway.key', 'case-api.key')) {
    $keyPath = Join-Path $recoveryDirectory $fileName
    if (Test-Path -LiteralPath $keyPath) {
        if ((Get-Content -LiteralPath $keyPath -Raw).Trim().Length -lt 32) {
            throw "Existing recovery credential is invalid: $keyPath. Restore it or deliberately rotate all matching service mounts."
        }
        continue
    }
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    $key = ([BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant()
    [IO.File]::WriteAllText($keyPath, $key, (New-Object Text.UTF8Encoding($false)))
}
Write-Output 'Local execution recovery credentials are ready. Existing credentials were preserved; values were not printed.'
