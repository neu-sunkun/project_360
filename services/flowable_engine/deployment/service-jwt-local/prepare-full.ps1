[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$GatewayImage,
    [Parameter(Mandatory)][string]$WorkflowImage,
    [Parameter(Mandatory)][string]$CaseImage,
    [string]$KindPath = 'kind'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$runtime = Join-Path $root '.local/service-jwt-full'
$context = 'kind-workflow-jwt-local'
$namespace = 'workflow-jwt-local'
$node = 'workflow-jwt-local-control-plane'
$kubeconfig = Join-Path $runtime 'kubeconfig'
New-Item -ItemType Directory -Force $runtime | Out-Null
function Save-Json($path,$value) { [IO.File]::WriteAllText($path,($value | ConvertTo-Json -Depth 100),[Text.UTF8Encoding]::new($false)) }
function Docker {
    & docker.exe @args
    if ($LASTEXITCODE -ne 0) { throw "Docker operation failed: $($args[0])" }
}
function Kube {
    & kubectl --kubeconfig $kubeconfig --context $context @args
    if ($LASTEXITCODE -ne 0) { throw "Local Kubernetes operation failed: $($args[0])" }
}
$containers = @{
    'workbench-api'='workbench_gateway_api-api-1'
    'workflow-service'='workflow-platform-services-workflow-service-1'
    'case-api'='workflow-platform-services-case-api-1'
}
$images = @{'workbench-api'=$GatewayImage;'workflow-service'=$WorkflowImage;'case-api'=$CaseImage}
$states = @{}
foreach ($name in $containers.Keys) { $states[$name]=(Docker inspect $containers[$name] | ConvertFrom-Json)[0] }
$storageOwner=(Docker exec $containers['workbench-api'] stat -c '%u:%g' /app/pif-data).Trim().Split(':')
if ([int]$storageOwner[0] -eq 0) { throw 'Existing data volume needs an explicitly approved non-root ownership mapping' }
if (!(Test-Path -LiteralPath (Join-Path $runtime 'before-private.json'))) {
    throw 'Save the private pre-cutover runtime inventory before preparing this deployment'
}
$pif = (Docker volume inspect workbench_appshell_pifdata | ConvertFrom-Json)[0]
$exports = (Docker volume inspect workbench_appshell_exportdata | ConvertFrom-Json)[0]
if (!$pif.Mountpoint.StartsWith('/var/lib/docker/volumes/') -or !$exports.Mountpoint.StartsWith('/var/lib/docker/volumes/')) {
    throw 'Expected the existing Docker-managed PIF and export volume mountpoints'
}
$kindConfig = @{
    kind='Cluster';apiVersion='kind.x-k8s.io/v1alpha4'
    networking=@{apiServerAddress='127.0.0.1'}
    nodes=@(@{role='control-plane';extraMounts=@(
        @{hostPath=$pif.Mountpoint;containerPath='/workbench-storage/pif'},
        @{hostPath=$exports.Mountpoint;containerPath='/workbench-storage/exports'}
    );extraPortMappings=@(
        @{containerPort=30400;hostPort=14000;listenAddress='127.0.0.1'},
        @{containerPort=30800;hostPort=18080;listenAddress='127.0.0.1'},
        @{containerPort=30801;hostPort=18081;listenAddress='127.0.0.1'}
    )})
}
$kindFile=Join-Path $runtime 'kind.json';Save-Json $kindFile $kindConfig
$clusters=& $KindPath get clusters
if ($LASTEXITCODE -ne 0) { throw 'Cannot inventory local kind clusters' }
if ('workflow-jwt-local' -notin $clusters) {
    & $KindPath create cluster --name workflow-jwt-local --kubeconfig $kubeconfig --config $kindFile --wait 120s
    if ($LASTEXITCODE -ne 0) { throw 'Creating the dedicated local cluster failed' }
}
if (!(Test-Path -LiteralPath $kubeconfig)) { throw 'Dedicated local kubeconfig missing' }
$config=& kubectl --kubeconfig $kubeconfig config view -o json | ConvertFrom-Json
if (([uri]$config.clusters[0].cluster.server).Host -notin @('127.0.0.1','localhost','::1')) { throw 'Local loopback API required' }
$nodeState=(Docker inspect $node | ConvertFrom-Json)[0]
foreach ($mount in $kindConfig.nodes[0].extraMounts) {
    if (!@($nodeState.Mounts | Where-Object { $_.Source -eq $mount.hostPath -and $_.Destination -eq $mount.containerPath }).Count) {
        throw 'Kind node does not mount the exact existing application volume'
    }
}
foreach ($network in @('workbench_appshell_default','workflow-platform-integration')) {
    if ($network -notin $nodeState.NetworkSettings.Networks.PSObject.Properties.Name) { Docker network connect $network $node }
}
$deployed=Kube get deployments --all-namespaces -o json | ConvertFrom-Json
if(@($deployed.items | Where-Object {$_.metadata.namespace -eq $namespace -and $_.spec.replicas -gt 0}).Count){throw 'Preparation requires zero application replicas; use the recorded cutover/rollback procedure for an active deployment'}
# Docker Desktop's upstream DNS does not publish Compose aliases to Kubernetes.
# Retain those dependency names with addresses discovered from the existing containers.
$aliases=@{};$oldWriters=@($containers.Values)+@('workbench_appshell-backend-1','workbench_appshell-pif-service-1')
$active=Docker inspect @(Docker ps -q) | ConvertFrom-Json
foreach($item in $active){
    if($item.Name.TrimStart('/') -in $oldWriters -or $item.Name -like '/workflow-jwt-*'){continue}
    foreach($network in @('workbench_appshell_default','workflow-platform-integration')){
        $networkState=$item.NetworkSettings.Networks.$network
        if(!$networkState -or !$networkState.IPAddress){continue}
        foreach($alias in @($networkState.Aliases)+@($item.Name.TrimStart('/'))){
            if($alias -match '^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$' -and !$aliases.ContainsKey($alias)){$aliases[$alias]=$networkState.IPAddress}
        }
    }
}
$hostAliases=@($aliases.GetEnumerator()|Group-Object Value|ForEach-Object{@{ip=$_.Name;hostnames=@($_.Group|ForEach-Object Key)}})
foreach ($image in $images.Values) {
    & $KindPath load docker-image $image --name workflow-jwt-local
    if ($LASTEXITCODE -ne 0) { throw 'Loading a release image failed' }
}
$material=Join-Path $runtime 'material';New-Item -ItemType Directory -Force $material | Out-Null
if (!(Test-Path -LiteralPath (Join-Path $material 'signing.jwk'))) {
    Docker run --rm -v "${material}:/material" --entrypoint java $GatewayImage '-Dloader.main=com.workbench.tools.GenerateServiceSigningKey' -cp /app/backend.jar org.springframework.boot.loader.launch.PropertiesLauncher /material/signing.jwk
}
if (!(Test-Path -LiteralPath (Join-Path $material 'tls.p12'))) {
    [IO.File]::WriteAllText((Join-Path $material 'tls.password'),([guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')))
    Docker run --rm -v "${material}:/material" --entrypoint keytool maven:3.9-eclipse-temurin-21 -genkeypair -alias local -keyalg EC -groupname secp256r1 -dname CN=workbench-api -ext 'SAN=dns:workbench-api,dns:workflow-service,dns:case-api,dns:localhost,dns:workbench-api.workflow-jwt-local.svc,dns:workflow-service.workflow-jwt-local.svc,dns:case-api.workflow-jwt-local.svc' -validity 90 -storetype PKCS12 -keystore /material/tls.p12 '-storepass:file' /material/tls.password
    Docker run --rm -v "${material}:/material" --entrypoint keytool maven:3.9-eclipse-temurin-21 -exportcert -rfc -alias local -keystore /material/tls.p12 '-storepass:file' /material/tls.password -file /material/ca.crt
    # Retain the JRE's public roots for Entra, Graph and other existing HTTPS dependencies.
    Docker run --rm -v "${material}:/material" --entrypoint sh $GatewayImage -c 'cp /opt/java/openjdk/lib/security/cacerts /material/truststore'
    Docker run --rm -v "${material}:/material" --entrypoint keytool maven:3.9-eclipse-temurin-21 -importcert -noprompt -alias workflow-local -file /material/ca.crt -keystore /material/truststore -storepass changeit
}
$issuer='https://workbench-api:4000'
$clients=@{
    "system:serviceaccount:${namespace}:workflow-service"=@{service='workflow-service';grants=@{'workbench-api'=@('rbac.context','rbac.identity','rbac.groups','case-session.verify');'case-api'=@('case.creator.read')}}
    "system:serviceaccount:${namespace}:case-api"=@{service='case-api';grants=@{'workbench-api'=@('rbac.context','rbac.identity','rbac.groups','case-session.verify','case-results.publish');'workflow-service'=@('case.catalog.user','case.catalog.service','case.start.user','case.start.service','case.read.user','case.read.service','case.responsibilities.user','case.responsibilities.service','case.recover.user')}}
}
$resources=[Collections.Generic.List[object]]::new()
$resources.Add(@{apiVersion='v1';kind='Namespace';metadata=@{name=$namespace}})
$resources.Add(@{apiVersion='v1';kind='ConfigMap';metadata=@{name='service-clients';namespace=$namespace};data=@{'clients.json'=($clients|ConvertTo-Json -Depth 10 -Compress)}})
$resources.Add(@{apiVersion='v1';kind='Secret';metadata=@{name='service-signing';namespace=$namespace};type='Opaque';data=@{'signing.jwk'=[Convert]::ToBase64String([IO.File]::ReadAllBytes((Join-Path $material 'signing.jwk')))}})
$tls=@{};foreach($file in @('tls.p12','tls.password','truststore')){$tls[$file]=[Convert]::ToBase64String([IO.File]::ReadAllBytes((Join-Path $material $file)))}
$resources.Add(@{apiVersion='v1';kind='Secret';metadata=@{name='service-tls';namespace=$namespace};type='Opaque';data=$tls})
$resources.Add(@{apiVersion='v1';kind='ConfigMap';metadata=@{name='service-ca';namespace=$namespace};data=@{'ca.crt'=[IO.File]::ReadAllText((Join-Path $material 'ca.crt'))}})
$resources.Add(@{apiVersion='rbac.authorization.k8s.io/v1';kind='ClusterRole';metadata=@{name='workflow-jwt-local-token-review'};rules=@(@{apiGroups=@('authentication.k8s.io');resources=@('tokenreviews');verbs=@('create')})})
$resources.Add(@{apiVersion='rbac.authorization.k8s.io/v1';kind='ClusterRoleBinding';metadata=@{name='workflow-jwt-local-token-review'};roleRef=@{apiGroup='rbac.authorization.k8s.io';kind='ClusterRole';name='workflow-jwt-local-token-review'};subjects=@(@{kind='ServiceAccount';name='workbench-api';namespace=$namespace})})
foreach ($name in $containers.Keys) {
    $resources.Add(@{apiVersion='v1';kind='ServiceAccount';metadata=@{name=$name;namespace=$namespace};automountServiceAccountToken=$false})
    $settings=@{};foreach($line in $states[$name].Config.Env){$p=$line -split '=',2;if($p[0] -notin @('PATH','JAVA_HOME','JAVA_VERSION','LANG','LANGUAGE','LC_ALL','EXECUTION_RECOVERY_GATEWAY_KEY_FILE','EXECUTION_RECOVERY_CASE_KEY_FILE','DELEGATION_GATEWAY_KEY_FILE')){$settings[$p[0]]=$p[1]}}
    $settings.SERVICE_AUTH_MODE='jwt';$settings.TZ='Asia/Singapore'
    $settings.SERVER_SSL_ENABLED='true';$settings.SERVER_SSL_KEY_STORE='file:/run/service-tls/tls.p12';$settings.SERVER_SSL_KEY_STORE_TYPE='PKCS12'
    $settings.JAVA_TOOL_OPTIONS=($settings.JAVA_TOOL_OPTIONS+' -Djavax.net.ssl.trustStore=/run/service-tls/truststore -Djavax.net.ssl.trustStorePassword=changeit').Trim()
    $settings.SPRING_LIFECYCLE_TIMEOUT_PER_SHUTDOWN_PHASE='20s'
    $mounts=[Collections.Generic.List[object]]::new();$volumes=[Collections.Generic.List[object]]::new()
    $mounts.Add(@{name='tls';mountPath='/run/service-tls';readOnly=$true});$volumes.Add(@{name='tls';secret=@{secretName='service-tls';defaultMode=288}})
    $mounts.Add(@{name='tmp';mountPath='/tmp'});$volumes.Add(@{name='tmp';emptyDir=@{}})
    $files=@{};$index=0;$copy=Join-Path $runtime "mounts/$name";New-Item -ItemType Directory -Force $copy|Out-Null
    foreach($mount in $states[$name].Mounts | Where-Object Type -eq bind) {
        if($mount.Destination -in @('/run/secrets/execution-recovery-case','/run/secrets/execution-recovery-gateway')){continue}
        & docker exec $containers[$name] test -f $mount.Destination
        if($LASTEXITCODE -ne 0){throw "Expected a file mount for $name at $($mount.Destination)"}
        $key="f$index";$file=Join-Path $copy $key;Docker cp "$($containers[$name]):$($mount.Destination)" $file
        $files[$key]=[Convert]::ToBase64String([IO.File]::ReadAllBytes($file))
        $mounts.Add(@{name='retained-files';mountPath=$mount.Destination;subPath=$key;readOnly=$true});$index++
    }
    $resources.Add(@{apiVersion='v1';kind='Secret';metadata=@{name="$name-files";namespace=$namespace};type='Opaque';data=$files})
    $volumes.Add(@{name='retained-files';secret=@{secretName="$name-files";defaultMode=288}})
    $port=8080;$nodePort=30800;$memory='1536Mi';$health='/actuator/health/readiness';$liveness='/actuator/health/liveness'
    if($name -eq 'workbench-api') {
        $port=4000;$nodePort=30400;$memory='1Gi';$health='/health';$liveness='/health'
        $settings.SERVICE_JWT_ISSUER=$issuer;$settings.SERVICE_JWT_TRANSPORT='tls';$settings.SERVICE_JWT_SIGNING_KEY_FILE='/run/service-signing/signing.jwk';$settings.SERVICE_JWT_CLIENTS_FILE='/run/service-clients/clients.json'
        $settings.SERVICE_WORKLOAD_AUDIENCE='workbench-service-exchange';$settings.SERVICE_KUBERNETES_API='https://kubernetes.default.svc';$settings.SERVICE_KUBERNETES_CA_FILE='/run/reviewer/ca.crt';$settings.SERVICE_KUBERNETES_TOKEN_FILE='/run/reviewer/token'
        $settings.MS_WORKFLOW_PLATFORM_BASE_URL='https://workflow-service:8080';$settings.MS_WORKFLOW_PLATFORM_CASES_BASE_URL='https://case-api:8081'
        $mounts.Add(@{name='signing';mountPath='/run/service-signing';readOnly=$true});$volumes.Add(@{name='signing';secret=@{secretName='service-signing';defaultMode=288}})
        $mounts.Add(@{name='clients';mountPath='/run/service-clients';readOnly=$true});$volumes.Add(@{name='clients';configMap=@{name='service-clients'}})
        $mounts.Add(@{name='reviewer';mountPath='/run/reviewer';readOnly=$true});$volumes.Add(@{name='reviewer';projected=@{defaultMode=288;sources=@(@{serviceAccountToken=@{path='token';audience='https://kubernetes.default.svc.cluster.local';expirationSeconds=600}},@{configMap=@{name='kube-root-ca.crt';items=@(@{key='ca.crt';path='ca.crt'})}})}})
        $mounts.Add(@{name='pif';mountPath='/app/pif-data'});$volumes.Add(@{name='pif';hostPath=@{path='/workbench-storage/pif';type='Directory'}})
        $mounts.Add(@{name='exports';mountPath='/app/export-data'});$volumes.Add(@{name='exports';hostPath=@{path='/workbench-storage/exports';type='Directory'}})
    } else {
        $settings.WORKBENCH_RBAC_URL=$issuer
        $settings.SERVICE_AUTH_ISSUER=$issuer;$settings.SERVICE_AUTH_GATEWAY_URL=$issuer;$settings.SERVICE_AUTH_TRANSPORT='tls';$settings.SERVICE_AUTH_SUBJECT=$name;$settings.SERVICE_AUTH_WORKLOAD_TOKEN_FILE='/run/service-workload/token'
        $settings.CASE_NOTIFICATIONS_WORKBENCH_URL=$issuer
        $mounts.Add(@{name='workload';mountPath='/run/service-workload';readOnly=$true});$volumes.Add(@{name='workload';projected=@{defaultMode=288;sources=@(@{serviceAccountToken=@{path='token';audience='workbench-service-exchange';expirationSeconds=600}})}})
        if($name -eq 'case-api'){$port=8081;$nodePort=30801;$memory='1Gi';$settings.WORKFLOW_SERVICE_URL='https://workflow-service:8080'}
        else{
            $settings.CASE_API_URL='https://case-api:8081'
            $settings.FEATURE_TRUST_FILE='/run/config/workbench-feature-trust/trust.json'
            $mounts.Add(@{name='workbench-feature-trust';mountPath='/run/config/workbench-feature-trust';readOnly=$true})
            $volumes.Add(@{name='workbench-feature-trust';configMap=@{name='workbench-feature-trust';optional=$true}})
        }
    }
    $settings.SERVER_PORT=[string]$port
    $resources.Add(@{apiVersion='v1';kind='Secret';metadata=@{name="$name-env";namespace=$namespace};type='Opaque';stringData=$settings})
    $container=@{name='app';image=$images[$name];imagePullPolicy='Never';envFrom=@(@{secretRef=@{name="$name-env"}});env=@(@{name='SERVER_SSL_KEY_STORE_PASSWORD';valueFrom=@{secretKeyRef=@{name='service-tls';key='tls.password'}}});ports=@(@{name='https';containerPort=$port});volumeMounts=$mounts.ToArray();resources=@{requests=@{cpu='100m';memory='256Mi'};limits=@{memory=$memory}};securityContext=@{allowPrivilegeEscalation=$false;readOnlyRootFilesystem=$true;capabilities=@{drop=@('ALL')}};startupProbe=@{httpGet=@{path=$liveness;port='https';scheme='HTTPS'};periodSeconds=5;failureThreshold=60};livenessProbe=@{httpGet=@{path=$liveness;port='https';scheme='HTTPS'};periodSeconds=10};readinessProbe=@{httpGet=@{path=$health;port='https';scheme='HTTPS'};periodSeconds=5}}
    $uid=1000;$gid=0
    if($name -eq 'workbench-api'){$uid=[int]$storageOwner[0];$gid=[int]$storageOwner[1]}
    $resources.Add(@{apiVersion='apps/v1';kind='Deployment';metadata=@{name=$name;namespace=$namespace};spec=@{replicas=0;strategy=@{type='Recreate'};selector=@{matchLabels=@{app=$name}};template=@{metadata=@{labels=@{app=$name}};spec=@{serviceAccountName=$name;automountServiceAccountToken=$false;hostAliases=$hostAliases;terminationGracePeriodSeconds=30;securityContext=@{runAsNonRoot=$true;runAsUser=$uid;runAsGroup=$gid;fsGroup=$gid;seccompProfile=@{type='RuntimeDefault'}};containers=@($container);volumes=$volumes.ToArray()}}}})
    $resources.Add(@{apiVersion='v1';kind='Service';metadata=@{name=$name;namespace=$namespace};spec=@{type='NodePort';selector=@{app=$name};ports=@(@{name='https';port=$port;targetPort='https';nodePort=$nodePort})}})
}
$manifest=Join-Path $runtime 'resources-private.json';Save-Json $manifest @{apiVersion='v1';kind='List';items=$resources.ToArray()}
Kube apply -f $manifest | Out-Null
Write-Output 'Prepared three JWT deployments at zero replicas, retained all runtime settings and unrelated file credentials, and mounted the exact existing data volumes.'
Write-Output 'No application writer has been started or replaced. Run the guarded cutover after migration gates and backups pass.'
