-- Owner installation. Concatenate 001 through 005 and execute with ON_ERROR_STOP.
-- One transaction installs the objects; no RWS business records are changed.
\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF current_database() NOT IN ('inhousesystems','rws_processing_test') THEN
    RAISE EXCEPTION 'Use inhousesystems or the isolated rws_processing_test database';
  END IF;
  IF to_regnamespace('rws_processing') IS NOT NULL THEN
    RAISE EXCEPTION 'rws_processing already exists; do not reinstall over processing history';
  END IF;
  -- The DBA grants membership before installation (database/rds-check.cjs roles).
  IF (SELECT count(*) FROM pg_roles
      WHERE rolname IN ('inhousesystems_batch_role', 'rws_batch_runner')
        AND NOT rolcanlogin AND pg_has_role(current_user, oid, 'MEMBER')) <> 2 THEN
    RAISE EXCEPTION 'Provision both NOLOGIN batch roles and database login memberships first';
  END IF;
END $$;

CREATE SCHEMA rws_processing AUTHORIZATION inhousesystems_batch_role;
REVOKE ALL ON SCHEMA rws_processing FROM PUBLIC;
-- The daily jobs keep Gold copies in gold and gold_delta (gold-refresh/gold-copies.cjs) and grant them to this role.
CREATE SCHEMA IF NOT EXISTS gold AUTHORIZATION inhousesystems_role;
CREATE SCHEMA IF NOT EXISTS gold_delta AUTHORIZATION inhousesystems_role;
GRANT USAGE ON SCHEMA rws,gold,gold_delta TO inhousesystems_batch_role;
GRANT SELECT,INSERT,UPDATE,DELETE ON rws.rws_clients TO inhousesystems_batch_role;
GRANT INSERT ON rws.rws_audit_log TO inhousesystems_batch_role;
GRANT SELECT ON rws.channel_mapping TO inhousesystems_batch_role;
SET LOCAL ROLE inhousesystems_batch_role;
ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;

CREATE TABLE rws_processing.settings (
  singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton),
  enabled boolean NOT NULL DEFAULT false,
  baseline_run_id bigint, cutover_date date,
  installed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  rule_version text NOT NULL DEFAULT 'gold-phase1-v1'
);
INSERT INTO rws_processing.settings(singleton) VALUES(true);
CREATE TABLE rws_processing.batch_run (
  batch_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  gold_run_id bigint NOT NULL, source_completed_at timestamptz NOT NULL,
  processing_date date NOT NULL, rule_version text NOT NULL,
  status text NOT NULL CHECK(status IN ('CAPTURING','BASELINED','PREPARED','APPLIED','WITH_EXCEPTIONS','FAILED','REVERSED')),
  started_at timestamptz NOT NULL DEFAULT clock_timestamp(), applied_at timestamptz,
  summary jsonb NOT NULL DEFAULT '{}', error_code text,
  reversed_at timestamptz, reversal_operation_id uuid, reversal_reason text
);
CREATE INDEX ON rws_processing.batch_run(gold_run_id,started_at DESC);
CREATE TABLE rws_processing.source_event (
  event_key text PRIMARY KEY, feed text NOT NULL CHECK(feed IN ('ADD','CHANGE','DELETE')),
  account_number text NOT NULL, source_date date, source_time text,
  source_id text, payload jsonb NOT NULL,
  observed_occurrences bigint NOT NULL CHECK(observed_occurrences>0),
  consumed_occurrences bigint NOT NULL DEFAULT 0 CHECK(consumed_occurrences>=0),
  first_seen_run bigint NOT NULL, last_seen_run bigint NOT NULL
);
CREATE INDEX ON rws_processing.source_event(account_number,source_date);
CREATE TABLE rws_processing.batch_event (
  batch_id uuid NOT NULL REFERENCES rws_processing.batch_run,
  event_key text NOT NULL REFERENCES rws_processing.source_event,
  observed_occurrences bigint NOT NULL, previous_consumed bigint NOT NULL,
  status text NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','EXCLUDED','EXCEPTION','CONSUMED')),
  reason text, PRIMARY KEY(batch_id,event_key)
);
CREATE TABLE rws_processing.gold_account_reference (
  batch_id uuid NOT NULL REFERENCES rws_processing.batch_run,
  account_number text NOT NULL, account_id integer NOT NULL,
  customer_id integer, holder_ids integer[] NOT NULL, holder_keys text[] NOT NULL,
  nric text, account_name text, account_status text, account_category text,
  account_group text, is_joint boolean, eligible boolean NOT NULL,
  is_singapore_national boolean, is_pr boolean, is_singapore_resident boolean,
  special_identity_link boolean NOT NULL,
  candidate_path text, seed_event_keys text[] NOT NULL DEFAULT '{}',
  proposed_ack_date date, acknowledgment_evidence jsonb,
  PRIMARY KEY(batch_id,account_number)
);
CREATE INDEX ON rws_processing.gold_account_reference(batch_id,account_id);
CREATE INDEX ON rws_processing.gold_account_reference USING gin(holder_keys);
CREATE INDEX ON rws_processing.gold_account_reference(batch_id,candidate_path);
CREATE TABLE rws_processing.planned_change (
  batch_id uuid NOT NULL REFERENCES rws_processing.batch_run,
  account_number text NOT NULL, raw_account_number text,
  target_count integer NOT NULL, action text NOT NULL DEFAULT 'NOOP'
    CHECK(action IN ('NOOP','CREATE','UPDATE','DELETE')),
  reason text NOT NULL DEFAULT 'NO_CHANGE', before_values jsonb, after_values jsonb,
  acknowledgment_evidence jsonb, audit_id uuid NOT NULL DEFAULT gen_random_uuid(),
  PRIMARY KEY(batch_id,account_number), UNIQUE(audit_id)
);
CREATE TABLE rws_processing.exception (
  batch_id uuid NOT NULL REFERENCES rws_processing.batch_run,
  account_number text NOT NULL DEFAULT '', event_key text NOT NULL DEFAULT '',
  reason text NOT NULL, details jsonb NOT NULL DEFAULT '{}',
  PRIMARY KEY(batch_id,account_number,event_key,reason)
);
CREATE VIEW rws_processing.daily_status AS
SELECT b.*,
  (SELECT count(*) FROM rws_processing.exception e WHERE e.batch_id=b.batch_id) AS exception_count
FROM rws_processing.batch_run b;
