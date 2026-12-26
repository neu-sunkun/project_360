\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='15s';
SELECT pg_advisory_xact_lock(hashtextextended('rws-processing',0));
SET LOCAL ROLE inhousesystems_batch_role;
\ir prepare_gold_batch.sql

CREATE OR REPLACE PROCEDURE rws_processing.recover_missed(IN expected timestamptz, IN missed_at timestamptz, INOUT p_status text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog SET timezone='Asia/Singapore' AS $$
DECLARE current_gold record; missed record; settings rws_processing.settings;
  batch uuid; run_date date:=(clock_timestamp() AT TIME ZONE 'Asia/Singapore')::date; readiness jsonb;
BEGIN
  IF NOT pg_try_advisory_xact_lock(hashtextextended('rws-processing',0)) THEN p_status:='BUSY'; RETURN; END IF;
  SELECT * INTO STRICT settings FROM rws_processing.settings WHERE singleton;
  IF NOT settings.enabled THEN p_status:='DISABLED'; RETURN; END IF;
  SELECT * INTO STRICT current_gold FROM gold_delta.runs ORDER BY run_id DESC LIMIT 1;
  IF expected IS NULL OR missed_at IS NULL OR missed_at>clock_timestamp()
      OR expected IS DISTINCT FROM current_gold.source_completed_at OR settings.rule_version<>'subs8-v1' THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='A verified current Gold publication is required';
  END IF;
  SELECT * INTO missed FROM gold_delta.runs WHERE source_completed_at<=missed_at ORDER BY run_id DESC LIMIT 1;
  IF missed.subs8_lbusdt IS NULL OR missed.subs8_lbusdt>current_gold.subs8_lbusdt THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='Missed Gold publication is unavailable';
  END IF;
  readiness:=rws_processing.subs8_readiness(run_date,current_gold.subs8_lbusdt,current_gold.source_row_counts);
  IF readiness->>'readiness_issue' IS NOT NULL THEN p_status:='SOURCE_COVERAGE_UNVERIFIED'; RETURN; END IF;

  -- A bounded recovery batch must not advance the normal daily or outbound checkpoint.
  INSERT INTO rws_processing.batch_run(gold_run_id,source_completed_at,processing_date,rule_version,status,source_business_date)
  VALUES(current_gold.run_id,expected,run_date,'subs8-v1-recovery','CAPTURING',current_gold.subs8_lbusdt)
  RETURNING batch_id INTO batch;
  CALL rws_processing.prepare_gold_batch(batch,missed.subs8_lbusdt,missed_at);
  IF NOT EXISTS (SELECT FROM rws_processing.batch_event WHERE batch_id=batch) THEN
    DELETE FROM rws_processing.batch_run WHERE batch_id=batch;
    p_status:='ALREADY_PROCESSED'; RETURN;
  END IF;
  CALL rws_processing.apply_gold_batch(batch);
  UPDATE rws_processing.batch_run
  SET summary=summary||readiness||jsonb_build_object('missed_publication',missed.run_id,'missed_at',missed_at)
  WHERE batch_id=batch RETURNING status INTO p_status;
END $$;
REVOKE ALL ON PROCEDURE rws_processing.recover_missed(timestamptz,timestamptz,text) FROM PUBLIC;
GRANT EXECUTE ON PROCEDURE rws_processing.recover_missed(timestamptz,timestamptz,text) TO rws_batch_runner;
COMMIT;
