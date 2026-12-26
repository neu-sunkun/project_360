#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
# Fail when a forbidden pattern appears in preflight output.
absent() {
  if grep -q "$@"; then
    echo 'Unexpected match in preflight output' >&2
    return 1
  fi
}
source ../shared_services/deployment/preflight.sh
die() { echo "error: $*" >&2; exit 1; }
NAMESPACE=dev
release=mastersearch-service
kubectl=(fixture_kubectl)
fixture_kubectl() {
  case "$3" in
    mastersearch-service-feature-signing)
      [[ ${MODE:-ready} != absent ]] || return 1
      if [[ ${MODE:-ready} == missing-channel ]]; then echo '{"data":{}}'
      else echo '{"data":{"signing.jwk":"Zml4dHVyZQ=="}}'; fi ;;
    *) return 1 ;;
  esac
}
for MODE in absent missing-channel; do
  if (verify_required_secrets deployment/dev-deploy.json) >"$scratch/out" 2>&1; then
    echo "FAIL accepted $MODE" >&2; exit 1
  fi
  absent 'Zml4dHVyZQ==' "$scratch/out"
  printf 'PASS rejects %s without logging credentials\n' "$MODE"
done
MODE=ready
verify_required_secrets deployment/dev-deploy.json
bash -n ../shared_services/deployment/preflight.sh
printf '%s\n' 'PASS valid configuration accepted; Bash syntax valid'
