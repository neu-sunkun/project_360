[CmdletBinding()]
param([switch]$KeepProbePods)
$ErrorActionPreference='Stop'
$root=Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$runtime=Join-Path $root '.local/service-jwt-full'
$kubeconfig=Join-Path $runtime 'kubeconfig'
function Kube { & kubectl --kubeconfig $kubeconfig --context kind-workflow-jwt-local @args; if($LASTEXITCODE -ne 0){throw 'Local JWT verification operation failed'} }
function Invoke-ProbeScript([string]$Pod, [string]$Script) {
    # Windows checkouts can put CRLF inside here-strings. Linux sh treats the CR
    # in "set -eu" as an option. Normalise it, and avoid native argument quoting
    # of the multiline shell source by transporting UTF-8 as one base64 word.
    $shellSource = $Script.Replace("`r`n", "`n").Replace("`r", "`n")
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($shellSource))
    $command = "printf %s $encoded | base64 -d > /tmp/jwt-contract-check.sh && sh /tmp/jwt-contract-check.sh"
    Kube -n workflow-jwt-local exec $Pod '--' sh -c $command
}
$config=& kubectl --kubeconfig $kubeconfig config view -o json|ConvertFrom-Json
$selected=@($config.contexts|Where-Object name -eq 'kind-workflow-jwt-local')
if($LASTEXITCODE -ne 0 -or $selected.Count -ne 1){throw 'Dedicated local Kubernetes context required'}
$cluster=@($config.clusters|Where-Object name -eq $selected[0].context.cluster)[0]
if(!$cluster -or ([uri]$cluster.cluster.server).Host -notin @('127.0.0.1','localhost','::1')){throw 'Refusing a non-local Kubernetes API'}
$ca=@{apiVersion='v1';kind='ConfigMap';metadata=@{name='service-ca';namespace='workflow-jwt-local'};data=@{'ca.crt'=[IO.File]::ReadAllText((Join-Path $runtime 'material/ca.crt'))}}
$ca|ConvertTo-Json -Depth 10|Set-Content (Join-Path $runtime 'public-ca.json');Kube apply -f (Join-Path $runtime 'public-ca.json')|Out-Null
foreach($role in @('case-api','workflow-service')){
    $pod=@{apiVersion='v1';kind='Pod';metadata=@{name="jwt-check-$role";namespace='workflow-jwt-local';labels=@{purpose='jwt-contract-check'}};spec=@{serviceAccountName=$role;automountServiceAccountToken=$false;restartPolicy='Never';securityContext=@{runAsNonRoot=$true;runAsUser=1000;runAsGroup=1000;fsGroup=1000;seccompProfile=@{type='RuntimeDefault'}};containers=@(@{name='check';image='curlimages/curl:8.16.0';command=@('sh','-c','sleep 3600');resources=@{requests=@{cpu='10m';memory='16Mi'};limits=@{memory='64Mi'}};securityContext=@{allowPrivilegeEscalation=$false;readOnlyRootFilesystem=$true;capabilities=@{drop=@('ALL')}};volumeMounts=@(@{name='workload';mountPath='/run/workload';readOnly=$true},@{name='ca';mountPath='/run/ca';readOnly=$true},@{name='tmp';mountPath='/tmp'})});volumes=@(@{name='workload';projected=@{defaultMode=288;sources=@(@{serviceAccountToken=@{path='token';audience='workbench-service-exchange';expirationSeconds=600}},@{serviceAccountToken=@{path='wrong-audience';audience='unrelated-service';expirationSeconds=600}})}},@{name='ca';configMap=@{name='service-ca'}},@{name='tmp';emptyDir=@{}})}}
    $file=Join-Path $runtime "$role-probe.json";$pod|ConvertTo-Json -Depth 30|Set-Content $file;Kube apply -f $file|Out-Null
    Kube -n workflow-jwt-local wait "pod/jwt-check-$role" --for=condition=Ready --timeout=90s|Out-Null
}
$case=@'
set -eu
curl() { command curl --connect-timeout 3 --max-time 10 --cacert /run/ca/ca.crt --silent --show-error "$@"; }
exchange() { curl -o /tmp/token -w '%{http_code}' -H "Authorization: Bearer $(cat "$1")" -H 'Content-Type: application/json' --data "$2" https://workbench-api:4000/api/service-auth/token; }
token() { sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p' /tmp/token; }
test "$(exchange /run/workload/token '{"audience":"workflow-service","scopes":["case.catalog.service"]}')" = 200
catalog=$(token);test -n "$catalog"
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $catalog" https://workflow-service:8080/api/v1/internal/case-workflows/catalog)" = 200
echo 'PASS Case identity reads Workflow catalog through scoped JWT'
test "$(curl -o /tmp/result -w '%{http_code}' https://case-api:8081/api/v1/workflow-catalog/main)" = 200
echo 'PASS actual Case API to Workflow API catalog call uses its projected identity and JWT'
test "$(curl -o /tmp/result -w '%{http_code}' -H 'X-Case-Service-Key: legacy-key' https://workflow-service:8080/api/v1/internal/case-workflows/catalog)" = 403
echo 'PASS private Workflow endpoint rejects legacy-key-only request in JWT mode'
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $catalog" https://workflow-service:8080/api/v1/internal/case-workflows/failed)" = 403
echo 'PASS receiver rejects a valid JWT with the wrong operation scope'
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $catalog" https://case-api:8081/api/v1/internal/cases/0)" = 403
echo 'PASS Case receiver rejects the wrong audience and caller'
test "$(exchange /run/workload/token '{"audience":"workflow-service","scopes":["case.read.service"]}')" = 200
read=$(token)
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $read" https://workflow-service:8080/api/v1/internal/case-workflows/failed)" = 200
echo 'PASS bounded native-CASE reconciliation projection works without a user'
test "$(exchange /run/workload/token '{"audience":"workflow-service","scopes":["case.recover.user"]}')" = 200
recover=$(token)
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $recover" -H 'Content-Type: application/json' --data '{"variables":{},"caseId":"0","workflowKey":"fixture","businessKey":"fixture"}' https://workflow-service:8080/api/v1/internal/case-workflows/failures/00000000-0000-0000-0000-000000000001/restart)" = 403
echo 'PASS service JWT alone cannot authorize operator recovery'
status=$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $catalog" https://case-api:8081/api/v1/cases/page)
test "$status" = 401 -o "$status" = 403
test "$(curl -o /tmp/result -w '%{http_code}' -H "Authorization: Bearer $catalog" https://workbench-api:4000/api/me)" = 401
echo 'PASS user Case and Gateway endpoints still require an Entra user'
test "$(exchange /run/workload/wrong-audience '{"audience":"workflow-service","scopes":["case.read.service"]}')" = 401
test "$(exchange /run/workload/token '{"audience":"case-api","scopes":["case.creator.read"]}')" = 403
echo 'PASS workload audience and caller grant allowlists are enforced'
test "$(curl -o /tmp/jwks -w '%{http_code}' https://workbench-api:4000/api/service-auth/jwks.json)" = 200
if grep -q '"d":' /tmp/jwks; then exit 1; fi
echo 'PASS dedicated JWKS exposes public keys only'
rm -f /tmp/token /tmp/result /tmp/jwks
'@
$workflow=@'
set -eu
curl() { command curl --connect-timeout 3 --max-time 10 --cacert /run/ca/ca.crt --silent --show-error "$@"; }
exchange() { curl -o /tmp/token -w '%{http_code}' -H "Authorization: Bearer $(cat /run/workload/token)" -H 'Content-Type: application/json' --data "$1" https://workbench-api:4000/api/service-auth/token; }
token() { sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p' /tmp/token; }
test "$(exchange '{"audience":"case-api","scopes":["case.creator.read"]}')" = 200
creator=$(token)
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $creator" https://case-api:8081/api/v1/internal/cases/0)" = 404
echo 'PASS Workflow identity authenticates to the Case-owned creator projection'
test "$(exchange '{"audience":"workbench-api","scopes":["rbac.groups"]}')" = 200
groups=$(token)
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $groups" -H 'Content-Type: application/json' --data '{"action":"groups","search":"","page":0,"size":1}' https://workbench-api:4000/api/rbac/internal/workflow)" = 200
echo 'PASS unattended current Gateway group lookup authenticates with Workflow JWT'
test "$(exchange '{"audience":"workbench-api","scopes":["rbac.identity"]}')" = 200
identity=$(token)
test "$(curl -o /tmp/result -w '%{http_code}' -H "X-Service-Authorization: Bearer $identity" -H 'Content-Type: application/json' --data '{"action":"identity"}' https://workbench-api:4000/api/rbac/internal/workflow)" = 401
echo 'PASS service identity does not supply an absent user identity'
rm -f /tmp/token /tmp/result
'@
try {
    Invoke-ProbeScript -Pod jwt-check-case-api -Script $case
    Invoke-ProbeScript -Pod jwt-check-workflow-service -Script $workflow
    foreach($url in @('http://localhost:4000/health','http://localhost:4000/ready','http://localhost:8080/actuator/health','http://localhost:8081/actuator/health','http://localhost:5173/ui/cases/manifest.json')){
        $r=Invoke-WebRequest $url -SkipHttpErrorCheck -TimeoutSec 10;if([int]$r.StatusCode -ne 200){throw "Local route unhealthy: $url"}
        Write-Output "PASS preserved local route $url"
    }
}finally{
    if(!$KeepProbePods){Kube -n workflow-jwt-local delete pod jwt-check-case-api jwt-check-workflow-service --ignore-not-found --wait=false|Out-Null}
}
