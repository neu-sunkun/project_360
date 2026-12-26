#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source ../shared_services/deployment/preflight.sh
die() { echo "error: $*" >&2; exit 1; }
NAMESPACE=dev
kubectl=(fixture_kubectl)
fixture_kubectl() {
  [[ ${MODE:-valid} != absent ]] || return 1
  jq -n --arg mode "${MODE:-valid}" '
    ["gateway","client360","mastersearch","inhousesystems","export","pif-service"] |
    map({key:.,value:{kty:"EC",crv:"P-256",x:"fixture",y:"fixture"}}) | from_entries |
    (if $mode == "private" then .gateway.d="PRIVATE_FIXTURE_MUST_NOT_BE_PRINTED" else . end) |
    (if $mode == "pif-private" then .["pif-service"].d="PRIVATE_FIXTURE_MUST_NOT_BE_PRINTED" else . end) |
    (if $mode == "missing" then del(.export) else . end) |
    (if $mode == "five" then del(.["pif-service"]) else . end) |
    (if $mode == "wrong-curve" then .gateway.crv="P-384" else . end) |
    (if $mode == "extra" then .reporting={kty:"EC",crv:"P-256",x:"fixture",y:"fixture"} else . end) |
    {data:{"trust.json":tojson}}'
}
for MODE in absent private pif-private missing five wrong-curve extra; do
  if (verify_feature_trust deployment/dev-deploy.json) >/dev/null 2>&1; then
    echo "FAIL accepted $MODE" >&2; exit 1
  fi
done
MODE=valid verify_feature_trust deployment/dev-deploy.json
printf '%s\n' 'PASS public trust preflight: six-member registry accepted; five-member/missing/extra/private/wrong-curve registries rejected'
