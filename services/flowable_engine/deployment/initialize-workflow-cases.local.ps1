#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$GatewayRepository,
    [Parameter(Mandatory)][string]$SharedServicesRepository
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$gateway=(Resolve-Path -LiteralPath $GatewayRepository).Path
$shared=(Resolve-Path -LiteralPath $SharedServicesRepository).Path
$legacy=Join-Path $gateway '.local/inbox-rabbitmq'
$private=Join-Path $shared '../notification_inbox_service/.local'
$sourcePrivate=Join-Path $root '.local/workflow-cases'
$brokerVolume='workbench_backend_inbox-rabbitmq-data'
$existing=@(& docker volume ls --format '{{.Name}}')
if($LASTEXITCODE -ne 0){throw 'Cannot inventory broker volumes.'}
$hasVolume=$existing -contains $brokerVolume
# Never manufacture replacement credentials for an existing volume.
foreach($name in @('gateway.password','workflow.password','admin.password','case-events.password')){
    $file=Join-Path $legacy $name
    if(!(Test-Path -LiteralPath $file)){
        if($hasVolume){throw "Existing broker volume requires original $name; no credentials rotated."}
        New-Item -ItemType Directory -Force -Path $legacy | Out-Null
        $bytes=[Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
        [IO.File]::WriteAllText($file,[Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+','-').Replace('/','_'))
    }
}
& (Join-Path $shared '../notification_inbox_service/deployment/initialize-local.ps1') -LegacyBackendRepository $gateway
$definitionsPath=Join-Path $private 'broker-definitions.json'
$defs=Get-Content -Raw -LiteralPath $definitionsPath | ConvertFrom-Json -AsHashtable
$password=[IO.File]::ReadAllText((Join-Path $legacy 'case-events.password')).Trim()
if($password -notmatch '^[A-Za-z0-9_-]{32,200}$'){throw 'Invalid case broker credential.'}
$salt=[Security.Cryptography.RandomNumberGenerator]::GetBytes(4)
$hash=[Security.Cryptography.SHA256]::HashData($salt+[Text.Encoding]::UTF8.GetBytes($password))
$defs.users+=@{name='case-events';password_hash=[Convert]::ToBase64String($salt+$hash);hashing_algorithm='rabbit_password_hashing_sha256';tags=@()}
$permission=$defs.permissions | Where-Object user -eq 'workflow-service'
$permission.configure='^workflow-changes(\.cases|\.live\..+)?$'
$permission.write='^(workbench-inbox|workflow-changes|workflow-changes\.cases|workflow-changes\.live\..+)$'
$permission.read='^workflow-changes(\.live\..+)?$'
$defs.permissions+=@{user='case-events';vhost='/';configure='^workflow-changes\.case-live\..+$';write='^workflow-changes\.case-live\..+$';read='^workflow-changes(\.cases|\.case-live\..+)?$'}
$defs.exchanges=@(@{name='workflow-changes';vhost='/';type='topic';durable=$true;auto_delete=$false;internal=$false;arguments=@{}})
$defs.queues=@(@{name='workflow-changes.cases';vhost='/';durable=$true;auto_delete=$false;arguments=@{}})
$defs.bindings=@(@{source='workflow-changes';vhost='/';destination='workflow-changes.cases';destination_type='queue';routing_key='workflow.changed';arguments=@{}})
[IO.File]::WriteAllText($definitionsPath,($defs | ConvertTo-Json -Depth 12))
New-Item -ItemType Directory -Force -Path $sourcePrivate | Out-Null
foreach($name in @('workflow.password','case-events.password')){
    $source=Join-Path $legacy $name;$target=Join-Path $sourcePrivate $name
    if(Test-Path -LiteralPath $target){if((Get-FileHash -LiteralPath $target).Hash -ne (Get-FileHash -LiteralPath $source).Hash){throw 'Source broker credential differs; no rotation allowed.'}}
    else{Copy-Item -LiteralPath $source -Destination $target}
}
if(!$hasVolume){& docker volume create $brokerVolume | Out-Null;if($LASTEXITCODE -ne 0){throw 'Broker volume creation failed.'}}
Write-Output 'Workflow/case broker definitions and private mounts prepared. No services replaced; existing credentials preserved.'
