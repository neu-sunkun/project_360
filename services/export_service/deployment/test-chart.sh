#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
args=(export-service deployment/chart -f deployment/dev.yaml --set registry=example.invalid --set image.tag=fixture --set database.host=fixture.invalid)
helm lint deployment/chart -f deployment/dev.yaml --set registry=example.invalid --set image.tag=fixture --set database.host=fixture.invalid >/dev/null
helm template "${args[@]}" >"$scratch/dev.yaml"
! grep -q 'persistentVolumeClaim:' "$scratch/dev.yaml"
grep -q 'emptyDir: {}' "$scratch/dev.yaml"
grep -q 'mountPath: /app/export-data' "$scratch/dev.yaml"
grep -q 'configMapRef: {name: export-service-config}' "$scratch/dev.yaml"
grep -q 'kind: ConfigMap' "$scratch/dev.yaml"
grep -q 'eks.amazonaws.com/role-arn:' "$scratch/dev.yaml"
if grep -Eq 'DB_PASSWORD|WRITER_PASSWORD|READER_PASSWORD|db\.password|EXPORT_SERVICE_PASSWORD|db-credentials' "$scratch/dev.yaml"; then exit 1; fi
! grep -q 'key: EXPORT_STORE_URL' "$scratch/dev.yaml"
grep -q 'http://inhousesystems-service:8080' "$scratch/dev.yaml"
! grep -q 'WORKBENCH_DB_PASSWORD' "$scratch/dev.yaml"
! grep -q 'secretRef:' "$scratch/dev.yaml"
awk '/^kind: ConfigMap/{cm=1} /^---/{cm=0} cm' "$scratch/dev.yaml" >"$scratch/config.yaml"
grep -Fq 'EXPORT_STORE_URL: "postgresql://dev_exports_role@fixture.invalid:5432/exports?sslmode=verify-full' "$scratch/config.yaml"
grep -Fq 'CDB_SERVICE_URL: "http://cdb-service:8080"' "$scratch/config.yaml"
! grep -q 'EXPORT_SERVICE_PASSWORD\|EXPORT_DB_PASSWORD_FILE\|password=' "$scratch/config.yaml"
grep -q 'export-service-feature-signing' "$scratch/dev.yaml"
printf '%s\n' 'PASS export: password-free URL in ConfigMap; IAM enabled'

if helm template "${args[@]}" --set exportStorageMode=persistent >"$scratch/missing.yaml" 2>"$scratch/error"; then exit 1; fi
grep -q 'exportClaimName must reference persistent CSV storage' "$scratch/error"
helm template "${args[@]}" --set exportStorageMode=persistent --set exportClaimName=fixture-claim >"$scratch/persistent.yaml"
grep -q 'persistentVolumeClaim:' "$scratch/persistent.yaml"
grep -q 'claimName: fixture-claim' "$scratch/persistent.yaml"
printf '%s\n' 'PASS persistent mode: claim required and correctly mounted'

if helm template "${args[@]}" --set exportClaimName=fixture-claim >"$scratch/ignored.yaml" 2>"$scratch/error"; then exit 1; fi
grep -q 'refusing to ignore configured storage' "$scratch/error"
if helm template "${args[@]}" --set exportStorageMode=unknown >"$scratch/unknown.yaml" 2>"$scratch/error"; then exit 1; fi
grep -q 'exportStorageMode must be ephemeral or persistent' "$scratch/error"
printf '%s\n' 'PASS storage configuration cannot silently ignore a claim or unknown mode'

helm template "${args[@]}" --set configMapName=fixture-config >"$scratch/custom.yaml"
grep -q 'configMapRef: {name: fixture-config}' "$scratch/custom.yaml"
helm template "${args[@]}" --set config.MASTERSEARCH_SERVICE_URL=http://changed.invalid >"$scratch/changed.yaml"
[[ $(awk '/checksum\/config:/{print $2}' "$scratch/dev.yaml") != "$(awk '/checksum\/config:/{print $2}' "$scratch/changed.yaml")" ]]
printf '%s\n' 'PASS configuration edits change the pod checksum for automatic rollout'
helm template "${args[@]}" --set config.CDB_SERVICE_URL=http://cdb-override.invalid:8080 >"$scratch/cdb.yaml"
grep -Fq 'CDB_SERVICE_URL: "http://cdb-override.invalid:8080"' "$scratch/cdb.yaml"
[[ $(awk '/checksum\/config:/{print $2}' "$scratch/dev.yaml") != "$(awk '/checksum\/config:/{print $2}' "$scratch/cdb.yaml")" ]]
printf '%s\n' 'PASS CDB URL is public configuration; overrides change the pod checksum'
for setting in config.MASTERSEARCH_SERVICE_URL= config.CDB_SERVICE_URL= config.EXPORT_STORE_URL=fixture_sensitive database.host= database.user=user:fixture_sensitive database.host=user:fixture_sensitive@fixture.invalid config.WORKBENCH_GATEWAY_URL=http://user:fixture_sensitive@example.invalid 'config.WORKBENCH_GATEWAY_URL=http://example.invalid?password=fixture_sensitive' config.CDB_SERVICE_URL=http://user:fixture_sensitive@cdb.invalid 'config.CDB_SERVICE_URL=http://cdb.invalid?password=fixture_sensitive' 'config.CDB_SERVICE_URL=http://cdb.invalid?sslpassword=fixture_sensitive'; do
  if helm template "${args[@]}" --set-string "$setting" >"$scratch/invalid.yaml" 2>"$scratch/error"; then exit 1; fi
  ! grep -q fixture_sensitive "$scratch/error"
done
printf '%s\n' 'PASS missing public settings and credential-bearing public configuration are rejected'
