[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$KubeConfig,
    [Parameter(Mandatory)][string]$GatewayImage,
    [string]$KindPath = 'kind'
)
$ErrorActionPreference = 'Stop'
$namespace = 'workflow-jwt-lab'
$context = 'kind-workflow-jwt-lab'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$runtime = Join-Path $root '.local/service-jwt-lab/runtime'
function Kube {
    & kubectl --kubeconfig $KubeConfig --context $context @args
    if ($LASTEXITCODE -ne 0) { throw 'Local Kubernetes operation failed' }
}
# Never target an EKS context, change the user's kubeconfig, or overwrite an existing lab.
$config = & kubectl --kubeconfig $KubeConfig config view -o json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Cannot read local kubeconfig' }
$entry = @($config.contexts | Where-Object name -eq $context)
if ($entry.Count -ne 1) { throw 'Expected the dedicated kind-workflow-jwt-lab context' }
$cluster = @($config.clusters | Where-Object name -eq $entry[0].context.cluster)[0]
if (([uri]$cluster.cluster.server).Host -notin @('127.0.0.1','localhost','::1')) { throw 'Local loopback Kubernetes API required' }
if (Test-Path -LiteralPath $runtime) { throw 'Lab runtime already exists; use test-lab.ps1 to test it. Keys are never overwritten.' }
$existing = Kube get namespace $namespace --ignore-not-found -o name
if ($existing) { throw 'Lab namespace already exists; refusing to replace it' }
New-Item -ItemType Directory -Path $runtime | Out-Null
$password = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
[IO.File]::WriteAllText((Join-Path $runtime 'tls.password'),$password)
& docker run --rm -v "${runtime}:/lab" --entrypoint java $GatewayImage '-Dloader.main=com.workbench.tools.GenerateServiceSigningKey' -cp /app/backend.jar org.springframework.boot.loader.launch.PropertiesLauncher /lab/signing.jwk
if ($LASTEXITCODE -ne 0) { throw 'Gateway signing key generation failed' }
& docker run --rm -v "${runtime}:/lab" --entrypoint keytool maven:3.9-eclipse-temurin-21 -genkeypair -alias lab -keyalg EC -groupname secp256r1 -dname CN=workbench-api -ext 'SAN=dns:workbench-api,dns:workbench-api.workflow-jwt-lab.svc,dns:localhost' -validity 30 -storetype PKCS12 -keystore /lab/tls.p12 -storepass:file /lab/tls.password
if ($LASTEXITCODE -ne 0) { throw 'Local TLS key generation failed' }
& docker run --rm -v "${runtime}:/lab" --entrypoint keytool maven:3.9-eclipse-temurin-21 -exportcert -rfc -alias lab -keystore /lab/tls.p12 -storepass:file /lab/tls.password -file /lab/ca.crt
if ($LASTEXITCODE -ne 0) { throw 'Local TLS certificate export failed' }
& $KindPath load docker-image $GatewayImage --name workflow-jwt-lab
if ($LASTEXITCODE -ne 0) { throw 'Loading Gateway image into kind failed' }
Kube create namespace $namespace | Out-Null
Kube -n $namespace create secret generic service-jwt-lab --from-file="signing.jwk=$(Join-Path $runtime 'signing.jwk')" --from-file="tls.p12=$(Join-Path $runtime 'tls.p12')" --from-file="tls.password=$(Join-Path $runtime 'tls.password')" | Out-Null
Kube -n $namespace create configmap service-jwt-lab-ca --from-file="ca.crt=$(Join-Path $runtime 'ca.crt')" | Out-Null
$manifest = (Get-Content (Join-Path $PSScriptRoot 'lab.yaml') -Raw).Replace('LOCAL_GATEWAY_IMAGE',$GatewayImage)
$path = Join-Path $runtime 'lab.yaml'
[IO.File]::WriteAllText($path,$manifest)
Kube apply -f $path | Out-Null
Kube -n $namespace rollout status deployment/workbench-api --timeout=180s
Kube -n $namespace wait pod/case-api-client --for=condition=Ready --timeout=120s
& (Join-Path $PSScriptRoot 'test-lab.ps1') -KubeConfig $KubeConfig
