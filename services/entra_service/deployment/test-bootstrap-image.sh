#!/usr/bin/env bash
# Runs the actual Job image, with synthetic credentials only. Never connects to RDS/Entra.
set -Eeuo pipefail
trap 'echo "Bootstrap image validation failed at line $LINENO (synthetic fixture only)" >&2' ERR
cd "$(dirname "$0")/.."
image=${1:?usage: test-bootstrap-image.sh IMAGE [POSTGRES_IMAGE]}
postgres_image=${2:-postgres:15}
suffix="entra-bootstrap-${RANDOM}-$$"
network=$suffix db=$suffix fixture_image="$suffix:synthetic-fixture"
cleanup() {
  docker rm -f "$db" >/dev/null 2>&1 || true
  docker image rm "$fixture_image" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
}
trap cleanup EXIT
docker network create "$network" >/dev/null
docker run -d --name "$db" --network "$network" --memory 256m --tmpfs /var/lib/postgresql/data \
  -e POSTGRES_PASSWORD=synthetic-postgres-owner "$postgres_image" >/dev/null
ready=false
for _ in {1..30};do
  # The initialization server accepts Unix sockets before the final TCP server starts.
  if docker exec "$db" pg_isready -h 127.0.0.1 -U postgres >/dev/null 2>&1;then ready=true;break;fi
  sleep 1
done
$ready || { echo 'Disposable PostgreSQL did not start' >&2;exit 1; }
admin() { docker exec -i "$db" psql -X -qAt -v ON_ERROR_STOP=1 -U postgres -d postgres "$@"; }
owner() { docker exec -i -e PGPASSWORD=synthetic-bootstrap-owner "$db" psql -X -qAt -v ON_ERROR_STOP=1 -h 127.0.0.1 -U entra_bootstrap_owner -d entra_access "$@"; }
admin <<'SQL'
CREATE ROLE entra_bootstrap_owner LOGIN CREATEROLE NOSUPERUSER NOCREATEDB NOREPLICATION NOBYPASSRLS PASSWORD 'synthetic-bootstrap-owner';
CREATE DATABASE entra_access OWNER entra_bootstrap_owner;
SQL
# Load the established schema and freshness policy, deliberately omit the cache migration.
for fixture in rbac-fixture.sql freshness-fixture.sql;do
  docker cp "src/test/resources/$fixture" "$db:/tmp/$fixture" >/dev/null
  owner -f "/tmp/$fixture" >/dev/null
done
owner <<'SQL'
INSERT INTO rbac.sync_state(tenant_id,enforce_directory_freshness) VALUES('10000000-0000-0000-0000-000000000001',false);
INSERT INTO rbac.groups(tenant_id,source,display_name) VALUES('10000000-0000-0000-0000-000000000001','LOCAL','Preserved local group');
INSERT INTO rbac.roles(tenant_id,code,display_name) VALUES('10000000-0000-0000-0000-000000000001','reviewer','Reviewer');
ALTER SEQUENCE rbac.access_audit_events_id_seq RENAME TO audit_restored_identity_seq;
REVOKE CONNECT,TEMPORARY ON DATABASE entra_access FROM PUBLIC;
REVOKE EXECUTE ON ALL FUNCTIONS IN SCHEMA rbac FROM PUBLIC;
SQL
policy_before=$(owner -c "SELECT md5(pg_get_functiondef('rbac.resolve_user_access(uuid,uuid)'::regprocedure))")
# Test-only layer over the exact application image; never pushed. Only public synthetic
# credentials are added. This avoids volume mounts forbidden by Bitbucket Cloud's Docker
# service, and matches the Job's numeric UID and Secret file modes with a read-only root.
docker build -q --tag "$fixture_image" - <<DOCKERFILE >/dev/null
FROM $image
USER 0
RUN mkdir -p /run/secrets/rds-admin /run/secrets/entra && \\
    printf %s entra_bootstrap_owner > /run/secrets/rds-admin/username && \\
    printf %s synthetic-bootstrap-owner > /run/secrets/rds-admin/password && \\
    printf %064d 0 | tr 0 a > /run/secrets/entra/sync-db.password && \\
    chown -R 1000:1000 /run/secrets && chmod 0750 /run/secrets /run/secrets/rds-admin /run/secrets/entra && \\
    chmod 0440 /run/secrets/rds-admin/* /run/secrets/entra/*
USER 1000:1000
DOCKERFILE
bootstrap() {
  docker run --rm --network "$network" --user 1000:1000 --read-only --tmpfs /tmp --memory 512m \
    -e ENTRA_GRAPH_TENANT_ID=10000000-0000-0000-0000-000000000001 \
    -e "ENTRA_SYNC_JDBC_URL=jdbc:postgresql://$db:5432/entra_access?sslmode=disable" \
    -e ENTRA_SYNC_DB_PASSWORD_FILE=/run/secrets/entra/sync-db.password \
    "$fixture_image" --bootstrap-database
}
bootstrap
hash_before=$(admin -c "SELECT rolpassword FROM pg_authid WHERE rolname='workbench_entra_sync'")
owner -c 'REVOKE CONNECT ON DATABASE entra_access FROM workbench_entra_sync' >/dev/null
bootstrap # Simulate retry after a partial install, retain the login/password.
[[ $hash_before == "$(admin -c "SELECT rolpassword FROM pg_authid WHERE rolname='workbench_entra_sync'")" ]]
[[ $policy_before == "$(owner -c "SELECT md5(pg_get_functiondef('rbac.resolve_user_access(uuid,uuid)'::regprocedure))")" ]]
[[ $(admin -c "SELECT NOT(rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls) FROM pg_roles WHERE rolname='workbench_entra_sync'") == t ]]
# Direct trigger EXECUTE grants are unnecessary: verify real writes with them revoked.
owner -c 'REVOKE EXECUTE ON ALL FUNCTIONS IN SCHEMA rbac FROM PUBLIC' >/dev/null
sync_password=$(printf %064d 0 | tr 0 a)
docker exec -i -e "PGPASSWORD=$sync_password" "$db" psql -X -qAt -v ON_ERROR_STOP=1 -h 127.0.0.1 -U workbench_entra_sync -d entra_access <<'SQL'
BEGIN;
SET LOCAL rbac.actor_kind='ENTRA_SYNC';
SET LOCAL rbac.change_reason='Synthetic image test';
INSERT INTO rbac.users(tenant_id,entra_object_id,display_name,account_enabled) VALUES('10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','Synthetic user',true);
INSERT INTO rbac.groups(tenant_id,source,entra_object_id,display_name) VALUES('10000000-0000-0000-0000-000000000001','ENTRA','30000000-0000-0000-0000-000000000001','Synthetic directory group');
INSERT INTO rbac.memberships(tenant_id,group_id,user_id,source) SELECT u.tenant_id,g.id,u.id,'ENTRA' FROM rbac.users u JOIN rbac.groups g ON g.tenant_id=u.tenant_id WHERE g.source='ENTRA';
UPDATE rbac.users SET display_name='Updated synthetic user';
SELECT rbac.ensure_default_reviewers('10000000-0000-0000-0000-000000000001','90000000-0000-0000-0000-000000000001');
UPDATE rbac.sync_state SET sync_requested_version=sync_requested_version+1;
COMMIT;
SQL
[[ $(owner -c "SELECT count(*) FROM rbac.role_assignments a JOIN rbac.roles r ON r.id=a.role_id WHERE r.code='reviewer' AND a.effect='GRANT'") == 1 ]]
[[ $(owner -c "SELECT count(*) FROM rbac.groups WHERE source='LOCAL'") == 1 ]]
[[ $(owner -c 'SELECT enforce_directory_freshness FROM rbac.sync_state') == f ]]
[[ $(owner -c "SELECT count(*) FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE'") == 7 ]]
[[ $(owner -c "SELECT count(*) FROM pg_trigger WHERE tgname='notify_access_cache' AND tgrelid IN(SELECT oid FROM pg_class WHERE relnamespace='rbac'::regnamespace)") == 6 ]]
echo "PASS bootstrap image ($postgres_image): restricted owner, new/existing login, hardened CONNECT/EXECUTE, restored sequence, triggers, reviewer grant and policy preservation"
