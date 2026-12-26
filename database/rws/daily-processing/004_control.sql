\ir prepare_gold_batch.sql

CREATE PROCEDURE rws_processing.write_audit(p_operation uuid,p_audit uuid,p_action text,
  p_before jsonb,p_after jsonb,p_at timestamptz,p_size integer,p_actor text)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE changed jsonb; BEGIN
  SELECT jsonb_agg(k ORDER BY k) INTO changed FROM jsonb_object_keys(coalesce(p_after,p_before)) k
    WHERE p_before->k IS DISTINCT FROM p_after->k;
  INSERT INTO rws.rws_audit_log(audit_id,operation_id,action,acctno,nric,channel_type,occurred_at,
    actor_subject,actor_provider,actor_username,snapshot_version,before_values,after_values,changed_fields,operation_size)
  VALUES(p_audit::text,p_operation::text,p_action,coalesce(p_after,p_before)->>'acctno',
    coalesce(p_after,p_before)->>'nric',coalesce(p_after,p_before)->>'channel_type',p_at,
    'rws-daily-processing','system',p_actor,1,p_before,p_after,coalesce(changed,'[]')::text,p_size);
END $$;

CREATE PROCEDURE rws_processing.apply_gold_batch(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
#variable_conflict use_column
DECLARE b rws_processing.batch_run; p rws_processing.planned_change;
  lock_key text; n integer; total integer; current_image jsonb; final_image jsonb; at_time timestamptz;
BEGIN
  SELECT * INTO STRICT b FROM rws_processing.batch_run WHERE batch_id=p_batch FOR UPDATE;
  IF b.status IN ('APPLIED','WITH_EXCEPTIONS') THEN RETURN; END IF;
  IF b.status<>'PREPARED' THEN RAISE EXCEPTION 'Prepare the batch before applying'; END IF;
  IF b.processing_date<>(clock_timestamp() AT TIME ZONE 'Asia/Singapore')::date THEN
    RAISE EXCEPTION 'Processing date changed; prepare a new batch';
  END IF;
  IF b.gold_run_id IS DISTINCT FROM (SELECT max(run_id) FROM gold_delta.runs) THEN
    RAISE EXCEPTION 'Gold publication changed; prepare a new batch';
  END IF;
  IF EXISTS(SELECT FROM rws_processing.batch_event be JOIN rws_processing.source_event s USING(event_key)
    WHERE be.batch_id=p_batch AND s.consumed_occurrences<>be.previous_consumed) THEN
    RAISE EXCEPTION 'An event was consumed after planning';
  END IF;
  FOR lock_key IN SELECT DISTINCT k FROM (
    SELECT p.account_number k FROM rws_processing.planned_change p WHERE p.batch_id=p_batch AND p.reason<>'EXCEPTION'
    UNION ALL SELECT p.raw_account_number FROM rws_processing.planned_change p
      WHERE p.batch_id=p_batch AND p.reason<>'EXCEPTION' AND p.raw_account_number IS NOT NULL
  ) keys ORDER BY k LOOP
    PERFORM pg_advisory_xact_lock(hashtextextended('rws:'||lock_key,0));
  END LOOP;
  LOCK TABLE rws.rws_clients IN SHARE ROW EXCLUSIVE MODE;
  FOR p IN SELECT * FROM rws_processing.planned_change WHERE batch_id=p_batch AND reason<>'EXCEPTION' LOOP
    SELECT count(*)::integer,jsonb_agg(to_jsonb(r))->0 INTO n,current_image
      FROM rws.rws_clients r WHERE rws_processing.canonical_account_no(r.acctno)=p.account_number;
    IF n<>p.target_count OR current_image IS DISTINCT FROM p.before_values THEN
      RAISE EXCEPTION 'RWS target or acknowledgment donor changed; prepare again';
    END IF;
  END LOOP;
  IF EXISTS(SELECT FROM rws_processing.planned_change WHERE batch_id=p_batch AND action='CREATE')
    AND NOT EXISTS(SELECT FROM rws.channel_mapping WHERE channel_type='4') THEN
    RAISE EXCEPTION 'Channel 4 is not configured';
  END IF;
  SELECT count(*)::integer INTO total FROM rws_processing.planned_change WHERE batch_id=p_batch AND action<>'NOOP';
  at_time=clock_timestamp();
  FOR p IN SELECT * FROM rws_processing.planned_change WHERE batch_id=p_batch AND action<>'NOOP' ORDER BY account_number LOOP
    final_image=NULL;
    IF p.action='CREATE' THEN
      final_image=p.after_values||jsonb_build_object('created_date',at_time);
      INSERT INTO rws.rws_clients SELECT v.* FROM jsonb_populate_record(NULL::rws.rws_clients,final_image) v
        RETURNING to_jsonb(rws_clients) INTO final_image;
    ELSIF p.action='UPDATE' THEN
      UPDATE rws.rws_clients r SET nric=p.after_values->>'nric',
        block_ind=(p.after_values->>'block_ind')::boolean,
        block_date=(p.after_values->>'block_date')::date,block_remarks=p.after_values->>'block_remarks',
        updated_by='RWS Daily Refresh',updated_date=at_time
      WHERE r.acctno=p.raw_account_number AND to_jsonb(r)=p.before_values
      RETURNING to_jsonb(r) INTO final_image;
      IF NOT FOUND THEN RAISE EXCEPTION 'RWS update target changed'; END IF;
    ELSE
      DELETE FROM rws.rws_clients r WHERE r.acctno=p.raw_account_number AND to_jsonb(r)=p.before_values;
      IF NOT FOUND THEN RAISE EXCEPTION 'RWS closing target changed'; END IF;
    END IF;
    CALL rws_processing.write_audit(p_batch,p.audit_id,p.action,p.before_values,final_image,at_time,total,'RWS Daily Refresh');
    UPDATE rws_processing.planned_change SET after_values=final_image WHERE batch_id=p_batch AND account_number=p.account_number;
  END LOOP;
  UPDATE rws_processing.source_event s SET consumed_occurrences=greatest(s.consumed_occurrences,be.observed_occurrences)
    FROM rws_processing.batch_event be WHERE be.batch_id=p_batch AND be.event_key=s.event_key AND be.status<>'EXCEPTION';
  UPDATE rws_processing.batch_event SET status='CONSUMED' WHERE batch_id=p_batch AND status<>'EXCEPTION';
  UPDATE rws_processing.batch_run SET status=CASE WHEN EXISTS(
    SELECT FROM rws_processing.exception WHERE batch_id=p_batch) THEN 'WITH_EXCEPTIONS' ELSE 'APPLIED' END,
    applied_at=at_time WHERE batch_id=p_batch;
END $$;

CREATE PROCEDURE rws_processing.run_daily_rws_from_gold(
  IN p_mode text DEFAULT 'APPLY', INOUT p_batch uuid DEFAULT NULL, INOUT p_status text DEFAULT NULL)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE s rws_processing.settings; publication record; expected bigint; actual bigint; t text; failure text;
BEGIN
  IF p_mode NOT IN ('BASELINE','PREVIEW','APPLY') THEN RAISE EXCEPTION 'Use BASELINE, PREVIEW or APPLY'; END IF;
  IF NOT pg_try_advisory_xact_lock(hashtextextended('rws-processing',0)) THEN p_status='BUSY'; RETURN; END IF;
  SELECT * INTO STRICT s FROM rws_processing.settings WHERE singleton;
  IF p_mode='APPLY' AND NOT s.enabled THEN p_status='DISABLED'; RETURN; END IF;
  SELECT * INTO STRICT publication FROM gold_delta.runs ORDER BY run_id DESC LIMIT 1;
  IF p_batch IS NOT NULL THEN
    IF p_mode<>'APPLY' THEN RAISE EXCEPTION 'A supplied batch can only be applied'; END IF;
    CALL rws_processing.apply_gold_batch(p_batch);
    SELECT status INTO p_status FROM rws_processing.batch_run WHERE batch_id=p_batch;
    RETURN;
  END IF;
  IF EXISTS(SELECT FROM rws_processing.batch_run WHERE gold_run_id=publication.run_id
    AND status IN ('BASELINED','APPLIED','WITH_EXCEPTIONS')) THEN p_status='ALREADY_PROCESSED'; RETURN; END IF;
  IF p_mode='BASELINE' AND s.baseline_run_id IS NOT NULL THEN RAISE EXCEPTION 'Baseline already established'; END IF;
  IF s.baseline_run_id IS NULL AND p_mode='PREVIEW' THEN RAISE EXCEPTION 'Establish baseline first'; END IF;
  INSERT INTO rws_processing.batch_run(gold_run_id,source_completed_at,processing_date,rule_version,status)
    VALUES(publication.run_id,publication.source_completed_at,(clock_timestamp() AT TIME ZONE 'Asia/Singapore')::date,
      s.rule_version,'CAPTURING') RETURNING batch_id INTO p_batch;
  BEGIN
    FOREACH t IN ARRAY ARRAY['dim_account','dim_customer','dim_dealer','dim_account_marketinfo',
      'fact_client_add','fact_client_change','fact_client_delete'] LOOP
      expected=(publication.source_row_counts->>t)::bigint;
      EXECUTE format('SELECT count(*) FROM gold.%I',t) INTO actual;
      IF expected IS NULL OR expected<>actual OR (t LIKE 'dim_%' AND actual=0) THEN
        RAISE EXCEPTION 'Incomplete gold publication';
      END IF;
    END LOOP;
    IF s.baseline_run_id IS NULL THEN
      CALL rws_processing.capture_gold_events(p_batch);
      UPDATE rws_processing.source_event SET consumed_occurrences=greatest(consumed_occurrences,observed_occurrences)
        WHERE last_seen_run=publication.run_id;
      UPDATE rws_processing.settings SET baseline_run_id=publication.run_id,
        cutover_date=(clock_timestamp() AT TIME ZONE 'Asia/Singapore')::date WHERE singleton;
      UPDATE rws_processing.batch_run SET status='BASELINED',applied_at=clock_timestamp(),
        summary=jsonb_build_object('baseline_events',(SELECT count(*) FROM rws_processing.source_event)) WHERE batch_id=p_batch;
      p_status='BASELINED';
    ELSE
      CALL rws_processing.prepare_gold_batch(p_batch);
      IF p_mode='APPLY' THEN CALL rws_processing.apply_gold_batch(p_batch); END IF;
      SELECT status INTO p_status FROM rws_processing.batch_run WHERE batch_id=p_batch;
    END IF;
  EXCEPTION WHEN OTHERS THEN
    GET STACKED DIAGNOSTICS failure=RETURNED_SQLSTATE;
    UPDATE rws_processing.batch_run SET status='FAILED',error_code=failure WHERE batch_id=p_batch;
    p_status='FAILED';
    RAISE WARNING 'RWS batch % failed with SQLSTATE %; business changes rolled back',p_batch,failure;
  END;
END $$;

-- Administrator-only compensating rollback. Never remove original audit history.
CREATE PROCEDURE rws_processing.reverse_gold_batch(p_batch uuid,p_reason text)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
#variable_conflict use_column
DECLARE b rws_processing.batch_run; p rws_processing.planned_change; at_time timestamptz;
  n integer; image jsonb; lock_key text; operation uuid=gen_random_uuid(); total integer;
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended('rws-processing',0));
  IF (SELECT enabled FROM rws_processing.settings) THEN RAISE EXCEPTION 'Disable the scheduler before rollback'; END IF;
  IF nullif(btrim(p_reason),'') IS NULL THEN RAISE EXCEPTION 'Rollback reason required'; END IF;
  SELECT * INTO STRICT b FROM rws_processing.batch_run WHERE batch_id=p_batch FOR UPDATE;
  IF b.status='REVERSED' THEN RETURN; END IF;
  IF b.status NOT IN ('APPLIED','WITH_EXCEPTIONS') THEN RAISE EXCEPTION 'Only an applied batch can be reversed'; END IF;
  IF EXISTS(SELECT FROM rws_processing.batch_run WHERE status IN ('APPLIED','WITH_EXCEPTIONS') AND applied_at>b.applied_at) THEN
    RAISE EXCEPTION 'Reverse later applied batches first';
  END IF;
  FOR lock_key IN SELECT DISTINCT k FROM (
    SELECT account_number k FROM rws_processing.planned_change WHERE batch_id=p_batch AND action<>'NOOP'
    UNION ALL SELECT coalesce(before_values,after_values)->>'acctno' FROM rws_processing.planned_change
      WHERE batch_id=p_batch AND action<>'NOOP') q ORDER BY k LOOP
    PERFORM pg_advisory_xact_lock(hashtextextended('rws:'||lock_key,0));
  END LOOP;
  LOCK TABLE rws.rws_clients IN SHARE ROW EXCLUSIVE MODE;
  FOR p IN SELECT * FROM rws_processing.planned_change WHERE batch_id=p_batch AND action<>'NOOP' LOOP
    SELECT count(*)::integer,jsonb_agg(to_jsonb(r))->0 INTO n,image FROM rws.rws_clients r
      WHERE rws_processing.canonical_account_no(r.acctno)=p.account_number;
    IF (p.action='DELETE' AND n<>0) OR (p.action<>'DELETE' AND (n<>1 OR image IS DISTINCT FROM p.after_values)) THEN
      RAISE EXCEPTION 'A target changed after the batch; refusing to overwrite later changes';
    END IF;
  END LOOP;
  SELECT count(*)::integer INTO total FROM rws_processing.planned_change WHERE batch_id=p_batch AND action<>'NOOP';
  at_time=clock_timestamp();
  FOR p IN SELECT * FROM rws_processing.planned_change WHERE batch_id=p_batch AND action<>'NOOP' ORDER BY account_number LOOP
    IF p.action IN ('CREATE','UPDATE') THEN
      DELETE FROM rws.rws_clients r WHERE to_jsonb(r)=p.after_values;
      IF NOT FOUND THEN RAISE EXCEPTION 'Rollback target changed'; END IF;
    END IF;
    IF p.action IN ('UPDATE','DELETE') THEN
      INSERT INTO rws.rws_clients SELECT v.* FROM jsonb_populate_record(NULL::rws.rws_clients,p.before_values) v;
    END IF;
    CALL rws_processing.write_audit(operation,gen_random_uuid(),CASE p.action
      WHEN 'CREATE' THEN 'DELETE' WHEN 'DELETE' THEN 'CREATE' ELSE 'UPDATE' END,
      p.after_values,p.before_values,at_time,total,'RWS Daily Rollback');
  END LOOP;
  UPDATE rws_processing.source_event s SET consumed_occurrences=be.previous_consumed
    FROM rws_processing.batch_event be WHERE be.batch_id=p_batch AND be.event_key=s.event_key AND be.status='CONSUMED';
  UPDATE rws_processing.batch_run SET status='REVERSED',reversed_at=at_time,
    reversal_operation_id=operation,reversal_reason=p_reason WHERE batch_id=p_batch;
END $$;
