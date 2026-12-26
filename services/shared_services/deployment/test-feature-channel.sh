#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source deployment/feature-channel.sh
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
mkdir "$scratch/bin" "$scratch/state" "$scratch/tmp"
export TEST_CHANNEL_STATE="$scratch/state" TMPDIR="$scratch/tmp"
export PATH="$scratch/bin:$PATH"

# All kubectl operations below are local fixture files. No kubeconfig/network is used.
cat >"$scratch/bin/kubectl" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
[[ ${1:-} != --namespace ]] || shift 2
case ${1:-} in
  get)
    [[ ${TEST_CHANNEL_MODE:-} != get-denied ]] || exit 1
    if [[ $3 == shared-services-db-credentials ]]; then
      printf '%s\n' '{"kind":"Secret","type":"Opaque","data":{"EXPORT_SERVICE_PASSWORD":"Zml4dHVyZQ=="}}'
      exit 0
    fi
    if [[ $2 == configmap ]]; then
      [[ $3 == workbench-feature-trust && -f $TEST_CHANNEL_STATE/trust-configmap.json ]] || exit 1
      cat "$TEST_CHANNEL_STATE/trust-configmap.json"
      exit 0
    fi
    if [[ $3 == shared-inbox-credentials ]]; then
      printf '%s\n' '{"data":{"db.password":"Zml4dHVyZQ==","broker.password":"Zml4dHVyZQ==","gateway.key":"Zml4dHVyZQ=="}}'
      exit 0
    fi
    if [[ $3 == rds-admin ]]; then
      case "${*:4}" in
        *data.host*) printf '%s' fixture.invalid | base64 ;;
        *data.port*) printf '%s' 5432 | base64 ;;
        *) exit 1 ;;
      esac
      exit 0
    fi
    [[ ! -f $TEST_CHANNEL_STATE/secret.json ]] || cat "$TEST_CHANNEL_STATE/secret.json"
    ;;
  create)
    printf '%s\n' create >>"$TEST_CHANNEL_STATE/creates"
    [[ ${TEST_CHANNEL_MODE:-} != create-denied ]] || exit 1
    if [[ ${TEST_CHANNEL_MODE:-} == race ]]; then
      cp "$TEST_CHANNEL_STATE/winner.json" "$TEST_CHANNEL_STATE/secret.json"
      exit 1
    fi
    [[ ! -f $TEST_CHANNEL_STATE/secret.json ]] || exit 1
    [[ $2 == -f ]] && cp "$3" "$TEST_CHANNEL_STATE/secret.json"
    ;;
  *) exit 1 ;;
esac
MOCK
chmod +x "$scratch/bin/kubectl"

reset_fixture() {
  rm -f -- "$TEST_CHANNEL_STATE/secret.json" "$TEST_CHANNEL_STATE/creates" "$TEST_CHANNEL_STATE/winner.json"
  export TEST_CHANNEL_MODE=
}
valid_fixture() {
  jq -n '{apiVersion:"v1",kind:"Secret",type:"Opaque",
    metadata:{name:"workbench-feature-services",namespace:"dev"},
    data:{"channel.key":("fixture_existing_key_that_must_never_be_rotated_123456789"|@base64)}}' >"$1"
}
run_bootstrap() {
  ensure_feature_channel_secret dev workbench-feature-services channel.key >"$scratch/log" 2>&1
}
must_fail() {
  if run_bootstrap; then echo "FAIL: expected bootstrap rejection" >&2; exit 1; fi
}

reset_fixture
run_bootstrap
jq -e '.metadata.name == "workbench-feature-services" and .metadata.namespace == "dev" and .type == "Opaque"' "$TEST_CHANNEL_STATE/secret.json" >/dev/null
value=$(jq -r '.data["channel.key"]' "$TEST_CHANNEL_STATE/secret.json" | base64 -d)
[[ $value =~ ^[a-f0-9]{64}$ ]]
! grep -Fq "$value" "$scratch/log"
! grep -Fq "$(printf '%s' "$value" | base64 | tr -d '\n')" "$scratch/log"
[[ $(wc -l <"$TEST_CHANNEL_STATE/creates") -eq 1 ]]
cp "$TEST_CHANNEL_STATE/secret.json" "$scratch/original.json"
run_bootstrap
cmp "$scratch/original.json" "$TEST_CHANNEL_STATE/secret.json"
[[ $(wc -l <"$TEST_CHANNEL_STATE/creates") -eq 1 ]]
printf '%s\n' 'PASS missing Secret: created once; repeated deploy preserves key; no key in logs'

reset_fixture
valid_fixture "$TEST_CHANNEL_STATE/secret.json"
cp "$TEST_CHANNEL_STATE/secret.json" "$scratch/original.json"
run_bootstrap
cmp "$scratch/original.json" "$TEST_CHANNEL_STATE/secret.json"
[[ ! -f $TEST_CHANNEL_STATE/creates ]]
printf '%s\n' 'PASS existing Secret: reused without create/update/delete'

for invalid in missing-key short-key bad-base64 wrong-type; do
  reset_fixture
  valid_fixture "$scratch/valid.json"
  case $invalid in
    missing-key) jq 'del(.data["channel.key"])' "$scratch/valid.json" ;;
    short-key) jq '.data["channel.key"]=("short"|@base64)' "$scratch/valid.json" ;;
    bad-base64) jq '.data["channel.key"]="%%%"' "$scratch/valid.json" ;;
    wrong-type) jq '.type="kubernetes.io/basic-auth"' "$scratch/valid.json" ;;
  esac >"$TEST_CHANNEL_STATE/secret.json"
  cp "$TEST_CHANNEL_STATE/secret.json" "$scratch/original.json"
  must_fail
  cmp "$scratch/original.json" "$TEST_CHANNEL_STATE/secret.json"
  [[ ! -f $TEST_CHANNEL_STATE/creates ]]
done
printf '%s\n' 'PASS invalid existing Secret: rejected without replacement'

reset_fixture
valid_fixture "$TEST_CHANNEL_STATE/winner.json"
export TEST_CHANNEL_MODE=race
run_bootstrap
cmp "$TEST_CHANNEL_STATE/winner.json" "$TEST_CHANNEL_STATE/secret.json"
printf '%s\n' 'PASS concurrent first deploy: winning key reused'

for denied in get-denied create-denied; do
  reset_fixture
  export TEST_CHANNEL_MODE=$denied
  must_fail
  [[ ! -f $TEST_CHANNEL_STATE/secret.json ]]
done
printf '%s\n' 'PASS read/create permission failures: fail before deployment'

[[ -z $(find "$TMPDIR" -mindepth 1 -print -quit) ]]
jq -e 'has("privateChannel")|not' ../export_service/deployment/dev-deploy.json >/dev/null
jq -e 'any(.secrets[]; .name == "export-service-feature-signing" and .requiredKeys == ["signing.jwk"]) and
  .featureTrust.configMapName == "workbench-feature-trust" and
  all(.secrets[]; .name != "workbench-feature-services")' ../export_service/deployment/dev-deploy.json >/dev/null
for script in deployment/preflight.sh deployment/feature-channel.sh; do
  sed 's/\r$//' "$script" >"$scratch/syntax.sh"
  bash -n "$scratch/syntax.sh"
done
printf '%s\n' 'PASS export uses its own signing key and public trust config; retired common-key bootstrap is not invoked'

# Use fixture ConfigMaps with public placeholder keys.
source deployment/preflight.sh
trust_fixture() {  # $@ = peer ids
  jq -n --args '{data:{"trust.json":([$ARGS.positional[] | {key:.,
    value:{kty:"EC",crv:"P-256",x:("fixture-x-" + .),y:("fixture-y-" + .)}}] | from_entries | tojson)}}' "$@" \
    >"$TEST_CHANNEL_STATE/trust-configmap.json"
}
check_trust() {
  ( NAMESPACE=dev; kubectl=(kubectl --namespace dev)
    die() { echo "error: $*" >&2; exit 1; }
    verify_feature_trust ../export_service/deployment/dev-deploy.json ) >"$scratch/log" 2>&1
}
peers=(gateway client360 mastersearch inhousesystems export pif-service)
trust_fixture "${peers[@]}"
check_trust
for invalid in extra missing-pif missing-peer; do
  case $invalid in
    extra) trust_fixture "${peers[@]}" cdb ;;
    missing-pif) trust_fixture gateway client360 mastersearch inhousesystems export ;;
    missing-peer) trust_fixture gateway client360 mastersearch export pif-service ;;
  esac
  if check_trust; then echo "FAIL: trust registry ($invalid) was accepted" >&2; exit 1; fi
done
trust_fixture "${peers[@]}"
jq '.data["trust.json"] |= (fromjson | .["pif-service"].d = "private" | tojson)' "$TEST_CHANNEL_STATE/trust-configmap.json" >"$scratch/private.json"
cp "$scratch/private.json" "$TEST_CHANNEL_STATE/trust-configmap.json"
if check_trust; then echo "FAIL: private pif-service key was accepted" >&2; exit 1; fi
printf '%s\n' 'PASS trust preflight: exactly six peers; extra/missing peers and private keys rejected'
