-- Upgrade after the GOLD SUBS8 mirror column changes and a successful publication with the new importer.
-- Starts held. Validate in PREVIEW before permitting any backlog writes.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
DO $$ BEGIN
  IF current_database() NOT IN ('inhousesystems','rws_processing_test') THEN
    RAISE EXCEPTION 'Run in inhousesystems or rws_processing_test';
  END IF;
END $$;
SELECT pg_advisory_xact_lock(hashtextextended('rws-processing',0));
DO $$ BEGIN
  IF (SELECT baseline_run_id FROM rws_processing.settings) IS NULL THEN
    RAISE EXCEPTION 'An explicit RWS cutover baseline is required';
  END IF;
  IF EXISTS (SELECT FROM rws_processing.batch_run
     WHERE rule_version<>'subs8-v1' AND status IN ('APPLIED','WITH_EXCEPTIONS','REVERSED')
       AND coalesce((summary->>'source_events')::bigint,0)>0) THEN
    RAISE EXCEPTION 'Reconcile post-cutover legacy event receipts before switching event keys';
  END IF;
END $$;
-- Local copies of Gold's SUBS8 mirrors, refreshed by the RWS Job before each batch (gold-refresh/gold-copies.cjs).
SET LOCAL ROLE inhousesystems_batch_role;
CREATE TABLE IF NOT EXISTS rws_processing.subs8_datepf(lbusdt date);
CREATE TABLE IF NOT EXISTS rws_processing.subs8_cliadd(
  clino numeric,dateup text,timeup text,catycd text,corpcd text,source_cfd boolean);
CREATE TABLE IF NOT EXISTS rws_processing.subs8_clichg(
  clino numeric,dateup text,timeup text,chgcde text,recno numeric,oldfda text,newfda text,chgdes text,clinm1 text);
CREATE TABLE IF NOT EXISTS rws_processing.subs8_clidel(clino numeric,dateup text,timeup text);
RESET ROLE;
ALTER TABLE rws_processing.batch_run ADD COLUMN IF NOT EXISTS source_business_date date;

SET LOCAL ROLE inhousesystems_batch_role;
CREATE TABLE IF NOT EXISTS rws_processing.source_calendar_override (
  processing_date date PRIMARY KEY,
  expected_business_date date NOT NULL CHECK(expected_business_date < processing_date),
  reason text NOT NULL CHECK(btrim(reason)<>'')
);
CREATE TABLE IF NOT EXISTS rws_processing.source_empty_confirmation (
  business_date date NOT NULL,
  feed text NOT NULL CHECK(feed IN ('subs8_cliadd','subs8_clichg','subs8_clidel')),
  evidence text NOT NULL CHECK(btrim(evidence)<>''),
  confirmed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  PRIMARY KEY(business_date,feed)
);
CREATE OR REPLACE VIEW rws_processing.daily_status AS
SELECT b.batch_id,b.gold_run_id,b.source_completed_at,b.processing_date,b.rule_version,b.status,b.started_at,
 b.applied_at,b.summary,b.error_code,b.reversed_at,b.reversal_operation_id,b.reversal_reason,
 (SELECT count(*) FROM rws_processing.exception e WHERE e.batch_id=b.batch_id) AS exception_count,
 b.source_business_date
FROM rws_processing.batch_run b;

CREATE OR REPLACE FUNCTION rws_processing.subs8_time(value text) RETURNS text
LANGUAGE sql IMMUTABLE SET search_path=pg_catalog AS $$
  SELECT CASE WHEN digits ~ '^(0[0-9]|1[0-9]|2[0-3])[0-5][0-9][0-5][0-9]$' THEN digits END
  FROM (SELECT CASE
    WHEN btrim(value) ~ '^[0-9]{1,6}$' THEN lpad(btrim(value),6,'0')
    WHEN btrim(value) ~ '^[0-9]{1,2}:[0-9]{2}:[0-9]{2}$' THEN lpad(replace(btrim(value),':',''),6,'0')
  END AS digits) normalized
$$;

CREATE OR REPLACE FUNCTION rws_processing.subs8_readiness(
  run_date date, actual_date date, metadata jsonb) RETURNS jsonb
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE expected_date date; feed_name text; total bigint; day_count bigint; marker_count bigint;
  marker_date date; observed jsonb='{}'; issue text; table_name text;
BEGIN
  SELECT expected_business_date INTO expected_date
  FROM rws_processing.source_calendar_override WHERE processing_date=run_date;
  IF expected_date IS NULL THEN
    expected_date=run_date-1;
    WHILE extract(isodow FROM expected_date)>5 LOOP expected_date=expected_date-1; END LOOP;
  END IF;
  SELECT count(*),min(lbusdt) INTO marker_count,marker_date FROM rws_processing.subs8_datepf;
  IF actual_date IS DISTINCT FROM expected_date OR marker_date IS DISTINCT FROM actual_date
     OR marker_count<>1 OR metadata->>'subs8_datepf' IS DISTINCT FROM '1' THEN
    issue='SOURCE_BUSINESS_DATE_MISMATCH';
  ELSIF metadata->>'rws_subs8_contract' IS DISTINCT FROM '1' THEN
    issue='SUBS8_CHANGE_CONTRACT_MISSING';
  ELSE
    FOREACH feed_name IN ARRAY ARRAY['subs8_cliadd','subs8_clichg','subs8_clidel'] LOOP
      EXECUTE format('SELECT count(*), count(*) FILTER (WHERE btrim(dateup)=$1) FROM rws_processing.%I',feed_name)
        INTO total,day_count USING to_char(actual_date,'YYYYMMDD');
      observed=observed||jsonb_build_object(feed_name,day_count);
      IF total IS DISTINCT FROM (metadata->>feed_name)::bigint
         OR day_count IS DISTINCT FROM (metadata->>('rws_'||feed_name||'_day_rows'))::bigint THEN
        issue=coalesce(issue,'SUBS8_FEED_COUNT_MISMATCH:'||feed_name);
      ELSIF day_count=0 AND NOT EXISTS (SELECT FROM rws_processing.source_empty_confirmation
        WHERE business_date=actual_date AND feed=feed_name) THEN
        issue=coalesce(issue,'SUBS8_EMPTY_FEED_UNCONFIRMED:'||feed_name);
      END IF;
    END LOOP;
    FOREACH table_name IN ARRAY ARRAY['dim_account','dim_customer','dim_dealer','dim_account_marketinfo'] LOOP
      EXECUTE format('SELECT count(*) FROM gold.%I',table_name) INTO total;
      IF total=0 OR total IS DISTINCT FROM (metadata->>table_name)::bigint THEN
        issue=coalesce(issue,'GOLD_REFERENCE_COUNT_MISMATCH:'||table_name);
      END IF;
    END LOOP;
  END IF;
  RETURN jsonb_build_object('expected_business_date',expected_date,'source_business_date',actual_date,
    'feed_day_rows',observed,'readiness_issue',issue);
END $$;

CREATE OR REPLACE PROCEDURE rws_processing.capture_gold_events(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE source_run bigint; through_date date; start_date date;
BEGIN
  SELECT gold_run_id,source_business_date INTO STRICT source_run,through_date
  FROM rws_processing.batch_run WHERE batch_id=p_batch;
  SELECT cutover_date INTO STRICT start_date FROM rws_processing.settings;
  IF start_date IS NULL OR through_date IS NULL THEN RAISE EXCEPTION 'SUBS8 event window is required'; END IF;
  WITH raw AS (
    SELECT 'ADD' feed,clino,dateup,timeup,NULL::text recno,
      jsonb_build_object('catycd',btrim(catycd),'corpcd',btrim(corpcd),
        'clinm1',CASE WHEN source_cfd THEN 'CFD' END) payload
    FROM rws_processing.subs8_cliadd WHERE btrim(dateup) BETWEEN to_char(start_date,'YYYYMMDD') AND to_char(through_date,'YYYYMMDD')
    UNION ALL
    SELECT 'CHANGE',clino,dateup,timeup,recno::text,jsonb_build_object('chgcde',btrim(chgcde),'chgdes',btrim(chgdes),
      'oldfda',btrim(oldfda),'newfda',btrim(newfda),'clinm1',btrim(clinm1))
    FROM rws_processing.subs8_clichg WHERE btrim(dateup) BETWEEN to_char(start_date,'YYYYMMDD') AND to_char(through_date,'YYYYMMDD')
    UNION ALL
    SELECT 'DELETE',clino,dateup,timeup,NULL::text,'{}'::jsonb
    FROM rws_processing.subs8_clidel WHERE btrim(dateup) BETWEEN to_char(start_date,'YYYYMMDD') AND to_char(through_date,'YYYYMMDD')
  ), normalized AS (
    SELECT feed,coalesce(rws_processing.canonical_account_no(clino::text),'') account_number,
      btrim(dateup) date_key,rws_processing.parse_source_date(btrim(dateup)) source_date,
      rws_processing.subs8_time(timeup) source_time,
      coalesce(rws_processing.subs8_time(timeup),nullif(btrim(timeup),'')) time_key,
      recno,payload FROM raw
  ), keyed AS (
    SELECT 'SUBS8:'||feed||':'||encode(sha256(convert_to(
      jsonb_build_array(account_number,date_key,time_key,recno,payload)::text,'UTF8')),'hex') event_key,
      feed,account_number,source_date,source_time,recno,payload FROM normalized
  )
  INSERT INTO rws_processing.source_event(event_key,feed,account_number,source_date,source_time,
     source_id,payload,observed_occurrences,first_seen_run,last_seen_run)
  SELECT event_key,feed,account_number,source_date,source_time,recno,payload,count(*),source_run,source_run
  FROM keyed GROUP BY event_key,feed,account_number,source_date,source_time,recno,payload
  ON CONFLICT(event_key) DO UPDATE SET observed_occurrences=excluded.observed_occurrences,last_seen_run=excluded.last_seen_run;
END $$;

CREATE OR REPLACE PROCEDURE rws_processing.run_daily_rws_from_gold(
  IN p_mode text DEFAULT 'APPLY', INOUT p_batch uuid DEFAULT NULL, INOUT p_status text DEFAULT NULL)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE s rws_processing.settings; publication record; readiness_details jsonb; failure text; run_date date;
BEGIN
  IF p_mode IS NULL OR p_mode NOT IN ('PREVIEW','APPLY') THEN RAISE EXCEPTION 'Use PREVIEW or APPLY for SUBS8'; END IF;
  IF NOT pg_try_advisory_xact_lock(hashtextextended('rws-processing',0)) THEN p_status='BUSY'; RETURN; END IF;
  SELECT * INTO STRICT s FROM rws_processing.settings WHERE singleton;
  IF p_mode='APPLY' AND NOT s.enabled THEN p_status='DISABLED'; RETURN; END IF;
  SELECT * INTO STRICT publication FROM gold_delta.runs ORDER BY run_id DESC LIMIT 1;
  run_date=CASE WHEN p_mode='PREVIEW' THEN publication.business_date ELSE (clock_timestamp() AT TIME ZONE 'Asia/Singapore')::date END;
  IF p_batch IS NOT NULL AND (p_mode<>'APPLY' OR NOT EXISTS (
    SELECT FROM rws_processing.batch_run WHERE batch_id=p_batch AND rule_version=s.rule_version
      AND gold_run_id=publication.run_id AND processing_date=run_date)) THEN
    RAISE EXCEPTION 'Prepare the current SUBS8 publication before applying a batch';
  END IF;
  IF p_mode='APPLY' AND EXISTS (
    SELECT FROM rws_processing.batch_run WHERE gold_run_id=publication.run_id AND rule_version=s.rule_version
      AND status IN ('APPLIED','WITH_EXCEPTIONS')) THEN p_status='ALREADY_PROCESSED'; RETURN; END IF;
  IF p_batch IS NULL THEN
    INSERT INTO rws_processing.batch_run(gold_run_id,source_completed_at,processing_date,rule_version,status,source_business_date)
      VALUES(publication.run_id,publication.source_completed_at,run_date,s.rule_version,'CAPTURING',publication.subs8_lbusdt)
      RETURNING batch_id INTO p_batch;
  END IF;
  BEGIN
    readiness_details=rws_processing.subs8_readiness(run_date,publication.subs8_lbusdt,publication.source_row_counts);
    IF readiness_details->>'readiness_issue' IS NOT NULL THEN
      UPDATE rws_processing.batch_run SET status='FAILED',summary=summary||readiness_details,error_code='55000' WHERE batch_id=p_batch;
      p_status='FAILED';
      RAISE WARNING 'RWS source not ready: %',readiness_details->>'readiness_issue';
      RETURN;
    END IF;
    IF (SELECT status FROM rws_processing.batch_run WHERE batch_id=p_batch)='CAPTURING' THEN
      CALL rws_processing.prepare_gold_batch(p_batch);
    END IF;
    IF p_mode='APPLY' THEN CALL rws_processing.apply_gold_batch(p_batch); END IF;
    UPDATE rws_processing.batch_run SET summary=summary||readiness_details WHERE batch_id=p_batch RETURNING status INTO p_status;
  EXCEPTION WHEN OTHERS THEN
    GET STACKED DIAGNOSTICS failure=RETURNED_SQLSTATE;
    UPDATE rws_processing.batch_run SET status='FAILED',error_code=failure,
      summary=summary||coalesce(readiness_details,'{}') WHERE batch_id=p_batch;
    p_status='FAILED';
    RAISE WARNING 'RWS batch % failed with SQLSTATE %; business changes rolled back',p_batch,failure;
  END;
END $$;
REVOKE ALL ON FUNCTION rws_processing.subs8_time(text),
  rws_processing.subs8_readiness(date,date,jsonb) FROM PUBLIC;
UPDATE rws_processing.settings SET enabled=false,rule_version='subs8-v1' WHERE singleton;
RESET ROLE;
COMMIT;
