#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
args=(workbench-api deployment/chart -n dev -f deployment/dev.yaml
  --set registry=example.invalid --set api.image.tag=fixture --set database.host=fixture.invalid)
helm lint deployment/chart -n dev -f deployment/dev.yaml "${args[@]:6}" >/dev/null
helm template "${args[@]}" >"$scratch/defaults"
grep -q 'http://shared-inbox:8083' "$scratch/defaults"
grep -q 'secretName: "shared-inbox-credentials"' "$scratch/defaults"
grep -q 'key: "gateway.key", path: gateway.key' "$scratch/defaults"
printf '%s\n' 'PASS default EKS values link to the sharedservices inbox and matching key reference'
grep -A1 'name: INBOX_REVISION_CHECK_INTERVAL_MS' "$scratch/defaults" | grep -q '15000'
helm template "${args[@]}" --set sharedInbox.revisionCheckIntervalMs=30000 >"$scratch/interval"
grep -A1 'name: INBOX_REVISION_CHECK_INTERVAL_MS' "$scratch/interval" | grep -q '30000'
for interval in 0 100 300001 invalid; do
  if helm template "${args[@]}" --set sharedInbox.revisionCheckIntervalMs="$interval" >"$scratch/invalid-interval" 2>"$scratch/error"; then exit 1; fi
done
printf '%s\n' 'PASS bounded gateway revision-check interval reaches the application'
if helm template "${args[@]}" --set sharedInbox.url= >"$scratch/missing" 2>"$scratch/error"; then
  echo 'FAIL missing inbox configuration was accepted' >&2; exit 1
fi
grep -q 'sharedInbox.url must identify the deployed shared inbox service' "$scratch/error"
printf '%s\n' 'PASS missing shared inbox stays blocked'
if helm template "${args[@]}" --set sharedInbox.secretName= >"$scratch/missing" 2>"$scratch/error"; then exit 1; fi
grep -q 'sharedInbox.secretName must contain the shared inbox private API key' "$scratch/error"
printf '%s\n' 'PASS missing inbox key reference stays blocked'

# Source the production function only; fake kubectl never accesses a cluster.
source deployment/preflight.sh
die() { echo "error: $*" >&2; exit 1; }
NAMESPACE=dev
kubectl=(fixture_kubectl)
fixture_kubectl() {
  [[ ${MOCK_INBOX_SECRET:-present} != absent ]] || return 1
  printf '%s\n' "${MOCK_INBOX_JSON:-}"
}
export SHARED_INBOX_URL=http://fixture-inbox.dev.svc.cluster.local:8083
export SHARED_INBOX_SECRET_NAME=fixture-inbox-key
export SHARED_INBOX_SECRET_KEY=gateway.key
export MOCK_INBOX_JSON='{"data":{"gateway.key":"Zml4dHVyZQ=="}}'
set_args=()
configure_shared_inbox
helm lint deployment/chart -n dev -f deployment/dev.yaml "${args[@]:6}" "${set_args[@]}" >/dev/null
helm template "${args[@]}" "${set_args[@]}" >"$scratch/rendered"
grep -q 'http://fixture-inbox.dev.svc.cluster.local:8083' "$scratch/rendered"
grep -q 'secretName: "fixture-inbox-key"' "$scratch/rendered"
grep -q 'key: "gateway.key", path: gateway.key' "$scratch/rendered"
! grep -q 'Zml4dHVyZQ==' "$scratch/rendered"
printf '%s\n' 'PASS supplied URL/Secret reach Helm; no key material in rendered gateway'

MOCK_INBOX_SECRET=absent
if (configure_shared_inbox) >"$scratch/out" 2>&1; then exit 1; fi
grep -q 'Cannot read shared inbox Secret' "$scratch/out"
MOCK_INBOX_SECRET=present
MOCK_INBOX_JSON='{"data":{"other.key":"Zml4dHVyZQ=="}}'
if (configure_shared_inbox) >"$scratch/out" 2>&1; then exit 1; fi
grep -q 'has no nonempty gateway.key' "$scratch/out"
printf '%s\n' 'PASS missing Secret or key rejects deployment before upgrade'

MOCK_INBOX_JSON='{"data":{"gateway.key":"Zml4dHVyZQ=="}}'
SHARED_INBOX_URL=http://user:password@fixture.invalid
if (configure_shared_inbox) >"$scratch/out" 2>&1; then exit 1; fi
printf '%s\n' 'PASS credentials in inbox URL rejected'

unset SHARED_INBOX_URL SHARED_INBOX_SECRET_NAME SHARED_INBOX_SECRET_KEY
set_args=()
configure_shared_inbox
[[ ${#set_args[@]} -eq 0 ]]
bash -n deployment/preflight.sh
printf '%s\n' 'PASS explicit values-file configuration remains supported'
