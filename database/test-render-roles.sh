#!/usr/bin/env bash
# Checks render-roles.sh and that every role the repository's owner-run SQL names is a canonical role.
set -euo pipefail
cd "$(dirname "$0")"
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }

# 1. Each canonical role gets the prefix; schemas, columns and already-prefixed names do not.
cat >"$scratch/in.sql" <<'EOF'
CREATE ROLE inhousesystems_batch_role NOLOGIN;
GRANT USAGE ON SCHEMA rws_processing TO rws_batch_runner;
GRANT SELECT ON gold.dim_account TO workbench_ca_reader, cdb_service_reader;
SET LOCAL ROLE cdb_batch_role;
IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'cdb_service_reader') THEN
SELECT reader_count FROM cdb.workbench_ca_reader_audit;
GRANT USAGE ON SCHEMA notification TO notification;
ALTER TABLE gold.x OWNER TO gold_role;
EOF
for prefix in dev_ uat_ prod_; do
  ./render-roles.sh "$prefix" <"$scratch/in.sql" >"$scratch/out.sql"
  grep -qx "CREATE ROLE ${prefix}inhousesystems_batch_role NOLOGIN;" "$scratch/out.sql" || fail "$prefix create"
  grep -qx "GRANT USAGE ON SCHEMA rws_processing TO ${prefix}rws_batch_runner;" "$scratch/out.sql" || fail "$prefix schema kept, role prefixed"
  grep -qx "GRANT SELECT ON gold.dim_account TO ${prefix}workbench_ca_reader, ${prefix}cdb_service_reader;" "$scratch/out.sql" || fail "$prefix list"
  grep -qx "SET LOCAL ROLE ${prefix}cdb_batch_role;" "$scratch/out.sql" || fail "$prefix set role"
  grep -qF "rolname = '${prefix}cdb_service_reader'" "$scratch/out.sql" || fail "$prefix literal"
  grep -qx "SELECT reader_count FROM cdb.workbench_ca_reader_audit;" "$scratch/out.sql" || fail "$prefix longer identifiers untouched"
  grep -qx "GRANT USAGE ON SCHEMA notification TO notification;" "$scratch/out.sql" || fail "$prefix ambiguous names are not rendered"
  grep -qx "ALTER TABLE gold.x OWNER TO ${prefix}gold_role;" "$scratch/out.sql" || fail "$prefix owner"
  ./render-roles.sh "$prefix" <"$scratch/out.sql" | cmp -s - "$scratch/out.sql" || fail "$prefix rendering twice changes the output"
done
printf '%s\n' 'PASS canonical roles get the environment prefix; schemas and longer names do not'

# 2. Only an environment prefix is accepted.
for bad in '' dev UAT_ 'dev_;drop' 'x y_' 9dev_; do
  if ./render-roles.sh "$bad" <"$scratch/in.sql" >/dev/null 2>&1; then fail "accepted prefix '$bad'"; fi
done
printf '%s\n' 'PASS invalid prefixes are refused'

# 3. Every role named by owner-run SQL in the repository is canonical, so rendering never misses one.
# role-names.pl lists the roles a SQL file grants to, revokes from, owns, sets, creates or looks up by name.
roles=$(grep -vE '^\s*(#|$)' roles.txt | tr -d '\r' | sort -u)
uncanonical() { # uncanonical <sql files...>: role names that are neither canonical nor keywords/ambiguous names
  for file in "$@"; do perl role-names.pl "$file"; done | sort -u |
    grep -vxE '(public|current_user|session_user|current_role|notification)' |
    comm -23 - <(printf '%s\n' "$roles") || true
}
mapfile -t sql < <(cd .. && find database workbench_gateway_api/deployment/gold-refresh workbench_gateway_api/database \
  workbench_gateway_api/src/main/resources/sql services/entra_service/database \
  services/notification_inbox_service/src/main/resources/db services/mastersearch_service/database services/client360_service/database \
  -name '*.sql' 2>/dev/null | sed 's#^#../#' | sort)
missing=$(uncanonical "${sql[@]}")
[[ -z $missing ]] || fail "SQL names roles missing from roles.txt: $(echo $missing)"
count=$(for file in "${sql[@]}"; do perl role-names.pl "$file"; done | sort -u | wc -l | tr -d ' ')
(( count >= 10 )) || fail "role extraction found only $count names"
printf 'GRANT SELECT ON gold.dim_account TO rogue_reader;\n' >"$scratch/rogue.sql"
[[ $(uncanonical "$scratch/rogue.sql") == rogue_reader ]] || fail 'an unknown role must be reported'
printf '%s\n' "PASS all $count role names in ${#sql[@]} SQL files are canonical; an unknown role is caught"
