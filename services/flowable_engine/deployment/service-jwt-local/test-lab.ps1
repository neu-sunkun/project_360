[CmdletBinding()]
param([Parameter(Mandatory)][string]$KubeConfig)
$ErrorActionPreference = 'Stop'
# Fixed dedicated local context. Tokens and responses stay inside the lab pod.
$script = @'
set -eu
curl() { command curl --connect-timeout 3 --max-time 10 "$@"; }
url=https://workbench-api:4000
exchange() {
  curl --silent --show-error --cacert /run/ca/ca.crt -o /tmp/response -w '%{http_code}' \
    -H "Authorization: Bearer $(cat "$1")" -H 'Content-Type: application/json' \
    --data "$2" "$url/api/service-auth/token"
}
request='{"audience":"workflow-service","scopes":["case.read.service"]}'
test "$(exchange /run/workload/token "$request")" = 200
grep -q '"expires_in":60' /tmp/response
echo 'PASS real pod-bound ServiceAccount exchange over verified TLS'
service=$(sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p' /tmp/response)
test -n "$service"
test "$(curl --silent --show-error --cacert /run/ca/ca.crt -H "Authorization: Bearer $service" -o /tmp/user -w '%{http_code}' "$url/api/me")" = 401
echo 'PASS service JWT cannot replace an Entra user token'
test "$(curl --silent --show-error --cacert /run/ca/ca.crt -H "X-Service-Authorization: Bearer $service" \
  -H 'X-Workflow-Service-Key: legacy-key' -H 'Content-Type: application/json' --data '{"action":"context","actor":"fixture"}' \
  -o /tmp/user -w '%{http_code}' "$url/api/rbac/internal/workflow")" = 403
echo 'PASS receiving API rejects a JWT for a different audience without key fallback'
unset service
test "$(exchange /run/workload/token '{"audience":"workflow-service","scopes":["case.recover.user"]}')" = 403
echo 'PASS ungranted operator permission rejected'
test "$(exchange /run/workload/wrong-audience "$request")" = 401
echo 'PASS Kubernetes token audience enforced'
printf 'invalid' > /tmp/invalid-token
test "$(exchange /tmp/invalid-token "$request")" = 401
echo 'PASS invalid workload token rejected'
test "$(curl --silent --show-error --cacert /run/ca/ca.crt -o /tmp/keys -w '%{http_code}' "$url/api/service-auth/jwks.json")" = 200
grep -q '"kty":"EC"' /tmp/keys
if grep -q '"d":' /tmp/keys; then exit 1; fi
echo 'PASS JWKS contains only public verification keys'
test "$(curl --silent --show-error --cacert /run/ca/ca.crt -o /tmp/user -w '%{http_code}' "$url/api/me")" = 401
echo 'PASS unsigned-in user route remains protected'
rm -f /tmp/response /tmp/invalid-token /tmp/keys /tmp/user
'@
$shellSource = $script.Replace("`r`n", "`n").Replace("`r", "`n")
$encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($shellSource))
$command = "printf %s $encoded | base64 -d > /tmp/jwt-contract-check.sh && sh /tmp/jwt-contract-check.sh"
& kubectl --kubeconfig $KubeConfig --context kind-workflow-jwt-lab -n workflow-jwt-lab exec case-api-client -- sh -c $command
if ($LASTEXITCODE -ne 0) { throw 'Local service JWT smoke test failed' }
