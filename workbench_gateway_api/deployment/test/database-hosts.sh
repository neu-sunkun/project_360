#!/usr/bin/env bash
# The gateway's one database is entra_access, as workbench_rbac_manager (the RDS accounts table); it has no gold
# login. database.host is that database's RDS endpoint: dev's shared instance, or the Shared Entra instance in UAT
# and production.
set -euo pipefail
cd "$(dirname "$0")/../.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
fixed=(--set registry=example.invalid --set api.image.tag=fixture)
tls='sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem'

for env in dev uat prod; do
  helm template workbench-api deployment/chart -n "$env" -f "deployment/$env.yaml" "${fixed[@]}" \
    --set database.host=entra.example.invalid >"$scratch/$env"
  grep -qF "postgresql://${env}_entra_access_role@entra.example.invalid:5432/entra_access?$tls" "$scratch/$env"
  if [[ $env == uat ]]; then # EKS Pod Identity: the platform owns the account.
    if grep -qE 'role-arn|^kind: ServiceAccount' "$scratch/$env"; then exit 1; fi
    [[ $(grep -cE '^      serviceAccountName: "?uobkh-sg-uat-360portal-entra-access-app"?$' "$scratch/$env") == 2 ]]
  else
    grep -q 'eks.amazonaws.com/role-arn:' "$scratch/$env"
  fi
  if grep -q RBAC_MANAGER_PASSWORD "$scratch/$env"; then exit 1; fi
  if grep -qE '/gold[?]|GOLD_' "$scratch/$env"; then echo "FAIL: $env renders a gold connection" >&2; exit 1; fi
done
printf '%s\n' 'PASS dev, uat and prod: entra_access only, and no gold connection'

for bad in user:fixture_sensitive@entra.example.invalid entra.example.invalid/entra_access postgresql://entra.example.invalid; do
  if helm template workbench-api deployment/chart -n dev -f deployment/dev.yaml "${fixed[@]}" \
    --set-string database.host="$bad" >/dev/null 2>"$scratch/error"; then exit 1; fi
  if grep -q fixture_sensitive "$scratch/error"; then exit 1; fi
done
printf '%s\n' 'PASS malformed hosts are refused without echoing them'
