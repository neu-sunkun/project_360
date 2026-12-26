#!/usr/bin/env bash
# Source from the gateway deploy step. The caller defines die, NAMESPACE, the namespace-scoped
# kubectl command array and set_args. The Entra check also uses release, chart and values.

configure_shared_inbox() {
  local url=${SHARED_INBOX_URL:-} name=${SHARED_INBOX_SECRET_NAME:-}
  local key=${SHARED_INBOX_SECRET_KEY:-gateway.key} secret
  if [[ -n $url ]]; then
    [[ $url =~ ^https?://[^[:space:]@?#]+$ && $url != *,* && $url != *\\* ]] ||
      die "SHARED_INBOX_URL must be the private HTTP(S) inbox base URL, without credentials/query/fragment"
    set_args+=(--set-string "sharedInbox.url=$url")
  fi
  if [[ -n $name ]]; then
    [[ ${#name} -le 253 && $name =~ ^[a-z0-9]([-a-z0-9.]*[a-z0-9])?$ ]] ||
      die "SHARED_INBOX_SECRET_NAME must be an existing Kubernetes Secret name"
    [[ $key =~ ^[A-Za-z0-9._-]+$ ]] || die "SHARED_INBOX_SECRET_KEY is invalid"
    secret="$("${kubectl[@]}" get secret "$name" -o json --request-timeout=10s 2>/dev/null)" ||
      die "Cannot read shared inbox Secret $name in $NAMESPACE; provision the existing inbox key first"
    jq -e --arg key "$key" '(.data[$key] // "") | type == "string" and length > 0' <<<"$secret" >/dev/null ||
      die "Shared inbox Secret $name has no nonempty $key key; do not generate a different gateway key"
    set_args+=(--set-string "sharedInbox.secretName=$name" --set-string "sharedInbox.secretKey=$key")
  elif [[ -n ${SHARED_INBOX_SECRET_KEY:-} ]]; then
    set_args+=(--set-string "sharedInbox.secretKey=$key")
  fi
}

verify_shared_entra() (
  set +x
  set -euo pipefail
  umask 077
  local rendered scratch payload url stamp status published now age entry
  rendered=$(helm template "$release" "$chart" --namespace "$NAMESPACE" --values "$values" "${set_args[@]}") || die 'Cannot render gateway Entra preflight'
  grep -Fq 'name: ENTRA_AUTH_MODE, value: service' <<<"$rendered" || exit 0
  scratch=$(mktemp -d);trap "$(printf 'rm -rf -- %q' "$scratch")" EXIT
  payload=$("${kubectl[@]}" get secret shared-entra-credentials -o json --request-timeout=10s 2>/dev/null) || die 'Deploy services/entra_service first; its matching private key is missing'
  jq -er '.data["workbench-gateway.key"]' <<<"$payload" | base64 -d >"$scratch/key"
  [[ $(cat "$scratch/key") =~ ^[a-f0-9]{64}$ ]] || die 'Invalid shared Entra private key; existing credentials were preserved'
  printf 'header = "X-Entra-Service-Key: %s"\n' "$(cat "$scratch/key")" >"$scratch/curl"
  url=$(sed -n 's/.*name: ENTRA_SERVICE_URL, value: "\([^"]*\)" }.*/\1/p' <<<"$rendered")
  [[ $url =~ ^https?://[a-zA-Z0-9.:-]+$ ]] || die 'Invalid rendered Entra service URL'
  curl -fsS --max-time 15 -o /dev/null "$url/ready" || die 'Shared Entra storage/schema is not ready; gateway was not replaced'
  curl -fsS --max-time 15 --config "$scratch/curl" -o "$scratch/status" "$url/internal/sync-status/workbench" || die 'Shared Entra private channel failed; gateway was not replaced'
  stamp=$(jq -r '.last_successful_sync_at // empty' "$scratch/status")
  status=$(jq -r '.last_run_status' "$scratch/status")
  # A routine delta poll may be running while the last committed publication is still current.
  [[ ( $status == SUCCEEDED || $status == RUNNING ) && -n $stamp ]] || die 'Shared Entra has not synchronized successfully; deploy/verify sharedservices first'
  published=$(date -d "$stamp" +%s 2>/dev/null) || die 'Shared Entra publication timestamp is invalid; gateway was not replaced'
  now=$(date -u +%s);age=$((now-published))
  [[ $age -ge -60 && $age -le 600 ]] || die 'Shared Entra publication is stale or in the future; gateway was not replaced'
  curl -fsS --max-time 15 -o "$scratch/index" http://workbench-frontend:8080/ || die 'Existing Workbench frontend is unavailable'
  entry=$(sed -n 's|.*src="\(/assets/index-[^"]*\.js\)".*|\1|p' "$scratch/index")
  [[ $entry =~ ^/assets/[a-zA-Z0-9_-]+\.js$ ]] || die 'Cannot identify frontend authentication bundle'
  curl -fsS --max-time 15 -o "$scratch/bundle" "http://workbench-frontend:8080$entry" || die 'Cannot read existing frontend authentication bundle'
  grep -Fq '/api/auth/config' "$scratch/bundle" || die 'Deploy the updated appshell before gateway backend-login activation'
  echo 'Shared Entra publication/private channel and backend-capable frontend verified'
)
