#!/usr/bin/env bash
# Renders every chart that logs in to a database, in dev, uat and prod, and checks that each database username
# carries that environment's prefix (dev_, uat_, prod_) and is canonical once the prefix is removed. Needs helm, node.
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }

charts=(services/workflow_service services/case_api_service services/pif_service
  services/notification_email_service services/notification_inbox_service services/export_service
  services/entra_service services/client360_service services/mastersearch_service services/inhousesystems_service
  services/cdb_service workbench_gateway_api)
fixtures=(--set registry=123456789012.dkr.ecr.ap-southeast-1.amazonaws.com --set database.host=db.example.invalid
  --set database.hosts.gold=gold.example.invalid --set database.hosts.centralised_address=ca.example.invalid
  --set application.publicBaseUrl=https://workbench.example.invalid
  --set application.tenantId=00000000-0000-4000-8000-000000000001 --set application.clientId=00000000-0000-4000-8000-000000000002 --set application.scope=api://fixture/.default)
arn=arn:aws:iam::123456789012:role
fixtures+=(--set serviceAccount.roleArn=$arn/app --set cdb.outbound.bucket=cdb-fixture)
canonical=$(grep -vE '^\s*(#|$)' database/roles.txt | tr -d '\r'; printf '%s\n' notification)

# usernames <rendered.yaml>: every database login a manifest names: URL users, DB usernames and runtime role settings.
usernames() {
  node - "$1" <<'EOF'
const text = require('fs').readFileSync(process.argv[2], 'utf8');
const names = new Set();
for (const m of text.matchAll(/postgres(?:ql)?:\/\/([A-Za-z0-9_]+)[:@]/g)) names.add(m[1]);
for (const m of text.matchAll(/name: "?([A-Z_]*(?:DB_USERNAME|DATABASE_SESSION_ROLE|DATABASE_ROLE|_ROLE_NAME|SYNC_DB_USERNAME|RUNTIME_ROLE))"?\s*\n\s*value: "?([A-Za-z0-9_]+)"?/g)) names.add(m[2]);
for (const m of text.matchAll(/^\s+([A-Z_]*DB_USERNAME): "?([A-Za-z0-9_]+)"?\s*$/gm)) names.add(m[2]);
for (const m of text.matchAll(/\{\s*name: ([A-Z_]*(?:DB_USERNAME|DATABASE_SESSION_ROLE|RUNTIME_ROLE)), value: "?([A-Za-z0-9_]+)"?\s*\}/g)) names.add(m[2]);
console.log([...names].join('\n'));
EOF
}

checked=0
for chart in "${charts[@]}"; do
  worker=()
  case "$chart" in
    services/client360_service|services/inhousesystems_service|services/cdb_service|services/mastersearch_service)
      worker=(--set processing.enabled=true --set processing.image=registry.example.invalid/processing:fixture
        --set processing.goldHost=gold.example.invalid --set processing.cdbReferenceHost=cdb.example.invalid
        --set processing.rws.bucket=rws-fixture) ;;
  esac
  tags=$(node -e 'const d=require(process.argv[1]);console.log((d.images||[]).map(i=>"--set "+i.tagValue+"=fixture").join(" "))' "$PWD/$chart/deployment/dev-deploy.json")
  for pair in dev:dev_ uat:uat_ prod:prod_; do
    env=${pair%%:*} prefix=${pair#*:}
    # shellcheck disable=SC2086
    helm template x "$chart/deployment/chart" -n "$env" -f "$chart/deployment/$env.yaml" "${fixtures[@]}" "${worker[@]}" $tags \
      >"$scratch/out.yaml" 2>"$scratch/err" || fail "$chart [$env] does not render: $(head -1 "$scratch/err")"
    mapfile -t names < <(usernames "$scratch/out.yaml" | grep -v '^$' || true)
    [[ ${#names[@]} -gt 0 ]] || fail "$chart [$env]: no database usernames found"
    if grep -Eq 'DB_PASSWORD|READER_PASSWORD|WRITER_PASSWORD|RBAC_MANAGER_PASSWORD|db\.password|rds-admin|db-credentials' "$scratch/out.yaml"; then
      fail "$chart [$env]: database credentials remain"
    fi
    # UAT uses EKS Pod Identity, whose accounts the platform owns; dev and prod use IRSA.
    if [[ $env == uat ]]; then
      if grep -Eq 'eks.amazonaws.com/role-arn:|^kind: ServiceAccount$' "$scratch/out.yaml"; then fail "$chart [uat]: renders its own IAM account"; fi
    else
      grep -q 'eks.amazonaws.com/role-arn:' "$scratch/out.yaml" || fail "$chart [$env]: no IAM account"
    fi
    node - "$scratch/out.yaml" "$prefix" "$chart" <<'EOF'
const fs = require("fs");
const docs = fs.readFileSync(process.argv[2], "utf8").split(/^---/m);
const prefix = process.argv[3], chart = process.argv[4];
const database = ({workbench_gateway_api:"entra_access", entra:"entra_access", export:"exports",client360:"centralised_address"})[chart.replace(/^services\//,"").replace(/_service$/,"")] || chart.replace(/^services\//,"").replace(/_service$/,"");
// UAT: the platform-owned account associated with this database's role (EKS Pod Identity).
const iam = prefix === "uat_" ? ["uobkh-sg-uat-360portal-" + database.replaceAll("_", "-") + "-app"] : docs.filter(d => /kind: ServiceAccount\b/.test(d) && /eks.amazonaws.com\/role-arn:/.test(d))
  .map(d => d.match(/^  name: "?([^"\s]+)/m)[1]);
for (const d of docs.filter(d => /kind: (Deployment|Job)\b/.test(d) && !/name: (notification-rabbitmq|notification-mailpit|workbench-redis)\b/.test(d.split("spec:")[0]))) {
  const account = d.match(/serviceAccountName: "?([^"\s]+)/)?.[1];
  if (!iam.includes(account) || !d.includes('DATABASE_AUTH, value: "iam"')) throw Error(chart + ": missing pod IAM config " + account);
  if (!/^      automountServiceAccountToken: true\s*$/m.test(d)) throw Error(chart + ": the platform needs automountServiceAccountToken true");
  if (d.includes("kind: Job") && d.includes("DATABASE_SESSION_ROLE")) throw Error("Migration must run as owner");
}
if (!docs.join("").includes(prefix + database + "_role")) throw Error("Wrong login for " + chart);
EOF
    for name in "${names[@]}"; do
      [[ $name == "$prefix"* ]] || fail "$chart [$env]: $name lacks the $prefix prefix"
      grep -qx "${name#"$prefix"}" <<<"$canonical" || fail "$chart [$env]: ${name#"$prefix"} is not a canonical role"
      checked=$((checked + 1))
    done
    # Every DATABASE_ROLE_PREFIX setting, in any form (flow env, block env, ConfigMap or embedded JSON), is this prefix.
    wrong=$(node -e '
      const t = require("fs").readFileSync(process.argv[1], "utf8").replace(/\\"/g, "\"");
      const values = [...t.matchAll(/DATABASE_ROLE_PREFIX"?(?:,\s*"?value"?|\s*\n\s*value)?\s*:\s*"([^"]*)"/g)].map(m => m[1]);
      console.log(values.filter(v => v !== process.argv[2]).join(" "));' "$scratch/out.yaml" "$prefix")
    [[ -z $wrong ]] || fail "$chart [$env]: DATABASE_ROLE_PREFIX values '$wrong' are not $prefix"
  done
  if helm template x "$chart/deployment/chart" -n uat -f "$chart/deployment/uat.yaml" "${fixtures[@]}" $tags \
    --set rolePrefix=staging_ >/dev/null 2>"$scratch/err"; then fail "$chart accepts rolePrefix staging_"; fi
done
printf '%s\n' "PASS ${#charts[@]} charts: all $checked database logins carry their environment's prefix and are canonical"

# Service JWTs identify a caller by the service account its pod runs as, so each registry must name the account that
# caller's own chart deploys.
ns=uobkh-sg-uat-360portal
uat() { # uat <chart>: rendered as in UAT
  local tags; tags=$(node -e 'const d=require(process.argv[1]);console.log((d.images||[]).map(i=>"--set "+i.tagValue+"=fixture").join(" "))' "$PWD/$1/deployment/dev-deploy.json")
  # shellcheck disable=SC2086
  helm template x "$1/deployment/chart" -n $ns -f "$1/deployment/uat.yaml" "${fixtures[@]}" $tags
}
account() { uat "$1" | sed -nE 's/^      serviceAccountName: "?([^" ]+)"?$/\1/p' | sort -u; }
uat workbench_gateway_api >"$scratch/gateway.yaml"
for service in workflow case_api pif; do
  grep -qF "system:serviceaccount:$ns:$(account services/${service}_service)\\\"" "$scratch/gateway.yaml" ||
    fail "the UAT gateway does not know the account $service runs as"
done
pif="system:serviceaccount:$ns:$(account services/pif_service)"
for service in entra mastersearch; do
  uat "services/${service}_service" | grep -F CALLER_WORKLOAD | grep -qF "\"$pif\"" || fail "UAT $service does not know the account PIF runs as"
done
printf '%s\n' 'PASS UAT service JWT registries name the accounts Workflow, Case API and PIF run as'
