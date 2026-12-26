\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF (SELECT baseline_run_id IS NULL FROM rws_processing.settings) THEN
    RAISE EXCEPTION 'Establish the historical baseline before activation';
  END IF;
END $$;
UPDATE rws_processing.settings SET enabled=true WHERE singleton;
COMMIT;
SELECT enabled,baseline_run_id,cutover_date FROM rws_processing.settings;
