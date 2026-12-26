#!/usr/bin/env bash
# Exercise the role and schema setup before the business-table grants, using a non-admin login.
set -euo pipefail
cd "$(dirname "$0")/.."
host="batch-roles-$$-$RANDOM"
docker run -d --name "$host" -e POSTGRES_PASSWORD=fixture postgres:16-alpine >/dev/null
trap 'docker rm -fv "$host" >/dev/null 2>&1 || true' EXIT
for _ in {1..30}; do
  if docker exec "$host" pg_isready -h 127.0.0.1 -q -U postgres; then break; fi
  sleep 1
done
sql() { docker exec -i "$host" psql -qX -v ON_ERROR_STOP=1 -U "$1" -d "$2"; }
for db in inhousesystems cdb entra_access; do
  echo "CREATE DATABASE $db; CREATE ROLE uat_${db}_role LOGIN;" | sql postgres postgres
  node database/rds-check.cjs uat_ "$db" roles | sql postgres "$db"
done
for spec in rws:001_schema:inhousesystems pdpa:002_install:inhousesystems cdb:001_install:cdb; do
  IFS=: read -r package script db <<<"$spec"
  {
    sed -n '1,/^CREATE SCHEMA .* AUTHORIZATION .*_batch_role;/p' "database/$package/daily-processing/$script.sql"
    echo "SET LOCAL ROLE ${db}_batch_role; RESET ROLE; SET LOCAL ROLE ${package}_batch_runner; COMMIT;"
  } | ./database/render-roles.sh uat_ | sql "uat_${db}_role" "$db"
done
echo 'PASS batch schemas and session roles use pre-provisioned memberships without CREATEROLE'
