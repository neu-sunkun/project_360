#!/usr/bin/env bash
# Checks cutover-sql.sh, which renames an existing environment's unprefixed roles to their prefixed names.
# Uses a throwaway PostgreSQL container when docker is available (CUTOVER_TEST_DOCKER=0 skips that part).
set -euo pipefail
cd "$(dirname "$0")"
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"; [[ -n ${container-} ]] && docker rm -f "$container" >/dev/null 2>&1 || true' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }

./cutover-sql.sh dev_ >"$scratch/dev.sql"
# Every canonical role and the four schema-named logins are covered, plus the legacy batch owners: rws_batch_owner
# and cdb_batch_owner are renamed; pdpa_batch_owner is merged into inhousesystems_batch_role, which owns both jobs.
while read -r role; do
  grep -qF "('$role','dev_$role')" "$scratch/dev.sql" || fail "missing $role"
done < <(grep -vE '^\s*(#|$)' roles.txt | tr -d '\r'; printf '%s\n' workflow case_api pif notification)
for pair in rws_batch_owner:dev_inhousesystems_batch_role cdb_batch_owner:dev_cdb_batch_role; do
  grep -qF "('${pair%%:*}','${pair#*:}')" "$scratch/dev.sql" || fail "missing legacy ${pair%%:*}"
done
grep -qF "merge_from text := 'pdpa_batch_owner'" "$scratch/dev.sql" || fail 'missing the pdpa_batch_owner merge'
if ./cutover-sql.sh staging_ >/dev/null 2>&1; then fail 'accepted prefix staging_'; fi
printf '%s\n' 'PASS the cutover renames every canonical role and the legacy batch owners, and merges pdpa_batch_owner'

[[ ${CUTOVER_TEST_DOCKER-1} == 1 ]] && command -v docker >/dev/null || { echo 'SKIP database run (no docker)'; exit 0; }
container=cutover-test-$$
docker run -d --name "$container" -e POSTGRES_PASSWORD=fixture postgres:16-alpine >/dev/null
for _ in $(seq 30); do docker exec "$container" pg_isready -qU postgres 2>/dev/null && break; sleep 1; done
sleep 2
psql() { docker exec -i "$container" psql -qtAX -v ON_ERROR_STOP=1 -U postgres "$@"; }
psql <<'EOF'
CREATE ROLE rws_batch_owner NOLOGIN; CREATE ROLE client360_gold_reader LOGIN PASSWORD 'fixture';
CREATE ROLE notification LOGIN; CREATE ROLE dev_workbench_rbac_manager LOGIN; CREATE ROLE workbench_rbac_manager LOGIN;
CREATE SCHEMA rws_processing AUTHORIZATION rws_batch_owner;
CREATE TABLE public.dim_account(id int); GRANT SELECT ON public.dim_account TO client360_gold_reader;
-- PDPA's former owner: a schema, a SECURITY DEFINER routine, table grants, FDW mappings and default privileges.
CREATE ROLE pdpa_batch_owner NOLOGIN; CREATE ROLE pdpa_batch_runner LOGIN;
CREATE SCHEMA pdpa_daily AUTHORIZATION pdpa_batch_owner;
CREATE TABLE public.pdpa_clients(id int); GRANT SELECT, INSERT, DELETE ON public.pdpa_clients TO pdpa_batch_owner;
CREATE EXTENSION postgres_fdw;
CREATE SERVER local_gold FOREIGN DATA WRAPPER postgres_fdw; CREATE SERVER pdpa_cdb FOREIGN DATA WRAPPER postgres_fdw;
GRANT USAGE ON FOREIGN SERVER local_gold, pdpa_cdb TO pdpa_batch_owner, rws_batch_owner;
CREATE USER MAPPING FOR rws_batch_owner SERVER local_gold OPTIONS (user 'gold_rws', password 'fixture');
CREATE USER MAPPING FOR pdpa_batch_owner SERVER local_gold OPTIONS (user 'gold_pdpa', password 'fixture');
CREATE USER MAPPING FOR pdpa_batch_owner SERVER pdpa_cdb OPTIONS (user 'cdb_pdpa', password 'fixture');
SET ROLE pdpa_batch_owner;
ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
CREATE PROCEDURE pdpa_daily.run() LANGUAGE sql SECURITY DEFINER AS $$ SELECT 1 $$;
RESET ROLE;
GRANT USAGE ON SCHEMA pdpa_daily TO pdpa_batch_runner; GRANT EXECUTE ON PROCEDURE pdpa_daily.run() TO pdpa_batch_runner;
EOF
psql <"$scratch/dev.sql" >"$scratch/run.log" 2>&1
[[ $(psql -c "SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname='rws_processing'") == dev_inhousesystems_batch_role ]] || fail 'schema owner follows the rename'
[[ $(psql -c "SELECT has_table_privilege('dev_client360_gold_reader','public.dim_account','SELECT')") == t ]] || fail 'grants follow the rename'
[[ $(psql -c "SELECT count(*) FROM pg_roles WHERE rolname IN ('rws_batch_owner','client360_gold_reader','notification')") == 0 ]] || fail 'old names remain'
owner=dev_inhousesystems_batch_role
[[ $(psql -c "SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname='pdpa_daily'") == $owner ]] || fail 'the merged role owns pdpa_daily'
[[ $(psql -c "SELECT pg_get_userbyid(proowner) FROM pg_proc WHERE proname='run'") == $owner ]] || fail 'the merged role owns the PDPA routine'
[[ $(psql -c "SELECT has_table_privilege('$owner','public.pdpa_clients','SELECT,INSERT,DELETE')") == t ]] || fail 'PDPA table grants move to the merged role'
[[ $(psql -c "SELECT has_function_privilege('dev_pdpa_batch_runner','pdpa_daily.run()','EXECUTE')") == t ]] || fail 'the runner keeps EXECUTE'
mappings=$(psql -c "SELECT string_agg(srvname||'='||array_to_string(umoptions,','),' ' ORDER BY srvname) FROM pg_user_mappings WHERE usename='$owner'")
[[ $mappings == 'local_gold=user=gold_rws,password=fixture pdpa_cdb=user=cdb_pdpa,password=fixture' ]] \
  || fail "mappings: keep RWS's gold mapping, add PDPA's CDB mapping (got $mappings)"
[[ $(psql -c "SELECT count(*) FROM pg_roles WHERE rolname='pdpa_batch_owner'") == 0 ]] || fail 'pdpa_batch_owner is dropped'
[[ $(psql -c "SELECT count(*) FROM pg_default_acl WHERE defaclrole='$owner'::regrole AND defaclobjtype='f'") == 1 ]] || fail 'default privileges carry over'
[[ $(psql -c "SELECT count(*) FROM pg_roles WHERE rolname='workbench_rbac_manager'") == 1 ]] || fail 'a role whose new name exists must be left for review'
grep -q 'workbench_rbac_manager' "$scratch/run.log" || fail 'the skipped role must be reported'
psql <"$scratch/dev.sql" >/dev/null || fail 'running twice must be safe'
printf '%s\n' 'PASS on PostgreSQL 16: ownership and grants follow the rename; pdpa_batch_owner merges into the batch owner; conflicts are reported, reruns are safe'
