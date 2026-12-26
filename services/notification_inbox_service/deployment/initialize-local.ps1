#requires -Version 7.0
[CmdletBinding()]
param([Parameter(Mandatory)][string]$LegacyBackendRepository)
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$backend=(Resolve-Path -LiteralPath $LegacyBackendRepository).Path
$private=Join-Path $root '.local'
$legacy=Join-Path $backend '.local/inbox-rabbitmq'
New-Item -ItemType Directory -Force -Path $private | Out-Null
function Private-Value([string]$Name) {
    $path=Join-Path $private $Name
    if (!(Test-Path -LiteralPath $path)) {
        $bytes=[Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
        [IO.File]::WriteAllText($path,[Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+','-').Replace('/','_'))
    }
    $value=[IO.File]::ReadAllText($path).Trim()
    if($value -notmatch '^[A-Za-z0-9_-]{32,200}$') {throw 'Invalid local inbox credential file.'}
    return $value
}
foreach($name in @('gateway.password','workflow.password','admin.password')) {
    $source=Join-Path $legacy $name
    $target=Join-Path $private $name
    if (!(Test-Path -LiteralPath $target)) {
        if (!(Test-Path -LiteralPath $source)) {throw "Existing broker credential file $name is required; no broker changed."}
        Copy-Item -LiteralPath $source -Destination $target
    } elseif ((Get-FileHash -LiteralPath $source).Hash -ne (Get-FileHash -LiteralPath $target).Hash) {
        throw 'Broker credential copies differ; reconcile explicitly before migration.'
    }
}
$consumer=Private-Value 'broker-consumer.password'
$null=Private-Value 'db-runtime.password'
$gatewayKey=Private-Value 'gateway.key'
$backendKey=Join-Path $legacy 'service.key'
if(Test-Path -LiteralPath $backendKey) {
    if([IO.File]::ReadAllText($backendKey).Trim() -ne $gatewayKey) {throw 'Existing gateway service key differs.'}
} else { [IO.File]::WriteAllText($backendKey,$gatewayKey) }
function Broker-User([string]$Name,[string]$Password,[string[]]$Tags) {
    $salt=[Security.Cryptography.RandomNumberGenerator]::GetBytes(4)
    $hash=[Security.Cryptography.SHA256]::HashData($salt+[Text.Encoding]::UTF8.GetBytes($Password))
    return @{name=$Name;password_hash=[Convert]::ToBase64String($salt+$hash);hashing_algorithm='rabbit_password_hashing_sha256';tags=@($Tags)}
}
$definitions=@{
    users=@(
        (Broker-User 'inbox-service' $consumer @()),
        (Broker-User 'workbench-inbox-service' (Private-Value 'gateway.password') @()),
        (Broker-User 'workflow-service' (Private-Value 'workflow.password') @()),
        (Broker-User 'inbox-admin' (Private-Value 'admin.password') @('administrator'))
    )
    vhosts=@(@{name='/'})
    permissions=@(
        @{user='inbox-service';vhost='/';configure='^workbench-inbox(\..*)?$';write='^workbench-inbox(\..*)?$';read='^workbench-inbox(\..*)?$'},
        @{user='workbench-inbox-service';vhost='/';configure='^$';write='^workbench-inbox$';read='^$'},
        @{user='workflow-service';vhost='/';configure='^$';write='^workbench-inbox$';read='^$'},
        @{user='inbox-admin';vhost='/';configure='.*';write='.*';read='.*'}
    )
}
[IO.File]::WriteAllText((Join-Path $private 'broker-definitions.json'),($definitions|ConvertTo-Json -Depth 8))
$routesPath=Join-Path $private 'source-routes.json'
if(!(Test-Path -LiteralPath $routesPath)) {
    $registry=Get-Content -Raw (Join-Path $backend 'src/main/resources/config/modules.json')|ConvertFrom-Json
    $routes=@{}
    foreach($module in $registry.modules) {$routes[$module.key]=$module.path}
    [IO.File]::WriteAllText($routesPath,($routes|ConvertTo-Json))
}
Write-Output 'Shared inbox private files initialized. Existing broker passwords preserved; no services changed.'
