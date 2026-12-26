\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='15s';
DO $$ BEGIN
  IF current_database() NOT IN ('inhousesystems','rws_processing_test') THEN
    RAISE EXCEPTION 'Run in inhousesystems or rws_processing_test';
  END IF;
END $$;
SELECT pg_advisory_xact_lock(hashtextextended('rws-processing',0));
SET LOCAL ROLE inhousesystems_batch_role;

CREATE OR REPLACE FUNCTION rws_processing.prune_gold_account_reference() RETURNS bigint
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE removed bigint;
BEGIN
  IF NOT pg_try_advisory_xact_lock(hashtextextended('rws-processing',0)) THEN
    RAISE EXCEPTION USING ERRCODE='55P03', MESSAGE='RWS processing is active; retry reference cleanup after it completes';
  END IF;

  WITH expired AS (
    SELECT b.batch_id
    FROM rws_processing.batch_run b
    WHERE b.status IN ('APPLIED','WITH_EXCEPTIONS','REVERSED')
      AND b.applied_at IS NOT NULL
      AND EXISTS (SELECT FROM rws_processing.gold_account_reference r WHERE r.batch_id=b.batch_id)
    ORDER BY b.applied_at DESC, b.started_at DESC, b.batch_id DESC
    OFFSET 5
  )
  DELETE FROM rws_processing.gold_account_reference r
  USING expired e WHERE r.batch_id=e.batch_id;
  GET DIAGNOSTICS removed=ROW_COUNT;
  RETURN removed;
END $$;
REVOKE ALL ON FUNCTION rws_processing.prune_gold_account_reference() FROM PUBLIC;

CREATE OR REPLACE FUNCTION rws_processing.enforce_gold_reference_retention() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  PERFORM rws_processing.prune_gold_account_reference();
  RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION rws_processing.enforce_gold_reference_retention() FROM PUBLIC;

DROP TRIGGER IF EXISTS gold_reference_retention ON rws_processing.batch_run;
CREATE TRIGGER gold_reference_retention
AFTER UPDATE OF status ON rws_processing.batch_run
FOR EACH ROW WHEN (OLD.status IS DISTINCT FROM NEW.status AND NEW.status IN ('APPLIED','WITH_EXCEPTIONS'))
EXECUTE FUNCTION rws_processing.enforce_gold_reference_retention();
COMMIT;
