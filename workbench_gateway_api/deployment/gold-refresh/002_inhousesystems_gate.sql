-- Owner-run in RDS inhousesystems after installing the existing RWS processing.
-- Additive EKS entry point only. Does not replace the local/manual master.
\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF current_database()<>'inhousesystems' THEN RAISE EXCEPTION 'Install this gate only in inhousesystems'; END IF;
  IF to_regprocedure('rws_processing.run_daily_rws_from_gold(text,uuid,text)') IS NULL THEN
    RAISE EXCEPTION 'Install the existing RWS daily processing first';
  END IF;
END $$;
SET LOCAL ROLE inhousesystems_batch_role;
CREATE OR REPLACE PROCEDURE rws_processing.run_expected_daily_rws_from_gold(
  IN p_expected_publication timestamptz,
  INOUT p_batch uuid DEFAULT NULL, INOUT p_status text DEFAULT NULL)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE actual_publication timestamptz;
BEGIN
  IF NOT pg_try_advisory_xact_lock(hashtextextended('rws-processing',0)) THEN
    p_status='BUSY'; RETURN;
  END IF;
  SELECT source_completed_at INTO actual_publication FROM gold_delta.runs ORDER BY run_id DESC LIMIT 1;
  IF p_expected_publication IS NULL OR actual_publication IS DISTINCT FROM p_expected_publication THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='Expected gold publication is not current in inhousesystems';
  END IF;
  CALL rws_processing.run_daily_rws_from_gold('APPLY',p_batch,p_status);
END $$;
REVOKE ALL ON PROCEDURE rws_processing.run_expected_daily_rws_from_gold(timestamptz,uuid,text) FROM PUBLIC;
GRANT EXECUTE ON PROCEDURE rws_processing.run_expected_daily_rws_from_gold(timestamptz,uuid,text) TO rws_batch_runner;
RESET ROLE;
COMMIT;
