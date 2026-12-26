#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
scratch=$(mktemp -d);trap 'rm -rf -- "$scratch"' EXIT
fixtureRoot=$scratch
args=(workbench-api deployment/chart -n dev -f deployment/dev.yaml --set registry=fixture.invalid --set api.image.tag=fixture --set database.host=fixture.invalid)
helm lint deployment/chart -n dev -f deployment/dev.yaml --set registry=fixture.invalid --set api.image.tag=fixture --set database.host=fixture.invalid >/dev/null
helm template "${args[@]}" >"$scratch/rendered"
grep -Fq 'name: ENTRA_AUTH_MODE, value: service' "$scratch/rendered"
grep -Fq 'secretName: "shared-entra-credentials"' "$scratch/rendered"
if helm template "${args[@]}" --set entraService.allowPrivateHttp=false >"$scratch/out" 2>"$scratch/error";then echo 'Accepted implicit plaintext activation' >&2;exit 1;fi
if helm template "${args[@]}" -n production --set serviceAuth.enabled=false --set serviceAuth.transport=tls >"$scratch/out" 2>"$scratch/error";then echo 'Accepted Entra HTTP exception outside dev' >&2;exit 1;fi
helm template "${args[@]}" -n production --set serviceAuth.enabled=false --set serviceAuth.transport=tls --set entraService.allowPrivateHttp=false --set entraService.url=https://identity.example.invalid >"$scratch/tls"
helm template "${args[@]}" --set entraService.enabled=false >"$scratch/rollback"
uat=(workbench-api deployment/chart -n uobkh-sg-uat-360portal -f deployment/uat.yaml --set registry=fixture.invalid --set api.image.tag=fixture --set database.host=fixture.invalid)
helm template "${uat[@]}" >"$scratch/mesh"
grep -Fq 'name: ENTRA_SERVICE_URL, value: "http://shared-entra:8095"' "$scratch/mesh"
grep -Fq 'name: ENTRA_SERVICE_ALLOW_HTTP, value: "true"' "$scratch/mesh"
grep -Fq 'name: ENTRA_SERVICE_ALLOW_HTTP, value: "false"' "$scratch/tls"
if helm template "${uat[@]}" --set serviceAuth.enabled=false >"$scratch/out" 2>"$scratch/error";then echo 'Accepted Entra HTTP without the mesh' >&2;exit 1;fi
grep -Fq 'entraService requires HTTPS' "$scratch/error"
if helm template "${uat[@]}" --set serviceAuth.transport=tls --set api.env.MS_WORKFLOW_PLATFORM_BASE_URL=https://a.invalid --set api.env.MS_WORKFLOW_PLATFORM_CASES_BASE_URL=https://b.invalid --set api.env.MS_WORKFLOW_PLATFORM_NOTIFICATIONS_BASE_URL=https://c.invalid >"$scratch/out" 2>"$scratch/error";then echo 'Accepted Entra HTTP with TLS transport' >&2;exit 1;fi
grep -Fq 'entraService requires HTTPS' "$scratch/error"
source deployment/preflight.sh
die(){ echo "error: $*" >&2;exit 1; }
release=workbench-api chart=deployment/chart values=deployment/dev.yaml NAMESPACE=dev
set_args=();kubectl=(fixture_kubectl)
key=$(printf 'a%.0s' {1..64})
fixture_kubectl(){ [[ ${FAKE_MODE:-ready} != missing-key ]] || return 1;jq -n --arg key "$key" '{data:{"workbench-gateway.key":($key|@base64)}}'; }
helm(){ cat "$fixtureRoot/${RENDER_MODE:-rendered}"; }
curl(){
  local out='' item url='';while (($#));do item=$1;shift;case "$item" in -o)out=$1;shift;;http*)url=$item;;esac;done
  [[ $out == /dev/null ]] && return 0
  case "$url" in
    */internal/sync-status/workbench) jq -n --arg state "${FAKE_STATUS:-SUCCEEDED}" --arg stamp "${FAKE_STAMP-$(date -u +%Y-%m-%dT%H:%M:%SZ)}" '{last_run_status:$state,last_successful_sync_at:$stamp}' >"$out";;
    http://workbench-frontend:8080/) echo '<script type="module" src="/assets/index-fixture.js"></script>' >"$out";;
    */assets/index-fixture.js) echo "${FAKE_BUNDLE:-/api/auth/config}" >"$out";;
    *)return 1;;
  esac
}
verify_shared_entra
for FAKE_MODE in missing-key ready;do
  if [[ $FAKE_MODE == ready ]];then FAKE_STATUS=FAILED;else FAKE_STATUS=SUCCEEDED;fi
  if (verify_shared_entra) >"$scratch/out" 2>&1;then echo 'Accepted failed shared Entra dependency' >&2;exit 1;fi
  ! grep -q "$key" "$scratch/out"
done
FAKE_MODE=ready FAKE_STATUS=SUCCEEDED
for FAKE_STAMP in '' not-a-timestamp "$(date -u -d '20 minutes ago' +%Y-%m-%dT%H:%M:%SZ)" "$(date -u -d '1 hour' +%Y-%m-%dT%H:%M:%SZ)";do
  if (verify_shared_entra) >"$scratch/out" 2>&1;then echo 'Accepted missing/invalid/stale/future publication timestamp' >&2;exit 1;fi
  ! grep -q "$key" "$scratch/out"
done
unset FAKE_STAMP
FAKE_STATUS=RUNNING verify_shared_entra # A routine new poll does not invalidate the last recent publication.
FAKE_MODE=ready FAKE_STATUS=SUCCEEDED FAKE_BUNDLE=old-msal-only
if (verify_shared_entra) >"$scratch/out" 2>&1;then echo 'Accepted incompatible frontend' >&2;exit 1;fi
RENDER_MODE=rollback FAKE_MODE=missing-key verify_shared_entra
echo 'PASS gateway backend login: TLS/namespace guards, recent publication during polling, invalid timestamps, keys/frontend rejection and explicit rollback'
