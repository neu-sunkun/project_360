#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
source deployment/preflight.sh
die() { echo "error: $*" >&2; exit 1; }
NAMESPACE=dev
kubectl=(fixture_kubectl)
fixture_kubectl() {
  local name=$3
  [[ ${MODE:-ready} != absent ]] || return 1
  if [[ ${MODE:-ready} == missing-key ]]; then echo '{"data":{}}'; return; fi
  jq -n --arg name "$name" --slurpfile descriptor "$DESC" '
    {data: (($descriptor[0].secrets[] | select(.name==$name) | .requiredKeys // [])
      | map({key:.,value:"Zml4dHVyZQ=="}) | from_entries)}'
}
for DESC in ../export_service/deployment/dev-deploy.json ../notification_inbox_service/deployment/dev-deploy.json; do
  jq -e '[.secrets[].requiredKeys[]] | all(. != "INBOX_DB_URL" and . != "INBOX_DB_USERNAME" and . != "INBOX_RABBITMQ_HOST" and . != "MASTERSEARCH_SERVICE_URL" and . != "INHOUSESYSTEMS_SERVICE_URL" and . != "WORKBENCH_GATEWAY_URL")' "$DESC" >/dev/null
  release=$(jq -r .release "$DESC")
  for MODE in absent missing-key; do
    if (verify_required_secrets "$DESC") >"$scratch/out" 2>&1; then
      echo "FAIL accepted $MODE for $release" >&2; exit 1
    fi
    ! grep -q 'Zml4dHVyZQ==' "$scratch/out"
    printf 'PASS %s rejects %s without logging credentials\n' "$release" "$MODE"
  done
  MODE=ready
  verify_required_secrets "$DESC"
  printf 'PASS %s accepts complete configuration\n' "$release"
done
bash -n deployment/preflight.sh
printf '%s\n' 'PASS ordinary settings are not external Secret prerequisites'
