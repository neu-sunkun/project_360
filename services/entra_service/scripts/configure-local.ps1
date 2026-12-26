[CmdletBinding()]
param(
  [Parameter(Mandatory=$true)][string]$BackendRepository,
  [string]$PublicBaseUrl='http://localhost:5173'
)
$ErrorActionPreference='Stop'
$serviceRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$backendRoot=[IO.Path]::GetFullPath($BackendRepository)
$privateRoot=Join-Path $serviceRoot '.local'
if(Test-Path -LiteralPath (Join-Path $privateRoot 'applications.json')) { throw 'Local Entra configuration already exists; refusing to replace credentials.' }
foreach($name in @('sync-db.password','client.secret','workbench-gateway.key','webhook-client-state.key','token-encryption.key')) {
  if(Test-Path -LiteralPath (Join-Path $privateRoot $name)){throw 'A private credential file already exists; refusing implicit rotation.'}
}
if(Test-Path -LiteralPath (Join-Path $backendRoot '.env.entra.local')) { throw 'Backend identity sidecar already exists; review it without rotating existing credentials.' }
$uri=[uri]$PublicBaseUrl
if($PublicBaseUrl.EndsWith('/') -or $uri.UserInfo -or $uri.Query -or $uri.Fragment -or $uri.AbsolutePath -ne '/') { throw 'Supply the existing origin without a trailing slash.' }
if($uri.Scheme -ne 'https' -and -not ($uri.Scheme -eq 'http' -and $uri.Host -in @('localhost','127.0.0.1'))) { throw 'HTTP is permitted only for loopback development.' }
$settings=@{}
foreach($name in @('.env.local','.env.graph.local')) {
  foreach($line in Get-Content -LiteralPath (Join-Path $backendRoot $name)) {
    if($line -match '^([A-Z][A-Z0-9_]*)=(.*)$' -and -not $settings.ContainsKey($Matches[1])) { $settings[$Matches[1]]=$Matches[2].Trim().Trim('"').Trim("'") }
  }
}
foreach($name in @('ENTRA_TENANT_ID','ENTRA_CLIENT_ID','ENTRA_API_SCOPE','ENTRA_GRAPH_CLIENT_ID')) { if(-not $settings[$name]) {throw "Missing existing setting $name"} }
if($settings['ENTRA_CLIENT_ID'] -ne $settings['ENTRA_GRAPH_CLIENT_ID']) { throw 'Separate login/Graph applications require explicitly provisioned confidential-login credentials; do not substitute Graph credentials.' }
$clientSecret=$settings['ENTRA_GRAPH_CLIENT_SECRET']
if($settings['ENTRA_GRAPH_CLIENT_SECRET_FILE']) {
  if($clientSecret){throw 'Ambiguous existing Graph credential source.'}
  $clientSecret=(Get-Content -LiteralPath $settings['ENTRA_GRAPH_CLIENT_SECRET_FILE'] -Raw).Trim()
}
if(-not $clientSecret){throw 'Existing confidential application credential is unavailable.'}
New-Item -ItemType Directory -Force -Path $privateRoot | Out-Null
function New-PrivateValue { return [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).ToLowerInvariant() }
$password=New-PrivateValue
[IO.File]::WriteAllText((Join-Path $privateRoot 'sync-db.password'),$password)
[IO.File]::WriteAllText((Join-Path $privateRoot 'client.secret'),$clientSecret)
[IO.File]::WriteAllText((Join-Path $privateRoot 'workbench-gateway.key'),(New-PrivateValue))
[IO.File]::WriteAllText((Join-Path $privateRoot 'webhook-client-state.key'),(New-PrivateValue))
[IO.File]::WriteAllText((Join-Path $privateRoot 'token-encryption.key'),[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)))
$application=@{id='workbench';tenantId=$settings['ENTRA_TENANT_ID'];clientId=$settings['ENTRA_CLIENT_ID'];clientSecretFile='/run/secrets/entra/client.secret';gatewayKeyFile='/run/secrets/entra/workbench-gateway.key';publicBaseUrl=$PublicBaseUrl;scope=$settings['ENTRA_API_SCOPE'];secureCookie=($uri.Scheme -eq 'https');idleMinutes=30;absoluteHours=10;directoryRead=$true}
[IO.File]::WriteAllText((Join-Path $privateRoot 'applications.json'),(ConvertTo-Json -InputObject @($application) -Depth 5))
$environment=@(
 'ENTRA_APPS_FILE=/run/secrets/entra/applications.json','ENTRA_TOKEN_ENCRYPTION_KEY_FILE=/run/secrets/entra/token-encryption.key',
 'ENTRA_REDIS_URL=redis://redis:6379/2',"ENTRA_GRAPH_TENANT_ID=$($settings['ENTRA_TENANT_ID'])", "ENTRA_GRAPH_CLIENT_ID=$($settings['ENTRA_GRAPH_CLIENT_ID'])",
 'ENTRA_GRAPH_CLIENT_SECRET_FILE=/run/secrets/entra/client.secret','ENTRA_SYNC_JDBC_URL=jdbc:postgresql://search-db:5432/entra_access',
 'ENTRA_SYNC_DB_USERNAME=workbench_entra_sync','ENTRA_SYNC_DB_PASSWORD_FILE=/run/secrets/entra/sync-db.password',
 'ENTRA_SYNC_ENABLED=true','ENTRA_SYNC_INTERVAL_SECONDS=300','ENTRA_WEBHOOK_ENABLED=false','ENTRA_WEBHOOK_CLIENT_STATE_FILE=/run/secrets/entra/webhook-client-state.key'
)
[IO.File]::WriteAllText((Join-Path $privateRoot 'service.env'),($environment -join "`n")+"`n")
# The login cutover remains off until the separate backend callback is registered as Web and verified.
[IO.File]::WriteAllText((Join-Path $backendRoot '.env.entra.local'),"ENTRA_AUTH_MODE=bearer`nENTRA_SERVICE_URL=http://entra-service:8095`nENTRA_SERVICE_APP_ID=workbench`nENTRA_SERVICE_KEY_FILE=/run/secrets/entra-service.key`nENTRA_SERVICE_ALLOW_HTTP=true`n")
Write-Output 'Private local configuration prepared. Existing sign-in remains selected. No database or application was changed.'
