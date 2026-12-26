#!/usr/bin/env bash
# Source from the Entra deploy step. Configure Entra before rendering Helm values and verify sync after readiness.
# The caller defines die, NAMESPACE, the namespace-scoped kubectl command array and set_args.
ensure_entra_runtime_secret() (
  set +x
  set -euo pipefail
  umask 077
  local scratch name=shared-entra-credentials
  scratch=$(mktemp -d); trap 'rm -rf -- "$scratch"' EXIT
  "${kubectl[@]}" get secret "$name" --ignore-not-found -o json >"$scratch/existing.json" || die 'Cannot read Entra runtime Secret'
  if [[ ! -s $scratch/existing.json ]]; then
    od -An -N32 -tx1 /dev/urandom | tr -d ' \n' >"$scratch/gateway"
    od -An -N32 -tx1 /dev/urandom | tr -d ' \n' >"$scratch/webhook"
    head -c 32 /dev/urandom | base64 | tr -d '\n' >"$scratch/encryption"
    jq -n --arg ns "$NAMESPACE" --arg name "$name" --rawfile gateway "$scratch/gateway" --rawfile webhook "$scratch/webhook" --rawfile encryption "$scratch/encryption" \
      '{apiVersion:"v1",kind:"Secret",type:"Opaque",metadata:{name:$name,namespace:$ns},data:{"workbench-gateway.key":($gateway|@base64),"webhook-client-state.key":($webhook|@base64),"token-encryption.key":($encryption|@base64)}}' >"$scratch/candidate.json"
    # Creation races preserve the winner. Never replace or rotate an existing Secret.
    "${kubectl[@]}" create -f "$scratch/candidate.json" >"$scratch/create.out" 2>"$scratch/create.err" || true
    "${kubectl[@]}" get secret "$name" -o json >"$scratch/existing.json" || die 'Cannot create/read Entra runtime Secret'
  fi
  jq -e '.type=="Opaque"' "$scratch/existing.json" >/dev/null || die 'Retained Entra Secret must be Opaque'
  for key in workbench-gateway.key webhook-client-state.key; do
    jq -er --arg key "$key" '.data[$key]' "$scratch/existing.json" | base64 -d >"$scratch/value" || die 'Invalid retained Entra credential'
    [[ $(cat "$scratch/value") =~ ^[a-f0-9]{64}$ ]] || die 'Invalid retained Entra credential; it was not changed'
  done
  jq -er '.data["token-encryption.key"]' "$scratch/existing.json" | base64 -d | base64 -d >"$scratch/value" || die 'Invalid retained encryption key'
  [[ $(wc -c <"$scratch/value") -eq 32 ]] || die 'Retained encryption key must be 256 bits; it was not changed'
  echo 'Entra runtime keys ready (existing keys preserved)'
)

# Return a Secret reference only, never the credential. Prefer existing workload references;
# the local seed is a fallback for installations that previously had SPA-only login.
resolve_entra_oauth() (
  set +x
  set -euo pipefail
  local gateway=$1 tenant=$2 client=$3 candidates candidate name key payload ids
  ids=$(jq -c '[.spec.template.spec.containers[].env[]? | select(.name=="ENTRA_GRAPH_CLIENT_ID") | .value // empty]' <<<"$gateway")
  candidates=$(jq -c '
    .spec.template.spec as $pod |
    [($pod.containers[] | .env[]? |
      select(.name=="ENTRA_CLIENT_SECRET" or .name=="ENTRA_GRAPH_CLIENT_SECRET") |
      select(.valueFrom.secretKeyRef) | . as $env | .valueFrom.secretKeyRef | {name,key,graph:($env.name=="ENTRA_GRAPH_CLIENT_SECRET")}),
     ($pod.containers[] as $container | $container.env[]? |
      select(.name=="ENTRA_CLIENT_SECRET_FILE" or .name=="ENTRA_GRAPH_CLIENT_SECRET_FILE") | . as $env | .value as $file |
      $container.volumeMounts[]? as $mount |
      select($file != null and (($file|startswith($mount.mountPath+"/")) or ($file==$mount.mountPath and $mount.subPath!=null))) |
      $pod.volumes[] | select(.name==$mount.name and .secret) | .secret as $secret |
      (if $file==$mount.mountPath then $mount.subPath else ($file|ltrimstr($mount.mountPath+"/")) end) as $relative |
      if $secret.items then $secret.items[] | select(.path==$relative) | {name:$secret.secretName,key:.key,graph:($env.name=="ENTRA_GRAPH_CLIENT_SECRET_FILE")}
      else {name:$secret.secretName,key:$relative,graph:($env.name=="ENTRA_GRAPH_CLIENT_SECRET_FILE")} end),
     ($pod.containers[].envFrom[]? | select(.secretRef) | .secretRef.name as $name |
      ["ENTRA_CLIENT_SECRET","ENTRA_GRAPH_CLIENT_SECRET"][] as $key | {name:$name,key:$key,graph:($key=="ENTRA_GRAPH_CLIENT_SECRET")})] |
    unique_by([.name,.key]) | .[]' <<<"$gateway")
  if [[ -n ${ENTRA_OAUTH_SECRET_NAME:-} ]]; then
    [[ -n ${ENTRA_OAUTH_SECRET_KEY:-} ]] || die 'ENTRA_OAUTH_SECRET_KEY is needed with an explicit existing Secret name'
    candidates="$(jq -cn --arg name "$ENTRA_OAUTH_SECRET_NAME" --arg key "$ENTRA_OAUTH_SECRET_KEY" '{name:$name,key:$key}')"$'\n'"$candidates"
  fi
  # Backward-compatible optional seed. Existing deployments need not create this Secret.
  candidates+=$'\n''{"name":"shared-entra-oauth","key":"client.secret"}'
  while IFS= read -r candidate; do
    [[ -n $candidate ]] || continue
    name=$(jq -er .name <<<"$candidate");key=$(jq -er .key <<<"$candidate")
    [[ $name =~ ^[a-z0-9]([-a-z0-9.]*[a-z0-9])?$ && $key =~ ^[A-Za-z0-9._-]+$ ]] || die 'Invalid existing Entra Secret reference'
    payload=$("${kubectl[@]}" get secret "$name" --ignore-not-found -o json --request-timeout=10s 2>/dev/null) || die "Cannot read existing Entra Secret $name; check runner Secret access"
    [[ -n $payload ]] || continue
    # Reject known mismatched registration metadata instead of sharing another app's secret.
    if jq -e --arg key "$key" --arg tenant "$tenant" --arg client "$client" --argjson graph "$(jq -r '.graph // false' <<<"$candidate")" '
      ((.data[$key] // "" | @base64d)|length)>=16 and
      ([.data["client-id"],(if $graph then .data.ENTRA_GRAPH_CLIENT_ID else .data.ENTRA_CLIENT_ID end)] | map(select(.!=null)|@base64d) | all(.==$client)) and
      ([.data["tenant-id"],(if $graph then .data.ENTRA_GRAPH_TENANT_ID else .data.ENTRA_TENANT_ID end)] | map(select(.!=null)|@base64d) | all(.==$tenant))' <<<"$payload" >/dev/null; then
      # Graph-specific workload credentials also need to belong to the login registration.
      if [[ $(jq -r '.graph // false' <<<"$candidate") == true ]] && ! jq -e --arg client "$client" 'all(.==$client)' <<<"$ids" >/dev/null; then continue; fi
      jq -cn --arg name "$name" --arg key "$key" --arg revision "$(jq -r '.metadata.resourceVersion' <<<"$payload")" '{name:$name,key:$key,revision:$revision}'
      exit 0
    fi
  done <<<"$candidates"
  die 'No reusable server-side Entra client secret found in the gateway references. Point ENTRA_OAUTH_SECRET_NAME/KEY at its existing Secret, or use prepare-eks-secrets.ps1 only if the private credential is absent from EKS'
)

configure_entra() {
  set +x
  local gateway oauth runtime tenant client scope origin idle absolute key
  gateway="$("${kubectl[@]}" get deployment workbench-api -o json --request-timeout=10s)" || die 'Deploy the existing Workbench gateway before shared-entra'
  tenant=$(jq -er '[.spec.template.spec.containers[].env[]? | select(.name=="ENTRA_TENANT_ID") | .value][0]' <<<"$gateway")
  client=$(jq -er '[.spec.template.spec.containers[].env[]? | select(.name=="ENTRA_CLIENT_ID") | .value][0]' <<<"$gateway")
  scope=$(jq -er '[.spec.template.spec.containers[].env[]? | select(.name=="ENTRA_API_SCOPE") | .value][0]' <<<"$gateway")
  origin=$(jq -er '[.spec.template.spec.containers[].env[]? | select(.name=="CORS_ORIGIN") | .value][0]' <<<"$gateway")
  [[ $tenant =~ ^[a-fA-F0-9-]{36}$ && $client =~ ^[a-fA-F0-9-]{36}$ && $scope =~ ^api://[^[:space:],]+/[^/[:space:],]+$ ]] || die 'Existing gateway Entra settings are invalid'
  [[ $origin =~ ^https://[a-zA-Z0-9.-]+(:[0-9]+)?$ ]] || die 'Existing CORS_ORIGIN must identify one HTTPS Workbench origin'
  idle=$(jq -r '[.spec.template.spec.containers[].env[]? | select(.name=="SESSION_IDLE_TIMEOUT_MIN") | .value][0] // "30"' <<<"$gateway")
  absolute=$(jq -r '[.spec.template.spec.containers[].env[]? | select(.name=="SESSION_ABSOLUTE_TIMEOUT_HOURS") | .value][0] // "10"' <<<"$gateway")
  [[ $idle =~ ^[0-9]+$ && $absolute =~ ^[0-9]+$ ]] || die 'Invalid existing session limits'
  oauth=$(resolve_entra_oauth "$gateway" "$tenant" "$client") || die 'Existing Entra credential could not be resolved; no credential was copied or replaced'
  ensure_entra_runtime_secret
  runtime="$("${kubectl[@]}" get secret shared-entra-credentials -o json)"
  set_args+=(--set-string "application.tenantId=$tenant" --set-string "application.clientId=$client" --set-string "application.scope=$scope" --set-string "application.publicBaseUrl=$origin" --set "application.idleMinutes=$idle" --set "application.absoluteHours=$absolute")
  set_args+=(--set-string "oauthSecret=$(jq -r .name <<<"$oauth")" --set-string "oauthSecretKey=$(jq -r .key <<<"$oauth")")
  set_args+=(--set-string "credentialRevision=$(jq -r .revision <<<"$oauth")-$(jq -r '.metadata.resourceVersion' <<<"$runtime")")
}

verify_entra_sync() (
  set +x
  set -euo pipefail
  umask 077
  local scratch started stamp attempt
  scratch=$(mktemp -d); trap 'rm -rf -- "$scratch"' EXIT
  "${kubectl[@]}" get secret shared-entra-credentials -o json | jq -er '.data["workbench-gateway.key"]' | base64 -d >"$scratch/key"
  printf 'header = "X-Entra-Service-Key: %s"\n' "$(cat "$scratch/key")" >"$scratch/curl"
  started=$(date -u +%s)
  curl -fsS --max-time 15 --config "$scratch/curl" --request POST --data '' -o /dev/null http://shared-entra:8095/internal/sync-request/workbench || die 'Cannot queue Entra deployment verification'
  for attempt in $(seq 1 48); do
    if curl -fsS --max-time 15 --config "$scratch/curl" -o "$scratch/status" http://shared-entra:8095/internal/sync-status/workbench; then
      stamp=$(jq -r '.last_successful_sync_at // empty' "$scratch/status")
      if [[ $(jq -r '.last_run_status' "$scratch/status") == SUCCEEDED && -n $stamp ]] && [[ $(date -d "$stamp" +%s) -ge $started ]]; then
        echo 'Entra Graph-to-Postgres publication verified'; exit 0
      fi
    fi
    sleep 15
  done
  die 'Entra has not completed the queued publication; do not activate gateway backend login'
)
