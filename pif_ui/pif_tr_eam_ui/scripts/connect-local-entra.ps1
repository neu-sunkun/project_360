param([Parameter(Mandatory=$true)][string]$EntraRepository)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$private=Join-Path $root '.local'
$registryPath=Join-Path $EntraRepository '.local/applications.json'
$channel=Join-Path $private 'portal-gateway.key'
if (!(Test-Path -LiteralPath $channel)) { throw 'Run prepare-local.ps1 first.' }
$entries=@(Get-Content -LiteralPath $registryPath -Raw | ConvertFrom-Json)
$workbench=@($entries | Where-Object id -eq 'workbench')
if($workbench.Count -ne 1) { throw 'A unique existing Workbench registration is required.' }
$container='workbench_shared_entra-entra-service-1'
$image=docker inspect $container --format '{{.Config.Image}}'
if($LASTEXITCODE -ne 0) { throw 'Existing Entra container is required.' }
$networks=docker inspect $container --format '{{json .NetworkSettings.Networks}}' | ConvertFrom-Json
$ip=$networks.workbench_appshell_default.IPAddress
if(!$ip) { throw 'Expected existing Workbench network is missing.' }
$stamp=Get-Date -Format 'yyyyMMdd-HHmmss'
Copy-Item -LiteralPath $registryPath -Destination (Join-Path $private "entra-applications-before-$stamp.json")
foreach($portal in @('tr','eam')) {
  $id="pif-$portal"
  $port=if($portal -eq 'tr'){5193}else{5192}
  $origin="http://localhost:$port"
  $existing=@($entries | Where-Object id -eq $id)
  if($existing.Count) {
    if($existing.Count -ne 1 -or $existing[0].publicBaseUrl -ne $origin -or $existing[0].gatewayKeyFile -ne '/run/secrets/entra/pif-portal-gateway.key') {
      throw 'An existing PIF registration differs; review it rather than overwriting.'
    }
    continue
  }
  $entries += [pscustomobject]@{
    id=$id; tenantId=$workbench[0].tenantId; clientId=$workbench[0].clientId;
    clientSecretFile=$workbench[0].clientSecretFile; gatewayKeyFile='/run/secrets/entra/pif-portal-gateway.key';
    publicBaseUrl=$origin; scope=$workbench[0].scope; secureCookie=$false; idleMinutes=30; absoluteHours=10; directoryRead=$false
  }
}
[IO.File]::WriteAllText($registryPath,($entries | ConvertTo-Json -Depth 8))
# Retain the image and IP used by the active Gateway host alias. Compose preserves all existing mounts/environment.
$override=@{services=@{'entra-service'=@{image=$image;volumes=@(@{type='bind';source=$channel;target='/run/secrets/entra/pif-portal-gateway.key';read_only=$true;bind=@{create_host_path=$false}});networks=@{workbench=@{ipv4_address=$ip}}}}}
$overridePath=Join-Path $private 'entra.portal.override.json'
[IO.File]::WriteAllText($overridePath,($override | ConvertTo-Json -Depth 12))
docker compose -f (Join-Path $EntraRepository 'docker-compose.yml') -f $overridePath config -q
if($LASTEXITCODE -ne 0){throw 'Entra overlay validation failed.'}
docker compose -f (Join-Path $EntraRepository 'docker-compose.yml') -f $overridePath up -d --no-build --wait entra-service
if($LASTEXITCODE -ne 0){throw 'Entra update failed. Retain the private registry backup for recovery.'}
$after=docker inspect $container --format '{{json .NetworkSettings.Networks}}' | ConvertFrom-Json
if($after.workbench_appshell_default.IPAddress -ne $ip){throw 'Entra address changed; do not declare Workbench healthy.'}
Write-Output 'TR/EAM registrations loaded. Existing Workbench image, network address and credentials retained. Microsoft Web redirect registration is a separate admin step.'
