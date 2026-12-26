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
release=client360-service secret=client360-service-db-credentials host=db.example.invalid
fixed=(--set registry=example.invalid --set image.tag=fixture)
tls='sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem'

for env in dev uat prod; do
  hosts=(--set database.host=$host)
  helm lint deployment/chart -f "deployment/$env.yaml" "${fixed[@]}" "${hosts[@]}" >/dev/null
  helm template $release deployment/chart -f "deployment/$env.yaml" "${fixed[@]}" "${hosts[@]}" >"$scratch/$env.yaml"
  if grep -Eq 'DB_PASSWORD|WRITER_PASSWORD|READER_PASSWORD|db\.password|EXPORT_SERVICE_PASSWORD|db-credentials' "$scratch/$env.yaml"; then exit 1; fi
  absent 'secretRef:' "$scratch/$env.yaml"
  absent '^kind: Secret' "$scratch/$env.yaml"
done

# UAT uses EKS Pod Identity (the platform owns the account, so the chart must not render it); dev and prod use IRSA.
for env in dev prod; do
  grep -q 'eks.amazonaws.com/role-arn:' "$scratch/$env.yaml"
  grep -qx '      serviceAccountName: client360-service' "$scratch/$env.yaml"
done
absent 'eks.amazonaws.com/role-arn\|^kind: ServiceAccount' "$scratch/uat.yaml"
grep -qx '      serviceAccountName: uobkh-sg-uat-360portal-centralised-address-app' "$scratch/uat.yaml"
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
  connection "$scratch/$env.yaml" CENTRALISED_ADDRESS_DATABASE_URL workbench_ca_reader centralised_address
  absent 'GOLD_DATABASE_URL\|GOLD_READER_PASSWORD\|/gold?' "$scratch/$env.yaml"
  grep -qF 'SERVICE_DATABASES, value: "centralised_address"' "$scratch/$env.yaml"
done
printf '%s\n' 'PASS Client 360 connects only to centralised_address with the CA login'

if helm template $release deployment/chart -f deployment/uat.yaml "${fixed[@]}" >/dev/null 2>"$scratch/error"; then exit 1; fi
grep -q 'database.host is required' "$scratch/error"
for bad in user:fixture_sensitive@db.example.invalid db.example.invalid/gold postgresql://db.example.invalid 'db.example.invalid?x=1'; do
  if helm template $release deployment/chart -f deployment/uat.yaml "${fixed[@]}" --set-string database.host="$bad" >/dev/null 2>"$scratch/error"; then exit 1; fi
  absent fixture_sensitive "$scratch/error"
done
printf '%s\n' 'PASS a missing or malformed database.host is refused'

node -e 'const j = require("./deployment/dev-deploy.json"); if (!j.database.endpointOnly || j.secrets.some(s => s.name === process.argv[1])) process.exit(1)' "$secret"
printf '%s\n' 'PASS the deployment descriptor declares the RDS endpoint and IAM'

# The URLs verify RDS's certificate against the bundle the deployed image carries.
grep -qF 'https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem' \
  "$(node -p 'require("./deployment/dev-deploy.json").images[0].dockerfile')"
printf '%s\n' 'PASS the deployed image carries the RDS CA bundle'
