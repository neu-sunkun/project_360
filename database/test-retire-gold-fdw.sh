#!/usr/bin/env bash
# retire-gold-fdw.sql on an installation with foreign tables: servers, mappings and passwords go; batch-schema foreign
# tables become owned tables with the same columns; functions typed on them come back with their grants; the rest
# (Gold copies, views over them) is dropped for the daily jobs to recreate. Runs twice to prove it is repeatable.
set -euo pipefail
cd "$(dirname "$0")/.."
host="retire-fdw-$$-$RANDOM"
docker run -d --name "$host" -e POSTGRES_PASSWORD=fixture postgres:16-alpine >/dev/null
trap 'docker rm -fv "$host" >/dev/null 2>&1 || true' EXIT
for _ in {1..30}; do
  if docker exec "$host" pg_isready -h 127.0.0.1 -q -U postgres; then break; fi
  sleep 1
done
sql() { docker exec -i "$host" psql -qX -v ON_ERROR_STOP=1 -U "${1:-postgres}" -d "${2:-inhousesystems}"; }
sql postgres postgres <<'SQL'
CREATE DATABASE inhousesystems;
CREATE ROLE inhousesystems_batch_role NOLOGIN;
CREATE ROLE workbench_pdpa_writer NOLOGIN;
CREATE ROLE inhousesystems_role LOGIN IN ROLE inhousesystems_batch_role;
SQL
sql <<'SQL'
CREATE EXTENSION postgres_fdw;
GRANT USAGE ON FOREIGN DATA WRAPPER postgres_fdw TO inhousesystems_role;
CREATE SERVER local_gold FOREIGN DATA WRAPPER postgres_fdw OPTIONS (host 'gold.invalid', dbname 'gold');
CREATE SERVER pdpa_cdb FOREIGN DATA WRAPPER postgres_fdw OPTIONS (host 'cdb.invalid', dbname 'cdb');
ALTER SERVER local_gold OWNER TO inhousesystems_role; ALTER SERVER pdpa_cdb OWNER TO inhousesystems_role;
CREATE USER MAPPING FOR inhousesystems_batch_role SERVER local_gold OPTIONS (user 'inhousesystems_gold_reader', password 'stored-secret');
CREATE USER MAPPING FOR inhousesystems_batch_role SERVER pdpa_cdb OPTIONS (user 'cdb_service_reader', password 'stored-secret');
CREATE SCHEMA gold AUTHORIZATION inhousesystems_role;
CREATE SCHEMA pdpa_daily AUTHORIZATION inhousesystems_batch_role;
CREATE SCHEMA rws_processing AUTHORIZATION inhousesystems_batch_role;
-- As the installers left them: created by the owner, in the batch schemas and in gold.
CREATE FOREIGN TABLE gold.dim_customer(customer_id integer, id_number text) SERVER local_gold;
CREATE VIEW gold.customer_ids AS SELECT customer_id FROM gold.dim_customer;
CREATE FOREIGN TABLE pdpa_daily.gold_runs(run_id bigint, source_completed_at timestamptz, subs8_lbusdt date,
  source_row_counts jsonb) SERVER local_gold OPTIONS (schema_name 'gold_changes', table_name 'runs');
CREATE FOREIGN TABLE pdpa_daily.cdb_joint_holder(account_number text, holder_sequence integer, gold_customer_id integer)
  SERVER pdpa_cdb OPTIONS (schema_name 'pdpa_reference', table_name 'joint_holder');
CREATE FOREIGN TABLE rws_processing.subs8_clidel(clino numeric, dateup text, timeup text) SERVER local_gold;
SET ROLE inhousesystems_batch_role;
ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
CREATE FUNCTION pdpa_daily.publication(expected timestamptz) RETURNS pdpa_daily.gold_runs
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE gold_run pdpa_daily.gold_runs;
BEGIN
  SELECT * INTO STRICT gold_run FROM pdpa_daily.gold_runs WHERE source_completed_at = expected;
  RETURN gold_run;
END $$;
GRANT EXECUTE ON FUNCTION pdpa_daily.publication(timestamptz) TO workbench_pdpa_writer;
CREATE PROCEDURE pdpa_daily.run_after_cdb(IN expected timestamptz, INOUT p_status text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE gold_run pdpa_daily.gold_runs;
BEGIN gold_run := pdpa_daily.publication(expected); p_status := 'APPLIED'; END $$;
RESET ROLE;
SQL

for run in first second; do
  sql inhousesystems_role < database/retire-gold-fdw.sql
done

sql inhousesystems_role <<'SQL'
DO $$ BEGIN
  IF EXISTS (SELECT FROM pg_foreign_server) OR EXISTS (SELECT FROM pg_user_mappings) OR EXISTS (SELECT FROM pg_foreign_table) THEN
    RAISE EXCEPTION 'FDW objects remain';
  END IF;
  IF to_regclass('gold.dim_customer') IS NOT NULL OR to_regclass('gold.customer_ids') IS NOT NULL THEN
    RAISE EXCEPTION 'Gold copies must be left for the daily job to create';
  END IF;
  IF (SELECT relkind FROM pg_class WHERE oid='pdpa_daily.gold_runs'::regclass) <> 'r'
     OR (SELECT relowner::regrole::text FROM pg_class WHERE oid='rws_processing.subs8_clidel'::regclass) <> 'inhousesystems_batch_role'
     OR (SELECT string_agg(attname||':'||format_type(atttypid,atttypmod),',' ORDER BY attnum) FROM pg_attribute
         WHERE attrelid='pdpa_daily.cdb_joint_holder'::regclass AND attnum>0)
        <> 'account_number:text,holder_sequence:integer,gold_customer_id:integer' THEN
    RAISE EXCEPTION 'Batch tables were not recreated with their columns and owner';
  END IF;
  IF NOT has_function_privilege('workbench_pdpa_writer','pdpa_daily.publication(timestamptz)','EXECUTE')
     OR has_function_privilege('public','pdpa_daily.publication(timestamptz)','EXECUTE')
     OR (SELECT prorettype FROM pg_proc WHERE oid='pdpa_daily.publication(timestamptz)'::regprocedure)
        <> 'pdpa_daily.gold_runs'::regtype THEN
    RAISE EXCEPTION 'pdpa_daily.publication was not recreated with its type and grants';
  END IF;
END $$;
INSERT INTO pdpa_daily.gold_runs VALUES (7, '2026-12-17 02:00+00', '2026-12-16', '{}');
SET ROLE inhousesystems_batch_role;
CALL pdpa_daily.run_after_cdb('2026-12-17 02:00+00', NULL);
SQL
printf '%s\n' 'PASS retire-gold-fdw.sql: servers, mappings and stored passwords removed; batch tables and typed functions kept; repeatable'
