#!/usr/bin/env bash
# Source before provisioning the legacy shared channel Secret. It is external to every Helm release:
# create once, never apply/replace/rotate it while its consumers are running.
ensure_feature_channel_secret() (
  set +x
  set -euo pipefail
  local namespace=$1 name=$2 key=$3 scratch encoded value
  umask 077
  scratch=$(mktemp -d)
  trap 'rm -rf -- "$scratch"' EXIT

  if ! kubectl --namespace "$namespace" get secret "$name" --ignore-not-found -o json >"$scratch/existing.json"; then
    echo "error: cannot read private channel Secret $name in $namespace; check runner get permission and cluster connectivity" >&2
    return 1
  fi
  if [[ ! -s $scratch/existing.json ]]; then
    # 256 random bits, encoded as 64 URL/header-safe characters accepted by ServiceChannel.
    od -An -N32 -tx1 /dev/urandom | tr -d ' \n' >"$scratch/channel"
    jq -n --arg name "$name" --arg namespace "$namespace" --arg key "$key" \
      --rawfile value "$scratch/channel" \
      '{apiVersion:"v1",kind:"Secret",type:"Opaque",
        metadata:{name:$name,namespace:$namespace,
          labels:{"app.kubernetes.io/part-of":"workbench"}},
        data:{($key):($value|@base64)}}' >"$scratch/candidate.json"
    # A concurrent deploy can win the create. Read and validate its key below;
    # never overwrite it with our candidate. Never put key material in CLI arguments/logs.
    if kubectl create -f "$scratch/candidate.json" >"$scratch/create.out" 2>"$scratch/create.err"; then
      echo "Created shared private channel Secret $name in $namespace"
    fi
    if ! kubectl --namespace "$namespace" get secret "$name" --ignore-not-found -o json >"$scratch/existing.json" ||
        [[ ! -s $scratch/existing.json ]]; then
      echo "error: cannot create/read shared Secret $name in $namespace; the deploy runner needs get/create permission for Secrets" >&2
      return 1
    fi
  fi
  if ! encoded=$(jq -er --arg key "$key" 'select(.type == "Opaque") | .data[$key] // empty' "$scratch/existing.json") ||
      ! value=$(printf '%s' "$encoded" | base64 -d 2>/dev/null) ||
      [[ ! $value =~ ^[A-Za-z0-9_-]{43,200}$ ]]; then
    echo "error: existing Secret $name in $namespace has no valid $key; it was left unchanged. Restore the key shared by the gateway and feature services" >&2
    return 1
  fi
  echo "Validated shared private channel Secret $name in $namespace (key preserved)"
)
