\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='10s';
DO $$ BEGIN
  IF current_database() <> 'cdb' AND current_database() NOT LIKE 'cdb_daily_test_%' THEN
    RAISE EXCEPTION 'Install daily processing in CDB';
  END IF;
  -- The DBA grants membership before installation (database/rds-check.cjs roles).
  IF (SELECT count(*) FROM pg_roles
      WHERE rolname IN ('cdb_batch_role', 'cdb_batch_runner')
        AND NOT rolcanlogin AND pg_has_role(current_user, oid, 'MEMBER')) <> 2 THEN
    RAISE EXCEPTION 'Provision both NOLOGIN batch roles and database login memberships first';
  END IF;
END $$;

-- The daily jobs keep Gold copies in gold (gold-refresh/gold-copies.cjs) and grant them to cdb_batch_role.
CREATE SCHEMA IF NOT EXISTS gold AUTHORIZATION cdb_role;
CREATE SCHEMA cdb_daily AUTHORIZATION cdb_batch_role;
REVOKE ALL ON SCHEMA cdb_daily FROM PUBLIC;
GRANT USAGE ON SCHEMA cdb_daily TO cdb_batch_runner;
GRANT USAGE ON SCHEMA gold,shared,individual,joint,corporate,third_party,estate_trustee,da_sub,ref,audit,app_meta
  TO cdb_batch_role;

-- Local copies of Gold, refreshed by the CDB Job before each batch (gold-refresh/gold-copies.cjs).
SET LOCAL ROLE cdb_batch_role;
CREATE TABLE cdb_daily.gold_runs (
  run_id bigint, previous_run_id bigint, source_completed_at timestamptz,
  projection_version integer, subs8_lbusdt date, source_row_counts jsonb
);
CREATE TABLE cdb_daily.gold_fields (
  run_id bigint, account_id integer, account_number text, field_name text, change_kind text
);
CREATE TABLE cdb_daily.gold_accounts (
  account_id integer, account_number text, account_category text, account_status text,
  date_account_open date, special_indicator_1 text, special_indicator_2 text,
  account_id_number text, member_ids integer[], member_numbers text[], primary_number text,
  primary_customer_type text, customer_category_code text
);
CREATE TABLE cdb_daily.cliadd (clino numeric,dateup text);
CREATE TABLE cdb_daily.clichg (clino numeric,dateup text,chgcde text);
CREATE TABLE cdb_daily.clidel (clino numeric,dateup text);
RESET ROLE;
GRANT SELECT ON ALL TABLES IN SCHEMA cdb_daily TO cdb_batch_role;

GRANT SELECT,INSERT ON shared.account,individual.account_profile,joint.account_profile,joint.holder TO cdb_batch_role;
GRANT SELECT ON corporate.account_profile,ref.risk_type,ref.risk_type_scope,
  third_party.authorisation,third_party.linked_account,estate_trustee.estate_profile,
  estate_trustee.trustee_assignment,da_sub.account TO cdb_batch_role;
GRANT SELECT,INSERT,DELETE ON individual.risk_assessment,individual.tax_risk_assessment,
  joint.account_risk_assessment,joint.account_tax_risk_assessment,
  corporate.account_risk_assessment,corporate.account_tax_risk_assessment TO cdb_batch_role;
GRANT UPDATE(record_status) ON shared.account TO cdb_batch_role;
GRANT UPDATE(is_high_aml_risk,is_high_tax_aml_risk)
  ON individual.account_profile,joint.account_profile,corporate.account_profile TO cdb_batch_role;
GRANT SELECT,INSERT ON audit.operation,audit.reference_snapshot TO cdb_batch_role;
GRANT EXECUTE ON FUNCTION app_meta.usable_id(text) TO cdb_batch_role;

SET LOCAL ROLE cdb_batch_role;
ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
CREATE TABLE cdb_daily.control (
  singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton),
  enabled boolean NOT NULL DEFAULT false,
  start_after_run bigint,
  CHECK(NOT enabled OR start_after_run IS NOT NULL)
);
INSERT INTO cdb_daily.control DEFAULT VALUES;

CREATE TABLE cdb_daily.batch (
  gold_run_id bigint PRIMARY KEY,
  publication timestamptz NOT NULL UNIQUE,
  business_date date NOT NULL,
  previous_run_id bigint NOT NULL,
  previous_business_date date NOT NULL,
  started_at timestamptz NOT NULL DEFAULT transaction_timestamp(),
  completed_at timestamptz
);

CREATE TABLE cdb_daily.work_item (
  gold_run_id bigint NOT NULL REFERENCES cdb_daily.batch,
  account_number text NOT NULL,
  gold_account_id integer,
  source_paths text[] NOT NULL,
  account_type text,
  outcome text,
  hold_reason text,
  operation_id uuid,
  PRIMARY KEY(gold_run_id,account_number)
);
CREATE INDEX ON cdb_daily.work_item(operation_id) WHERE operation_id IS NOT NULL;

\ir 002_sources.sql
\ir 003_business.sql
\ir 004_run.sql
GRANT EXECUTE ON PROCEDURE cdb_daily.run_after_gold(timestamptz,text) TO cdb_batch_runner;
RESET ROLE;
COMMIT;
