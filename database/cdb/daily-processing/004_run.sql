\ir process_account.sql

CREATE PROCEDURE cdb_daily.run_after_gold(IN p_expected_publication timestamptz, INOUT p_status text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE
  settings cdb_daily.control;
  latest cdb_daily.gold_runs;
  previous cdb_daily.gold_runs;
  current_batch cdb_daily.batch;
  item cdb_daily.work_item;
  previous_run bigint;
  last_business_day text;
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended('trop:cdb:daily',0));
  SELECT * INTO STRICT settings FROM cdb_daily.control WHERE singleton;
  IF NOT settings.enabled THEN p_status:='DISABLED'; RETURN; END IF;
  SELECT * INTO STRICT latest FROM cdb_daily.gold_runs ORDER BY run_id DESC LIMIT 1;
  IF p_expected_publication IS NULL OR p_expected_publication IS DISTINCT FROM latest.source_completed_at
     OR p_expected_publication IS DISTINCT FROM (SELECT completed_at FROM gold.source_publication WHERE source='gold')
     OR latest.projection_version<>2 OR latest.subs8_lbusdt IS NULL THEN
    RAISE EXCEPTION 'The expected complete GOLD publication is required';
  END IF;

  SELECT greatest(settings.start_after_run,max(gold_run_id)) INTO previous_run
  FROM cdb_daily.batch WHERE completed_at IS NOT NULL;
  IF latest.run_id<=previous_run THEN p_status:='ALREADY_PROCESSED'; RETURN; END IF;
  SELECT * INTO STRICT previous FROM cdb_daily.gold_runs WHERE run_id=previous_run;
  IF previous.subs8_lbusdt IS NULL OR previous.subs8_lbusdt>latest.subs8_lbusdt
     OR (latest.source_row_counts->>'subs8_datepf')::integer IS DISTINCT FROM 1
     OR NOT latest.source_row_counts ?& ARRAY['subs8_cliadd','subs8_clichg','subs8_clidel'] THEN
    RAISE EXCEPTION 'GOLD DATEPF or event publication is incomplete';
  END IF;
  -- There is no distinct per-feed source completion marker. A stale/empty
  -- feed is held conservatively until the operator can verify its coverage.
  last_business_day:=to_char(latest.subs8_lbusdt,'YYYYMMDD');
  IF latest.subs8_lbusdt>previous.subs8_lbusdt AND (
      NOT EXISTS(SELECT 1 FROM cdb_daily.cliadd WHERE dateup>=last_business_day)
      OR NOT EXISTS(SELECT 1 FROM cdb_daily.clichg WHERE dateup>=last_business_day)
      OR NOT EXISTS(SELECT 1 FROM cdb_daily.clidel WHERE dateup>=last_business_day)) THEN
    p_status:='SOURCE_COVERAGE_UNVERIFIED'; RETURN;
  END IF;

  INSERT INTO cdb_daily.batch(gold_run_id,publication,business_date,previous_run_id,previous_business_date)
  VALUES(latest.run_id,latest.source_completed_at,latest.subs8_lbusdt,previous.run_id,previous.subs8_lbusdt)
  RETURNING * INTO current_batch;
  CALL cdb_daily.capture_sources(current_batch);
  CALL cdb_daily.resolve_accounts(current_batch.gold_run_id);
  CALL cdb_daily.expand_related_accounts(current_batch.gold_run_id);
  CALL cdb_daily.resolve_accounts(current_batch.gold_run_id);

  SET CONSTRAINTS ALL IMMEDIATE;
  FOR item IN SELECT * FROM cdb_daily.work_item
    WHERE gold_run_id=current_batch.gold_run_id AND outcome IS NULL ORDER BY account_number
  LOOP
    BEGIN
      CALL cdb_daily.process_account(current_batch,item);
    EXCEPTION WHEN integrity_constraint_violation OR raise_exception THEN
      UPDATE cdb_daily.work_item SET outcome='HELD',hold_reason='CDB_INTEGRITY_'||SQLSTATE
      WHERE gold_run_id=current_batch.gold_run_id AND account_number=item.account_number;
    END;
  END LOOP;
  UPDATE cdb_daily.batch SET completed_at=clock_timestamp() WHERE gold_run_id=current_batch.gold_run_id;
  p_status:=CASE WHEN EXISTS(SELECT 1 FROM cdb_daily.work_item WHERE gold_run_id=current_batch.gold_run_id AND outcome='HELD')
                 THEN 'WITH_EXCEPTIONS' ELSE 'APPLIED' END;
END $$;
