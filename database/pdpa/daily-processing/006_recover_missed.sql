\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='15s';
SELECT pg_advisory_xact_lock(360,4);
SET LOCAL ROLE inhousesystems_batch_role;

CREATE OR REPLACE PROCEDURE pdpa_daily.recover_missed(IN expected timestamptz, IN missed_at timestamptz, INOUT p_status text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog SET timezone='Asia/Singapore' AS $$
DECLARE current_gold pdpa_daily.gold_runs; missed pdpa_daily.gold_runs; config pdpa_daily.control;
BEGIN
  IF missed_at IS NULL OR missed_at>clock_timestamp() THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='A valid missed run is required';
  END IF;
  IF NOT pg_try_advisory_xact_lock(360,4) THEN p_status:='BUSY'; RETURN; END IF;
  SELECT * INTO STRICT config FROM pdpa_daily.control WHERE singleton;
  IF NOT config.enabled THEN p_status:='DISABLED'; RETURN; END IF;
  current_gold:=pdpa_daily.publication(expected);
  SELECT * INTO missed FROM pdpa_daily.gold_runs WHERE source_completed_at<=missed_at ORDER BY run_id DESC LIMIT 1;
  IF missed.subs8_lbusdt IS NULL OR missed.subs8_lbusdt>current_gold.subs8_lbusdt THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='Missed Gold publication is unavailable';
  END IF;
  IF EXISTS (SELECT FROM pdpa_daily.batch WHERE gold_run_id=current_gold.run_id)
    OR (EXISTS (SELECT FROM pdpa_daily.batch WHERE gold_run_id>=missed.run_id AND completed_at IS NOT NULL)
        AND NOT EXISTS (SELECT FROM pdpa_daily.pending_deletes(config.start_after_business_date,missed.subs8_lbusdt))) THEN
    p_status:='ALREADY_PROCESSED'; RETURN;
  END IF;
  LOCK TABLE cars.pdpa_clients IN SHARE ROW EXCLUSIVE MODE;
  IF EXISTS (
    SELECT FROM pdpa_daily.pending_deletes(config.start_after_business_date,current_gold.subs8_lbusdt) e
    JOIN cars.pdpa_clients p ON pdpa_daily.account_number(p.clino)=e.account_number
    WHERE p.pdpa_updated_date::timestamptz>missed_at
  ) THEN p_status:='NEWER_CONSENT_REVIEW_REQUIRED'; RETURN; END IF;
  -- The normal procedure records only unconsumed events and commits the current checkpoint atomically.
  CALL pdpa_daily.run_after_cdb(expected,p_status);
END $$;
REVOKE ALL ON PROCEDURE pdpa_daily.recover_missed(timestamptz,timestamptz,text) FROM PUBLIC;
GRANT EXECUTE ON PROCEDURE pdpa_daily.recover_missed(timestamptz,timestamptz,text) TO pdpa_batch_runner;
COMMIT;
