\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
DO $$ BEGIN
  IF current_database() <> 'inhousesystems' THEN RAISE EXCEPTION 'Use the Inhouse Systems database'; END IF;
  -- The DBA grants membership before installation (database/rds-check.cjs roles).
  IF (SELECT count(*) FROM pg_roles
      WHERE rolname IN ('inhousesystems_batch_role', 'pdpa_batch_runner')
        AND NOT rolcanlogin AND pg_has_role(current_user, oid, 'MEMBER')) <> 2 THEN
    RAISE EXCEPTION 'Provision both NOLOGIN batch roles and database login memberships first';
  END IF;
END $$;

CREATE SCHEMA pdpa_daily AUTHORIZATION inhousesystems_batch_role;
REVOKE ALL ON SCHEMA pdpa_daily FROM PUBLIC;
GRANT USAGE ON SCHEMA pdpa_daily TO pdpa_batch_runner, workbench_pdpa_writer;
-- The daily jobs keep Gold copies in gold (gold-refresh/gold-copies.cjs) and grant them to inhousesystems_batch_role.
CREATE SCHEMA IF NOT EXISTS gold AUTHORIZATION inhousesystems_role;
GRANT USAGE ON SCHEMA cars, gold TO inhousesystems_batch_role;
GRANT SELECT, INSERT, DELETE ON cars.pdpa_clients TO inhousesystems_batch_role;
GRANT SELECT, INSERT ON cars.pdpa_audit_log TO inhousesystems_batch_role;

SET LOCAL ROLE inhousesystems_batch_role;
ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
-- Local copies, refreshed by the PDPA Job before each batch (gold-refresh/gold-copies.cjs): CDB's committed
-- publication and joint holders (read from CDB as cdb_role), and Gold's runs and SUBS8 deletes.
CREATE TABLE pdpa_daily.cdb_publication (
  gold_run_id bigint, publication timestamptz, business_date date, completed_at timestamptz
);
CREATE TABLE pdpa_daily.cdb_joint_holder (
  account_number text, holder_sequence integer, gold_customer_id integer
);
CREATE TABLE pdpa_daily.gold_runs (
  run_id bigint, source_completed_at timestamptz, subs8_lbusdt date, source_row_counts jsonb
);
CREATE TABLE pdpa_daily.gold_deletes (clino numeric, dateup text, timeup text);

CREATE TABLE pdpa_daily.control (
  singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
  enabled boolean NOT NULL DEFAULT false,
  start_after_business_date date,
  CHECK (NOT enabled OR start_after_business_date IS NOT NULL)
);
INSERT INTO pdpa_daily.control DEFAULT VALUES;

CREATE TABLE pdpa_daily.batch (
  gold_run_id bigint PRIMARY KEY,
  publication timestamptz NOT NULL UNIQUE,
  business_date date NOT NULL,
  completed_at timestamptz NOT NULL,
  removal_accounts integer NOT NULL,
  removed_rows integer NOT NULL,
  joint_matches integer NOT NULL,
  joint_exceptions integer NOT NULL,
  restored_at timestamptz
);
CREATE TABLE pdpa_daily.delete_event (
  account_number text NOT NULL,
  source_date text NOT NULL,
  source_time text NOT NULL,
  gold_run_id bigint NOT NULL REFERENCES pdpa_daily.batch,
  PRIMARY KEY (account_number, source_date, source_time)
);
CREATE INDEX ON pdpa_daily.delete_event (gold_run_id, account_number);
CREATE TABLE pdpa_daily.removal (
  gold_run_id bigint NOT NULL REFERENCES pdpa_daily.batch,
  account_number text NOT NULL,
  operation_id uuid NOT NULL UNIQUE,
  deleted_at timestamp NOT NULL,
  before_rows jsonb NOT NULL,
  restored_operation_id uuid,
  PRIMARY KEY (gold_run_id, account_number)
);
CREATE TABLE pdpa_daily.joint_applicant (
  account_number text NOT NULL,
  applicant_index integer NOT NULL,
  gold_customer_id integer,
  outcome text NOT NULL,
  PRIMARY KEY (account_number, applicant_index),
  CHECK ((outcome = 'MATCHED') = (gold_customer_id IS NOT NULL))
);
CREATE VIEW pdpa_daily.verified_joint_applicant AS
SELECT account_number, applicant_index, gold_customer_id
FROM pdpa_daily.joint_applicant WHERE outcome = 'MATCHED';
GRANT SELECT ON pdpa_daily.verified_joint_applicant TO workbench_pdpa_writer;

\ir 003_processing.sql
\ir 004_restore.sql
GRANT EXECUTE ON PROCEDURE pdpa_daily.run_after_cdb(timestamptz, text) TO pdpa_batch_runner;
RESET ROLE;
COMMIT;
