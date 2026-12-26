-- Upgrade the existing GOLD SUBS8 mirrors before deploying the current importer.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
DO $$ BEGIN
  IF current_database() <> 'gold' THEN RAISE EXCEPTION 'Run in gold'; END IF;
END $$;
SELECT pg_advisory_xact_lock(360,1);
ALTER TABLE gold.subs8_cliadd ADD COLUMN IF NOT EXISTS source_cfd boolean;
ALTER TABLE gold.subs8_clichg ADD COLUMN IF NOT EXISTS chgdes text, ADD COLUMN IF NOT EXISTS clinm1 text;
COMMIT;
