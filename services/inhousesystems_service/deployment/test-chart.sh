#!/usr/bin/env bash
# Verify that each IAM pool uses its own session role and the database login.
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
# absent <grep args>: fails the test when the pattern matches (a bare `! grep` never trips set -e).
absent() {
  if grep -q "$@"; then
    echo 'Unexpected match in chart output' >&2
    return 1
  fi
}
release=inhousesystems-service secret=inhousesystems-service-db-credentials host=db.example.invalid
fixed=(--set registry=example.invalid --set image.tag=fixture)
tls='sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem'

for env in dev uat prod; do
  helm lint deployment/chart -f "deployment/$env.yaml" "${fixed[@]}" --set database.host=$host >/dev/null
  helm template $release deployment/chart -f "deployment/$env.yaml" "${fixed[@]}" --set database.host=$host >"$scratch/$env.yaml"
  if grep -Eq 'DB_PASSWORD|WRITER_PASSWORD|READER_PASSWORD|db\.password|EXPORT_SERVICE_PASSWORD|db-credentials' "$scratch/$env.yaml"; then exit 1; fi
  [[ $(grep -c '^kind: Deployment$' "$scratch/$env.yaml") == 1 ]]
  [[ $(grep -c '^kind: Service$' "$scratch/$env.yaml") == 1 ]]
  absent 'secretRef:' "$scratch/$env.yaml"
  absent '^kind: Secret' "$scratch/$env.yaml"
done
grep -q 'SERVICE_DATABASES, value: "pdpa,rws"' "$scratch/dev.yaml"
grep -q 'secretName: inhousesystems-service-feature-signing' "$scratch/dev.yaml"
grep -q 'configMapRef: {name: inhousesystems-service-config}' "$scratch/dev.yaml"
grep -qF 'WORKBENCH_GATEWAY_URL: "http://workbench-api:4000"' "$scratch/dev.yaml"
printf '%s\n' 'PASS one service/deployment, both pools and the gateway URL in a ConfigMap'

# UAT uses EKS Pod Identity (the platform owns the account, so the chart must not render it); dev and prod use IRSA.
for env in dev prod; do
  grep -q 'eks.amazonaws.com/role-arn:' "$scratch/$env.yaml"
  grep -qx '      serviceAccountName: inhousesystems-service' "$scratch/$env.yaml"
done
absent 'eks.amazonaws.com/role-arn\|^kind: ServiceAccount' "$scratch/uat.yaml"
grep -qx '      serviceAccountName: uobkh-sg-uat-360portal-inhousesystems-app' "$scratch/uat.yaml"
if helm template $release deployment/chart -f deployment/dev.yaml "${fixed[@]}" --set database.host=$host \
  --set-string serviceAccount.roleArn= >/dev/null 2>"$scratch/error"; then exit 1; fi
grep -q 'serviceAccount.roleArn is required' "$scratch/error"
printf '%s\n' 'PASS Pod Identity in uat; IRSA in dev and prod, with roleArn required'

connection() {
  local file=$1 var=$2 role=$3 db=$4
  local prefix; prefix="$(basename "$file" .yaml)_"
  grep -A1 -F -- "- name: $var" "$file" | grep -qF "postgresql://$prefix${db}_role@$host:5432/$db?$tls"
  grep -qF "DATABASE_SESSION_ROLE, value: \"$prefix$role\"" "$file"
}
for env in dev uat prod; do
  connection "$scratch/$env.yaml" PDPA_DATABASE_URL workbench_pdpa_writer inhousesystems
  grep -qF "RWS_DB_USERNAME, value: \"${env}_inhousesystems_role\"" "$scratch/$env.yaml"
  connection "$scratch/$env.yaml" RWS_DATABASE_URL workbench_rws_writer inhousesystems
done
awk '/^kind: ConfigMap/{cm=1} /^---/{cm=0} cm' "$scratch/dev.yaml" >"$scratch/config.yaml"
absent 'DATABASE_URL\|PASSWORD' "$scratch/config.yaml"
printf '%s\n' 'PASS PDPA and RWS URLs from database.host and IAM in dev, uat and prod'

if helm template $release deployment/chart -f deployment/uat.yaml "${fixed[@]}" >/dev/null 2>"$scratch/error"; then exit 1; fi
grep -q 'database.host is required' "$scratch/error"
for bad in user:fixture_sensitive@db.example.invalid db.example.invalid/pdpa postgresql://db.example.invalid 'db.example.invalid?x=1'; do
  if helm template $release deployment/chart -f deployment/uat.yaml "${fixed[@]}" --set-string database.host="$bad" >/dev/null 2>"$scratch/error"; then exit 1; fi
  absent fixture_sensitive "$scratch/error"
done
if helm template $release deployment/chart -f deployment/uat.yaml "${fixed[@]}" --set database.host=$host \
  --set-string config.WORKBENCH_GATEWAY_URL=http://user:fixture_sensitive@example.invalid >/dev/null 2>"$scratch/error"; then exit 1; fi
absent fixture_sensitive "$scratch/error"
printf '%s\n' 'PASS a missing or malformed database.host, and credentials in public settings, are refused'

node -e 'const j = require("./deployment/dev-deploy.json"); if (!j.database.endpointOnly || j.secrets.some(s => s.name === process.argv[1])) process.exit(1)' "$secret"
printf '%s\n' 'PASS the deployment descriptor declares the RDS endpoint and IAM'

# The URLs verify RDS's certificate against the bundle the deployed image carries.
grep -qF 'https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem' \
  "$(node -p 'require("./deployment/dev-deploy.json").images[0].dockerfile')"
printf '%s\n' 'PASS the deployed image carries the RDS CA bundle'
