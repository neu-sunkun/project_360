#!/usr/bin/env bash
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
secret=mastersearch-service-db-credentials host=db.example.invalid
tls='sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem'
fixed=(--set registry=example.invalid --set image.tag=fixture --set database.host=$host)
args=(mastersearch-service deployment/chart --namespace dev -f deployment/dev.yaml "${fixed[@]}")
helm lint deployment/chart --namespace dev -f deployment/dev.yaml "${fixed[@]}" >/dev/null
helm template "${args[@]}" >"$scratch/rendered.yaml"
grep -q 'kind: ConfigMap' "$scratch/rendered.yaml"
grep -q 'configMapRef: {name: mastersearch-service-config}' "$scratch/rendered.yaml"
grep -q 'CLIENT360_SERVICE_URL: "http://client360-service:8080"' "$scratch/rendered.yaml"
grep -q 'secretName: mastersearch-service-feature-signing' "$scratch/rendered.yaml"
absent 'secretRef:' "$scratch/rendered.yaml"
awk '/^kind: ConfigMap/{cm=1} /^---/{cm=0} cm' "$scratch/rendered.yaml" >"$scratch/config.yaml"
absent 'MASTERSEARCH_DATABASE_URL\|PASSWORD\|channel.key' "$scratch/config.yaml"
printf '%s\n' 'PASS Master Search: peer URL in ConfigMap; IAM login and private signing key'

for env in dev uat prod; do
  helm lint deployment/chart --namespace "$env" -f "deployment/$env.yaml" "${fixed[@]}" >/dev/null
  helm template mastersearch-service deployment/chart --namespace "$env" -f "deployment/$env.yaml" "${fixed[@]}" >"$scratch/$env.yaml"
  if [[ $env == uat ]]; then # EKS Pod Identity: the platform owns the account.
    absent 'eks.amazonaws.com/role-arn\|^kind: ServiceAccount' "$scratch/$env.yaml"
    grep -qx '      serviceAccountName: uobkh-sg-uat-360portal-mastersearch-app' "$scratch/$env.yaml"
  else
    grep -q 'eks.amazonaws.com/role-arn:' "$scratch/$env.yaml"
  fi
  if grep -Eq 'DB_PASSWORD|WRITER_PASSWORD|READER_PASSWORD|db\.password|EXPORT_SERVICE_PASSWORD|db-credentials' "$scratch/$env.yaml"; then exit 1; fi
  schema="&currentSchema=mastersearch"
  grep -qF "value: \"postgresql://${env}_mastersearch_role@$host:5432/mastersearch?$tls$schema\"" "$scratch/$env.yaml"
done
if helm template mastersearch-service deployment/chart -f deployment/uat.yaml --set registry=example.invalid --set image.tag=fixture >/dev/null 2>"$scratch/error"; then exit 1; fi
grep -q 'database.host is required' "$scratch/error"
for bad in user:fixture_sensitive@db.example.invalid db.example.invalid/mastersearch postgresql://db.example.invalid 'db.example.invalid?x=1'; do
  if helm template "${args[@]}" --set-string database.host="$bad" >/dev/null 2>"$scratch/error"; then exit 1; fi
  absent fixture_sensitive "$scratch/error"
done
node -e 'const j = require("./deployment/dev-deploy.json"); if (!j.database.endpointOnly || j.secrets.some(s => s.name === process.argv[1])) process.exit(1)' "$secret"
printf '%s\n' 'PASS database URL from database.host and IAM in dev, uat and prod; bad hosts refused'

helm template "${args[@]}" --set config.CLIENT360_SERVICE_URL=http://changed.invalid >"$scratch/changed.yaml"
[[ $(awk '/checksum\/config:/{print $2}' "$scratch/rendered.yaml") != "$(awk '/checksum\/config:/{print $2}' "$scratch/changed.yaml")" ]]
printf '%s\n' 'PASS Master Search config edits trigger a pod rollout'
for setting in config.CLIENT360_SERVICE_URL= config.MASTERSEARCH_DATABASE_URL=fixture_sensitive config.CLIENT360_SERVICE_URL=http://user:fixture_sensitive@example.invalid 'config.CLIENT360_SERVICE_URL=http://example.invalid?password=fixture_sensitive'; do
  if helm template "${args[@]}" --set-string "$setting" >"$scratch/invalid.yaml" 2>"$scratch/error"; then exit 1; fi
  absent fixture_sensitive "$scratch/error"
done
printf '%s\n' 'PASS missing peer URL and credentials in public settings are rejected'

# The URLs verify RDS's certificate against the bundle the deployed image carries.
grep -qF 'https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem' \
  "$(node -p 'require("./deployment/dev-deploy.json").images[0].dockerfile')"
printf '%s\n' 'PASS the deployed image carries the RDS CA bundle'
