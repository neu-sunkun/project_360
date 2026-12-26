-- Install in gold as its database owner before enabling the service workers.
\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF current_database() <> 'gold' OR to_regclass('app_meta.gold_refresh_job') IS NULL THEN
    RAISE EXCEPTION 'Install the Gold checkpoint before the service run ledger';
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS app_meta.processing_run (
  id text PRIMARY KEY,
  job text NOT NULL CHECK (job IN ('gold','rws','cdb','pdpa','client360','mastersearch')),
  origin text NOT NULL CHECK (origin IN ('Manual','Scheduled','Automatic','Recovery')),
  actor text NOT NULL,
  status text NOT NULL DEFAULT 'queued' CHECK (status IN
    ('queued','running','succeeded','warning','failed','interrupted')),
  requested_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  started_at timestamptz,
  finished_at timestamptz,
  gold_job text,
  publication timestamptz,
  checkpoint jsonb,
  depends_on text REFERENCES app_meta.processing_run(id),
  missed_run text REFERENCES app_meta.processing_run(id),
  missed_at timestamptz,
  schedule_key text,
  lines text[] NOT NULL DEFAULT '{}',
  CHECK ((origin = 'Scheduled') = (schedule_key IS NOT NULL)),
  CHECK ((origin = 'Recovery') = (missed_run IS NOT NULL AND missed_at IS NOT NULL))
);
CREATE UNIQUE INDEX IF NOT EXISTS processing_schedule_request
  ON app_meta.processing_run(job,schedule_key) WHERE schedule_key IS NOT NULL;
CREATE INDEX IF NOT EXISTS processing_job_history ON app_meta.processing_run(job,requested_at DESC,id);
CREATE INDEX IF NOT EXISTS processing_active ON app_meta.processing_run(job,requested_at)
  WHERE status IN ('queued','running');
CREATE INDEX IF NOT EXISTS processing_publication ON app_meta.processing_run(job,publication)
  WHERE status IN ('succeeded','warning');
REVOKE ALL ON app_meta.processing_run FROM PUBLIC;
CREATE TABLE IF NOT EXISTS app_meta.processing_worker (
  job text PRIMARY KEY CHECK (job IN ('gold','rws','cdb','pdpa','client360','mastersearch')),
  seen_at timestamptz NOT NULL
);
REVOKE ALL ON app_meta.processing_worker FROM PUBLIC;
COMMIT;
