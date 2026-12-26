param(
  [Parameter(Mandatory=$true)][string]$TenantId,
  [Parameter(Mandatory=$true)][string]$Audience,
  [Parameter(Mandatory=$true)][string]$EntraServiceUrl,
  [ValidateSet('1.0','2.0')][string[]]$TokenVersions=@('2.0'),
  [string]$V1Audience='',
  [switch]$AllowPrivateHttp
)
$ErrorActionPreference = 'Stop'
[void][guid]::Parse($TenantId)
if($TokenVersions -contains '1.0' -and [string]::IsNullOrWhiteSpace($V1Audience)) { throw 'Explicit V1Audience is required when accepting v1 tokens.' }
$root = Split-Path $PSScriptRoot -Parent
$private = Join-Path $root '.local'
New-Item -ItemType Directory -Force -Path $private | Out-Null
foreach ($name in @('database.env','backend.env','portal.properties','portal-gateway.key')) {
  if (Test-Path -LiteralPath (Join-Path $private $name)) { throw 'Local configuration already exists. Preserve it; do not rotate credentials by rerunning setup.' }
}
$password = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).ToLowerInvariant()
$key = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(48)).TrimEnd('=').Replace('+','-').Replace('/','_')
[IO.File]::WriteAllText((Join-Path $private 'portal-gateway.key'), $key)
[IO.File]::WriteAllText((Join-Path $private 'database.env'), "POSTGRES_DB=pif`nPOSTGRES_USER=pif`nPOSTGRES_PASSWORD=$password`n")
[IO.File]::WriteAllText((Join-Path $private 'backend.env'), @"
DB_URL=jdbc:postgresql://postgres:5432/pif
DB_USERNAME=pif
DB_PASSWORD=$password
SPRING_FLYWAY_ENABLED=false
PIF_WORKERS_ENABLED=false
PIF_MAILBOX_PROVIDER=NONE
PIF_BEDROCK_ENABLED=false
PIF_BATCH_TEST_ENABLED=false
SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP=false
SPRING_RABBITMQ_DYNAMIC=false
MANAGEMENT_HEALTH_RABBIT_ENABLED=false
MANAGEMENT_ENDPOINT_HEALTH_GROUP_READINESS_INCLUDE=readinessState,db
SERVER_PORT=8083
"@)
$props = @"
pif.portal.enabled=true
pif.portal.entra-url=$EntraServiceUrl
pif.portal.allow-private-http=$($AllowPrivateHttp.IsPresent.ToString().ToLowerInvariant())
"@
$i = 0
foreach ($portal in @('tr','eam')) {
  $port = if ($portal -eq 'tr') { 5193 } else { 5192 }
  $props += "`npif.portal.apps[$i].portal=$portal`npif.portal.apps[$i].application=pif-$portal`npif.portal.apps[$i].origin=http://localhost:$port`npif.portal.apps[$i].tenant=$TenantId`npif.portal.apps[$i].audience=$Audience`npif.portal.apps[$i].key-file=/run/secrets/pif/portal-gateway.key`n"
  $props += "pif.portal.apps[$i].token-versions=$($TokenVersions -join ',')`npif.portal.apps[$i].v1-audience=$V1Audience`n"
  $i++
}
[IO.File]::WriteAllText((Join-Path $private 'portal.properties'), $props)
Write-Output 'Private local configuration created. No databases, applications, Entra registrations or user grants were changed.'
