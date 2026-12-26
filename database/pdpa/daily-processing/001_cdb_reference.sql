\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '10s';
DO $$ BEGIN
  IF current_database() <> 'cdb' THEN RAISE EXCEPTION 'Use the CDB database'; END IF;
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'cdb_service_reader') THEN
    RAISE EXCEPTION 'Provision cdb_service_reader before installing the reference views';
  END IF;
END $$;

CREATE SCHEMA IF NOT EXISTS pdpa_reference;
REVOKE ALL ON SCHEMA pdpa_reference FROM PUBLIC;
CREATE VIEW pdpa_reference.completed_publication AS
SELECT gold_run_id, publication, business_date, completed_at
FROM cdb_daily.batch
WHERE completed_at IS NOT NULL;

CREATE VIEW pdpa_reference.joint_holder AS
SELECT h.account_number::text, h.holder_sequence, h.gold_customer_id
FROM joint.holder h
JOIN shared.account a USING (account_id)
WHERE a.record_status = 'ACTIVE' AND a.account_type_code = 'JOINT';

GRANT USAGE ON SCHEMA pdpa_reference TO cdb_service_reader;
GRANT SELECT ON pdpa_reference.completed_publication, pdpa_reference.joint_holder TO cdb_service_reader;
COMMIT;
