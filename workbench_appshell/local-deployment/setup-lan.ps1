#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$LanIp,
    [Parameter(Mandatory)][string]$ModulesConfigPath,
    [switch]$ConfigureFirewall
)
$ErrorActionPreference = 'Stop'
$ip = [System.Net.IPAddress]::Parse($LanIp)
if ($ip.AddressFamily -ne [System.Net.Sockets.AddressFamily]::InterNetwork -or [System.Net.IPAddress]::IsLoopback($ip)) {
    throw 'Supply the PC LAN IPv4 address, not localhost.'
}
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$branch = (& git -C $repoRoot branch --show-current).Trim()
if ($LASTEXITCODE -ne 0 -or $branch -ne 'dev') { throw "Expected dev, found '$branch'. No LAN configuration changed." }
$certDirectory = Join-Path $repoRoot '.local/lan/tls'
New-Item -ItemType Directory -Force -Path $certDirectory | Out-Null
$encoding = [System.Text.UTF8Encoding]::new($false)
$identityFile = Join-Path $certDirectory 'identity.txt'
$certFile = Join-Path $certDirectory 'server.crt'
$keyFile = Join-Path $certDirectory 'server.key'
$rootFile = Join-Path $certDirectory 'workbench-lan-root.cer'
if (Test-Path -LiteralPath $identityFile) {
    if ((Get-Content -LiteralPath $identityFile -Raw).Trim() -ne $LanIp) { throw 'Existing certificate uses another IP. Plan certificate replacement and client trust before switching IP.' }
    foreach ($file in @($certFile,$keyFile,$rootFile)) { if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing certificate file: $file" } }
    $existing = [System.Security.Cryptography.X509Certificates.X509Certificate2]::CreateFromPem([System.IO.File]::ReadAllText($certFile))
    if ($existing.NotAfter.ToUniversalTime() -lt [DateTime]::UtcNow.AddDays(7)) { throw 'TLS certificate expires soon. Replace the test certificate and redistribute trust before redeploying.' }
    $existing.Dispose()
} else {
    if (@($certFile,$keyFile,$rootFile | Where-Object { Test-Path -LiteralPath $_ }).Count) { throw 'Partial TLS files exist; inspect them before replacing keys.' }
    $caKey = [System.Security.Cryptography.RSA]::Create(3072)
    $serverKey = [System.Security.Cryptography.RSA]::Create(3072)
    $hash = [System.Security.Cryptography.HashAlgorithmName]::SHA256
    $padding = [System.Security.Cryptography.RSASignaturePadding]::Pkcs1
    $caRequest = [System.Security.Cryptography.X509Certificates.CertificateRequest]::new('CN=Workbench LAN Testing Root', $caKey, $hash, $padding)
    $caRequest.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509BasicConstraintsExtension]::new($true,$true,0,$true))
    $caRequest.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509KeyUsageExtension]::new([System.Security.Cryptography.X509Certificates.X509KeyUsageFlags]::KeyCertSign -bor [System.Security.Cryptography.X509Certificates.X509KeyUsageFlags]::CrlSign,$true))
    $now = [DateTimeOffset]::UtcNow
    $ca = $caRequest.CreateSelfSigned($now.AddMinutes(-5),$now.AddDays(365))
    $request = [System.Security.Cryptography.X509Certificates.CertificateRequest]::new("CN=$LanIp",$serverKey,$hash,$padding)
    $request.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509BasicConstraintsExtension]::new($false,$false,0,$true))
    $request.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509KeyUsageExtension]::new([System.Security.Cryptography.X509Certificates.X509KeyUsageFlags]::DigitalSignature -bor [System.Security.Cryptography.X509Certificates.X509KeyUsageFlags]::KeyEncipherment,$true))
    $usages = [System.Security.Cryptography.OidCollection]::new()
    $usages.Add([System.Security.Cryptography.Oid]::new('1.3.6.1.5.5.7.3.1')) | Out-Null
    $request.CertificateExtensions.Add([System.Security.Cryptography.X509Certificates.X509EnhancedKeyUsageExtension]::new($usages,$true))
    $san = [System.Security.Cryptography.X509Certificates.SubjectAlternativeNameBuilder]::new()
    $san.AddIpAddress($ip)
    $request.CertificateExtensions.Add($san.Build())
    $serial = [System.Security.Cryptography.RandomNumberGenerator]::GetBytes(16)
    $server = $request.Create($ca,$now.AddMinutes(-5),$now.AddDays(90),$serial)
    [System.IO.File]::WriteAllText($certFile,$server.ExportCertificatePem() + "`n" + $ca.ExportCertificatePem() + "`n",$encoding)
    [System.IO.File]::WriteAllText($keyFile,$serverKey.ExportPkcs8PrivateKeyPem() + "`n",$encoding)
    [System.IO.File]::WriteAllBytes($rootFile,$ca.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Cert))
    [System.IO.File]::WriteAllText($identityFile,$LanIp,$encoding)
    # The signing CA key is never persisted. Only the server key is mounted in nginx.
    $server.Dispose(); $ca.Dispose(); $caKey.Dispose(); $serverKey.Dispose()
}
$registry = Get-Content -LiteralPath (Resolve-Path -LiteralPath $ModulesConfigPath).Path -Raw | ConvertFrom-Json
$addresses = @{
    'client-360'='/ui/client360/manifest.json'
    'inhouse-systems'='/ui/inhousesystems/manifest.json'
    'master-search'='/ui/mastersearch/manifest.json'
    'report'='/ui/reporting/manifest.json'
}
foreach ($name in $addresses.Keys) {
    $module = @($registry.modules | Where-Object { $_.key -eq $name })
    if ($module.Count -ne 1) { throw "Expected one module registration for $name" }
    $module[0].manifestUrl = $addresses[$name]
}
$modulesFile = Join-Path $repoRoot '.local/lan/modules.json'
[System.IO.File]::WriteAllText($modulesFile,($registry | ConvertTo-Json -Depth 30) + "`n",$encoding)
$lanEnv = "LAN_MODULES_SOURCE=$((Resolve-Path -LiteralPath $ModulesConfigPath).Path.Replace('\','/'))`nLAN_IP=$LanIp`nLAN_PUBLIC_ORIGIN=https://${LanIp}:5443`nLAN_CERT_DIRECTORY=$($certDirectory.Replace('\','/'))`nLAN_MODULES_FILE=$($modulesFile.Replace('\','/'))`n"
[System.IO.File]::WriteAllText((Join-Path $repoRoot 'deployment/lan.env'),$lanEnv,$encoding)
if ($ConfigureFirewall) {
    $ruleName = 'Workbench-LAN-HTTPS-5443'
    $existingRule = Get-NetFirewallRule -Name $ruleName -ErrorAction SilentlyContinue
    if ($existingRule) {
        Set-NetFirewallRule -Name $ruleName -Enabled True -Profile Domain,Private -Direction Inbound -Action Allow -Protocol TCP -LocalPort 5443 -LocalAddress $LanIp -RemoteAddress LocalSubnet -ErrorAction Stop | Out-Null
    } else {
        New-NetFirewallRule -Name $ruleName -DisplayName 'Workbench LAN HTTPS (local subnet)' -Direction Inbound -Action Allow -Protocol TCP -LocalPort 5443 -LocalAddress $LanIp -RemoteAddress LocalSubnet -Profile Domain,Private -ErrorAction Stop | Out-Null
    }
}
Write-Output "Prepared https://${LanIp}:5443. Add it as an Entra SPA redirect and trust the public root certificate on each test PC: $rootFile"
Write-Output 'Deploy with local-deployment/deploy-local.ps1 -Services frontend; recreate the Java API with compose/compose.lan.yml separately. It automatically retains the LAN override on later deployments.'
