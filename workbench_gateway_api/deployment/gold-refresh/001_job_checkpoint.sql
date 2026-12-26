-- Run once against RDS gold as gold_role (the database's one login, which owns its schemas) BEFORE enabling the
-- CronJob. Not a job migration. The Gold worker and every daily job read and write this table as gold_role.
-- Existing RWS columns are retained for compatibility with the previous combined
-- package. Split jobs leave them NULL; RWS outcomes belong to inhousesystems.
\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF current_database()<>'gold' THEN RAISE EXCEPTION 'Install this checkpoint only in gold'; END IF;
  IF to_regclass('app_meta.source_sync') IS NULL THEN RAISE EXCEPTION 'Existing gold publication metadata is required'; END IF;
END $$;
CREATE TABLE IF NOT EXISTS app_meta.gold_refresh_job (
  job_namespace text NOT NULL,
  job_name text NOT NULL,
  stage text NOT NULL DEFAULT 'GOLD_COMPLETE' CHECK(stage IN ('GOLD_COMPLETE','RWS_COMPLETE')),
  source_completed_at timestamptz NOT NULL,
  row_counts jsonb NOT NULL,
  recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  rws_batch_id uuid,
  rws_status text CHECK(rws_status IN ('APPLIED','WITH_EXCEPTIONS','ALREADY_PROCESSED')),
  rws_completed_at timestamptz,
  PRIMARY KEY(job_namespace,job_name),
  CHECK((stage='GOLD_COMPLETE' AND rws_status IS NULL AND rws_completed_at IS NULL) OR
        (stage='RWS_COMPLETE' AND rws_status IS NOT NULL AND rws_completed_at IS NOT NULL))
);
REVOKE ALL ON app_meta.gold_refresh_job FROM PUBLIC;
COMMIT;
