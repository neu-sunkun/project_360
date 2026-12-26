param(
  [ValidateSet('Start','Stop','Build','Status')][string]$Action='Status',
  [string]$WorkspaceRoot=(Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),
  [string[]]$GatewayComposeFiles=@('docker-compose.yml','compose/compose.inbox-rabbitmq.yml')
)
$ErrorActionPreference='Stop'
$services=@('services/client360_service','services/mastersearch_service','services/inhousesystems_service','workbench_gateway_api','services/export_service')
if($Action -eq 'Stop') {[Array]::Reverse($services)}
foreach($folder in $services) {
  Push-Location (Join-Path $WorkspaceRoot $folder)
  try {
    $arguments=@('compose')
    if($folder -eq 'workbench_gateway_api') {foreach($file in $GatewayComposeFiles){$arguments+=@('-f',$file)}}
    switch($Action) {
      'Start' {$arguments+=@('up','-d','--no-build','--wait','--wait-timeout','120')}
      'Stop' {$arguments+='stop'}
      'Build' {$arguments+='build'}
      'Status' {$arguments+='ps'}
    }
    & docker @arguments
    if($LASTEXITCODE -ne 0){throw ('Docker '+$Action+' failed for '+$folder)}
    if($Action -eq 'Start') {
      # Compose liveness is deliberately independent of DB availability; verify readiness too.
      $port=switch($folder){'services/client360_service'{4011};'services/mastersearch_service'{4012};'services/inhousesystems_service'{4013};'services/export_service'{4015};default{4000}}
      if($folder -ne 'workbench_gateway_api') {Invoke-WebRequest -Uri ('http://127.0.0.1:'+$port+'/ready') -TimeoutSec 60 | Out-Null}
    }
  } finally {Pop-Location}
}
# Only the five application services above are managed. Infrastructure and shared notifications stay running.
