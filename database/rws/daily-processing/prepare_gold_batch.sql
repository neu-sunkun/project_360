CREATE OR REPLACE PROCEDURE rws_processing.prepare_gold_batch(p_batch uuid,p_through date,p_missed_at timestamptz)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  CALL rws_processing.capture_gold_events(p_batch);
  INSERT INTO rws_processing.batch_event(batch_id,event_key,observed_occurrences,previous_consumed)
  SELECT p_batch,e.event_key,e.observed_occurrences,e.consumed_occurrences
  FROM rws_processing.source_event e JOIN rws_processing.batch_run b ON b.batch_id=p_batch
  WHERE e.last_seen_run=b.gold_run_id AND e.observed_occurrences>e.consumed_occurrences
    AND (p_through IS NULL OR (
      e.source_date<=p_through AND NOT EXISTS (
        SELECT FROM rws_processing.source_event newer
        WHERE newer.account_number=e.account_number AND newer.source_date>p_through
          AND (newer.consumed_occurrences>0 OR newer.last_seen_run=b.gold_run_id)
      )
    ));
  IF EXISTS(SELECT FROM rws_processing.batch_event WHERE batch_id=p_batch) THEN
    CALL rws_processing.prepare_gold_reference(p_batch);
    CALL rws_processing.observe_accounts(p_batch);
    CALL rws_processing.validate_source_events(p_batch);
    CALL rws_processing.daily_close_accounts_from_gold(p_batch);
    CALL rws_processing.daily_update_accounts_from_gold(p_batch);
    CALL rws_processing.daily_block_accounts_from_gold(p_batch);
    CALL rws_processing.daily_insert_accounts_from_gold(p_batch);
  END IF;
  IF p_missed_at IS NOT NULL THEN
    INSERT INTO rws_processing.exception(batch_id,account_number,reason)
    SELECT p_batch,p.account_number,'RECOVERY_NEWER_RWS_CHANGE'
    FROM rws_processing.planned_change p
    WHERE p.batch_id=p_batch AND p.action<>'NOOP' AND (
      (p.before_values->>'updated_date')::timestamptz>p_missed_at
      OR (p.before_values->>'created_date')::timestamptz>p_missed_at
      OR EXISTS (SELECT FROM rws_processing.planned_change later
        JOIN rws_processing.batch_run b USING (batch_id)
        WHERE later.account_number=p.account_number AND later.action<>'NOOP'
          AND b.status IN ('APPLIED','WITH_EXCEPTIONS') AND b.reversed_at IS NULL AND b.applied_at>p_missed_at)
    ) ON CONFLICT DO NOTHING;
  END IF;
  -- Exceptions hold an entire target account. Valid independent accounts proceed.
  UPDATE rws_processing.planned_change p SET action='NOOP',after_values=before_values,reason='EXCEPTION'
    WHERE p.batch_id=p_batch AND rws_processing.has_exception(p_batch,p.account_number);
  UPDATE rws_processing.batch_event be SET status='EXCEPTION',reason='REVIEW_REQUIRED'
  FROM rws_processing.source_event s
  WHERE be.batch_id=p_batch AND be.event_key=s.event_key AND EXISTS(
    SELECT FROM rws_processing.exception e WHERE e.batch_id=p_batch
      AND (e.account_number=s.account_number OR e.event_key=be.event_key
        OR EXISTS(SELECT FROM rws_processing.gold_account_reference g
          WHERE g.batch_id=p_batch AND g.account_number=e.account_number
            AND g.candidate_path IS DISTINCT FROM 'DONOR_ONLY' AND be.event_key=ANY(g.seed_event_keys))));
  UPDATE rws_processing.batch_run b SET status='PREPARED',summary=jsonb_build_object(
    'source_events',(SELECT count(*) FROM rws_processing.batch_event WHERE batch_id=p_batch),
    'creates',(SELECT count(*) FROM rws_processing.planned_change WHERE batch_id=p_batch AND action='CREATE'),
    'updates',(SELECT count(*) FROM rws_processing.planned_change WHERE batch_id=p_batch AND action='UPDATE'),
    'deletes',(SELECT count(*) FROM rws_processing.planned_change WHERE batch_id=p_batch AND action='DELETE'),
    'excluded',(SELECT count(*) FROM rws_processing.batch_event WHERE batch_id=p_batch AND status='EXCLUDED'),
    'exceptions',(SELECT count(*) FROM rws_processing.exception WHERE batch_id=p_batch))
  WHERE b.batch_id=p_batch;
END $$;


CREATE OR REPLACE PROCEDURE rws_processing.prepare_gold_batch(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  CALL rws_processing.prepare_gold_batch(p_batch,NULL,NULL);
END $$;
