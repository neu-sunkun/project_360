[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$BackupDirectory,
    [switch]$CutoverFromNode,
    [switch]$WorkflowCasesOnly
)
$ErrorActionPreference='Stop'
if(!$CutoverFromNode -or !$WorkflowCasesOnly){throw 'Use the approved explicit CutoverFromNode and WorkflowCasesOnly scope; common/inbox and PIF backup gates remain mandatory'}
$root=Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$runtime=Join-Path $root '.local/service-jwt-full'
$kubeconfig=Join-Path $runtime 'kubeconfig'
$namespace='workflow-jwt-local'
$gatewayRoot=Join-Path (Split-Path $root -Parent) 'DEV/Workbench_API/workbench_gateway_api'
$gatewayBranch=(& git -C $gatewayRoot branch --show-current).Trim()
if($LASTEXITCODE -ne 0 -or $gatewayBranch -ne 'dev'){throw 'Expected the existing Gateway dev deployment branch'}
if(!(Test-Path -LiteralPath $BackupDirectory -PathType Container)){throw 'An existing private backup directory is required'}
$backup=(Resolve-Path -LiteralPath $BackupDirectory).Path
if(!$backup.StartsWith((Resolve-Path -LiteralPath (Join-Path $root '.local')).Path,[StringComparison]::OrdinalIgnoreCase)){throw 'Backup must stay inside the ignored local workspace directory'}
function Docker { & docker.exe @args; if($LASTEXITCODE -ne 0){throw "Docker operation failed: $($args[0])"} }
function Kube { & kubectl --kubeconfig $kubeconfig --context kind-workflow-jwt-local @args; if($LASTEXITCODE -ne 0){throw "Local Kubernetes operation failed: $($args[0])"} }
$config=& kubectl --kubeconfig $kubeconfig config view -o json|ConvertFrom-Json
$selected=@($config.contexts|Where-Object name -eq 'kind-workflow-jwt-local')
if($LASTEXITCODE -ne 0 -or $selected.Count -ne 1){throw 'Dedicated local Kubernetes context required'}
$cluster=@($config.clusters|Where-Object name -eq $selected[0].context.cluster)[0]
if(!$cluster -or ([uri]$cluster.cluster.server).Host -notin @('127.0.0.1','localhost','::1')){throw 'Refusing a non-local Kubernetes API'}
$before=Get-Content (Join-Path $runtime 'before-private.json') -Raw|ConvertFrom-Json
$roles=@{
    'workbench-api'='workbench_gateway_api-api-1'
    'workflow-service'='workflow-platform-services-workflow-service-1'
    'case-api'='workflow-platform-services-case-api-1'
}
$old=@{};$release=@{}
foreach($name in $roles.Keys){
    $old[$name]=(Docker inspect $roles[$name]|ConvertFrom-Json)[0]
    $saved=@($before|Where-Object {$_.Id -eq $old[$name].Id})
    if($saved.Count -ne 1 -or !$old[$name].State.Running){throw 'An original application container changed or is not running; inspect before cutover'}
    $release[$name]=Kube -n $namespace get deployment $name -o json|ConvertFrom-Json
    if($release[$name].spec.replicas -ne 0){throw 'New applications must remain at zero replicas until the guards and snapshots pass'}
}
$all=Docker inspect @(Docker ps -aq)|ConvertFrom-Json
$all|ForEach-Object{[pscustomobject]@{Name=$_.Name;Id=$_.Id;Image=$_.Image;Running=$_.State.Running}}|ConvertTo-Json|Set-Content (Join-Path $runtime 'containers-before-cutover.json')
$legacy=@($all|Where-Object {$_.State.Running -and $_.Config.Labels.'com.docker.compose.project' -eq 'workbench_appshell' -and $_.Config.Labels.'com.docker.compose.service' -in @('backend','pif-service')})
function Gate($name,$main,$arguments=@()){
    $envFile=Join-Path $runtime "$name-gate.env"
    $lines=@($old[$name].Config.Env)
    if(@($lines|Where-Object {$_ -match "`r|`n"}).Count){throw 'Multiline runtime values require a file-backed gate environment'}
    [IO.File]::WriteAllLines($envFile,[string[]]$lines,[Text.UTF8Encoding]::new($false))
    $network=if($name -eq 'workbench-api'){'workbench_appshell_default'}else{'workflow-platform-integration'}
    $dockerArgs=@('run','--rm','--network',$network,'--env-file',$envFile,'--entrypoint','java')
    foreach($mount in $old[$name].Mounts){$source=if($mount.Type -eq 'volume'){$mount.Name}else{$mount.Source};$dockerArgs+=@('-v',"${source}:$($mount.Destination):ro")}
    $jar=if($name -eq 'workbench-api'){'/app/backend.jar'}else{'/app/app.jar'}
    $dockerArgs+=@($release[$name].spec.template.spec.containers[0].image,"-Dloader.main=$main",'-cp',$jar,'org.springframework.boot.loader.launch.PropertiesLauncher')+$arguments
    Docker @dockerArgs
}
# These are the existing additive migration and permission gates, before any replacement.
Gate 'workflow-service' 'com.uobkh.workflowplatform.tools.MigrateApplication'
Gate 'case-api' 'com.uobkh.caseapi.tools.MigrateApplication'
Gate 'workbench-api' 'com.workbench.tools.MigrateWorkflowWatches'
Gate 'workbench-api' 'com.workbench.tools.MigrateInboxRabbit'
Gate 'workbench-api' 'com.workbench.tools.MigrateClientNotifications' @('--workflow-cases-only')
$frontend=(Docker inspect workbench_appshell-frontend-1|ConvertFrom-Json)[0]
$nginxVersion=(@($frontend.Config.Env|Where-Object {$_ -like 'NGINX_VERSION=*'})[0] -split '=',2)[1]
if($nginxVersion -notmatch '^\d+\.\d+\.\d+$'){throw 'Cannot determine the existing Nginx version for the routing bridge'}
$proxyImage="nginx:$nginxVersion-alpine"
Docker pull $proxyImage
$proxy=Join-Path $runtime 'proxy';New-Item -ItemType Directory -Force $proxy|Out-Null
$services=@{};$routes=@{
    gateway=@{port=4000;nodePort=30400;peer='workbench-api';aliases=@('backend','api');health='/health'}
    workflow=@{port=8080;nodePort=30800;peer='workflow-service';aliases=@('workflow-service');health='/actuator/health'}
    cases=@{port=8081;nodePort=30801;peer='case-api';aliases=@('case-api');health='/actuator/health'}
}
foreach($name in $routes.Keys){
    $route=$routes[$name]
    $config=@'
pid /tmp/nginx.pid;
error_log /dev/stderr notice;
events { worker_connections 1024; }
http {
  access_log /dev/stdout;
  client_body_temp_path /tmp/client-body;
  proxy_temp_path /tmp/proxy;
  fastcgi_temp_path /tmp/fastcgi;
  uwsgi_temp_path /tmp/uwsgi;
  scgi_temp_path /tmp/scgi;
  resolver 127.0.0.11 valid=10s ipv6=off;
  map $http_x_forwarded_proto $forwarded_proto { default $http_x_forwarded_proto; "" $scheme; }
  server {
    listen PROXY_PORT;
    client_max_body_size 64m;
    location / {
      set $upstream https://workflow-jwt-local-control-plane:NODE_PORT;
      proxy_pass $upstream$request_uri;
      proxy_http_version 1.1;
      proxy_set_header Host $http_host;
      proxy_set_header Connection "";
      proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
      proxy_set_header X-Forwarded-Proto $forwarded_proto;
      proxy_ssl_server_name on;
      proxy_ssl_name PEER_NAME;
      proxy_ssl_trusted_certificate /run/upstream-ca.crt;
      proxy_ssl_verify on;
      proxy_ssl_verify_depth 2;
      proxy_buffering off;
      proxy_read_timeout 300s;
    }
  }
}
'@
    $config=$config.Replace('NODE_PORT',[string]$route.nodePort).Replace('PEER_NAME',$route.peer).Replace('PROXY_PORT',[string]$route.port)
    $configFile=Join-Path $proxy "$name.conf";[IO.File]::WriteAllText($configFile,$config)
    $services[$name]=@{image=$proxyImage;user='101:101';read_only=$true;cap_drop=@('ALL');security_opt=@('no-new-privileges:true');tmpfs=@('/tmp:rw,size=64m,mode=1777');ports=@("$($route.port):$($route.port)");volumes=@(@{type='bind';source=$configFile;target='/etc/nginx/nginx.conf';read_only=$true},@{type='bind';source=(Join-Path $runtime 'material/ca.crt');target='/run/upstream-ca.crt';read_only=$true});networks=@{workbench=@{aliases=$route.aliases};integration=@{aliases=$route.aliases}};healthcheck=@{test=@('CMD','wget','-q','--spider',"http://127.0.0.1:$($route.port)$($route.health)");interval='5s';timeout='5s';retries=12;start_period='10s'}}
}
$composeFile=Join-Path $runtime 'proxies.json'
@{services=$services;networks=@{workbench=@{external=$true;name='workbench_appshell_default'};integration=@{external=$true;name='workflow-platform-integration'}}}|ConvertTo-Json -Depth 30|Set-Content -LiteralPath $composeFile
Docker compose -p workflow_jwt_local_proxy -f $composeFile config --quiet
function Snapshot($suffix){foreach($volume in @('workbench_appshell_pifdata','workbench_appshell_exportdata')){Docker run --rm -v "${volume}:/data:ro" -v "${backup}:/backup" alpine:3.23 tar -czf "/backup/$volume-$suffix.tgz" -C /data .}}
Snapshot 'before-stop'
$stopped=[Collections.Generic.List[string]]::new()
try{
    foreach($item in $legacy){Docker stop $item.Id;$stopped.Add($item.Id)}
    foreach($name in @('workbench-api','case-api','workflow-service')){Docker stop $old[$name].Id;$stopped.Add($old[$name].Id)}
    Snapshot 'final'
    Get-ChildItem -LiteralPath $backup -Filter '*.tgz'|Get-FileHash -Algorithm SHA256|Select-Object Path,Hash|ConvertTo-Json|Set-Content (Join-Path $backup 'archive-sha256.json')
    Kube -n $namespace scale deployment workbench-api workflow-service case-api --replicas=1
    foreach($name in @('workbench-api','workflow-service','case-api')){Kube -n $namespace rollout status deployment/$name --timeout=300s}
    Docker compose -p workflow_jwt_local_proxy -f $composeFile up -d --wait --wait-timeout 120
    # The unchanged frontend caches Docker DNS; refresh workers after the backend alias moves.
    Docker exec workbench_appshell-frontend-1 nginx -t
    Docker exec workbench_appshell-frontend-1 nginx -s reload
    foreach($url in @('http://localhost:4000/health','http://localhost:4000/ready','http://localhost:8080/actuator/health','http://localhost:8081/actuator/health','http://localhost:5173/ui/cases/manifest.json')){
        $passed=$false;$status=0
        for($attempt=0;$attempt -lt 12;$attempt++){
            try{$response=Invoke-WebRequest -Uri $url -TimeoutSec 5 -SkipHttpErrorCheck;$status=[int]$response.StatusCode;if($status -eq 200){$passed=$true;break}}catch{$status=0}
            Start-Sleep -Seconds 2
        }
        if(!$passed){throw "Cutover probe failed after bounded DNS/startup retry: $url HTTP $status"}
    }
}catch{
    $reason=$_.Exception.Message
    & kubectl --kubeconfig $kubeconfig --context kind-workflow-jwt-local -n $namespace scale deployment workbench-api workflow-service case-api --replicas=0 | Out-Null
    & kubectl --kubeconfig $kubeconfig --context kind-workflow-jwt-local -n $namespace wait pod -l 'app in (workbench-api,workflow-service,case-api)' --for=delete --timeout=120s | Out-Null
    & docker.exe compose -p workflow_jwt_local_proxy -f $composeFile stop | Out-Null
    # Never reintroduce simultaneous Node/PIF and Java writers on the shared files.
    foreach($name in @('workflow-service','case-api','workbench-api')){& docker.exe start $old[$name].Id|Out-Null}
    throw "Local JWT cutover rolled back to retained Java/Source containers: $reason"
}
[pscustomobject]@{CompletedAt=(Get-Date).ToString('o');Cluster='kind-workflow-jwt-local';Mode='jwt';BackupDirectory=$backup;LegacyWriters='retained stopped';ProxyCompose=$composeFile}|ConvertTo-Json|Set-Content (Join-Path $runtime 'cutover-complete.json')
Write-Output 'Gateway, Workflow and Case API now run as real local Kubernetes workloads in JWT mode. Existing localhost URLs, databases, application volumes, UI and broker ownership are preserved.'
