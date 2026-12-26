param(
  [string]$WorkspaceRoot = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),
  [string]$GatewayContainer = 'workbench_backend-api-1'
)
$ErrorActionPreference = 'Stop'
# Read effective operator configuration without echoing secrets or rewriting existing env files.
$gateway = (docker inspect $GatewayContainer | ConvertFrom-Json)[0]
if ($LASTEXITCODE -ne 0 -or !$gateway) { throw 'Cannot inspect the current gateway configuration.' }
$settings = @{}
foreach ($entry in $gateway.Config.Env) { $parts=$entry.Split('=',2); $settings[$parts[0]]=$parts[1] }
& (Join-Path $PSScriptRoot 'configure-feature-auth.ps1') -WorkspaceRoot $WorkspaceRoot
function Get-DatabaseUrl([string]$Pool,[string]$Setting) {
  if ($settings[$Setting]) { return $settings[$Setting] }
  $base=$settings['MASTER_SEARCH_STORE_URL']
  if (!$base) { throw 'The existing database configuration is incomplete.' }
  if ($Pool -in @('exports','workbench')) { return $base }
  if ($Pool -in @('pdpa','rws')) { throw 'Provision domain credentials directly in inhousesystems_service; the gateway no longer holds them.' }
  $uri=[Uri]$base
  $userInfo=$uri.GetComponents([UriComponents]::UserInfo,[UriFormat]::UriEscaped)
  $password=$userInfo.Split(':',2)[1]
  $roles=@{pdpa='workbench_pdpa_writer';centralised_address='workbench_ca_reader'}
  $port=if($uri.Port -lt 0){5432}else{$uri.Port}
  return 'postgresql://'+$roles[$Pool]+':'+$password+'@'+$uri.Host+':'+$port+'/'+$Pool+$uri.Query
}
$services=@(
  @{Folder='client360_service';Databases=@{CENTRALISED_ADDRESS_DATABASE_URL='centralised_address'};Prefixes=@('CLIENT_DATA_')},
  @{Folder='mastersearch_service';Databases=@{MASTERSEARCH_DATABASE_URL='mastersearch'};Prefixes=@('CLIENT_DATA_','MASTER_SEARCH_','MASTERSEARCH_')},
  @{Folder='inhousesystems_service';Databases=@{PDPA_DATABASE_URL='pdpa';RWS_DATABASE_URL='rws'};Prefixes=@('CLIENT_DATA_','PDPA_','RWS_')},
  @{Folder='export_service';Databases=@{EXPORT_STORE_URL='exports'};Prefixes=@('EXPORT_')}
)
foreach ($service in $services) {
  $folder=Join-Path (Join-Path $WorkspaceRoot 'services') $service.Folder
  if (!(Test-Path -LiteralPath (Join-Path $folder 'pom.xml'))) {throw 'An extracted service is missing.'}
  $private=Join-Path $folder '.local';New-Item -ItemType Directory -Force -Path $private | Out-Null
  $config=Join-Path $folder '.env.local'
  if (!(Test-Path -LiteralPath $config)) {
    if ($service.Folder -in @('inhousesystems_service','mastersearch_service','export_service')) {
      throw 'Provision each owning service with its own restricted database configuration before configuring services. Never copy database credentials from the gateway.'
    }
    $values=@{}
    foreach ($setting in $settings.Keys) {
      if ($service.Prefixes | Where-Object {$setting.StartsWith($_)}) { $values[$setting]=$settings[$setting] }
    }
    foreach ($setting in $service.Databases.Keys) {$values[$setting]=Get-DatabaseUrl $service.Databases[$setting] $setting}
    $values['WORKBENCH_GATEWAY_URL']='http://backend:4000'
    $values['CLIENT360_SERVICE_URL']='http://client360-service:8080'
    $values['MASTERSEARCH_SERVICE_URL']='http://mastersearch-service:8080'
    $values['INHOUSESYSTEMS_SERVICE_URL']='http://inhousesystems-service:8080'
    if ($service.Folder -eq 'export_service') {$values['EXPORT_OUTPUT_DIR']='/app/export-data'}
    $lines=foreach($setting in ($values.Keys | Sort-Object)) {
      if ($values[$setting] -match '[\r\n]') {throw 'Multiline service configuration must be supplied as a secret file.'}
      $setting+'='+$values[$setting]
    }
    [IO.File]::WriteAllLines($config,$lines)
    Write-Host ('Created private configuration for '+$service.Folder)
  } else {Write-Host ('Preserved existing private configuration for '+$service.Folder)}
}
Write-Host 'Private service configuration is ready. No database data or grants were changed.'
