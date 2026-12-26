CREATE FUNCTION rws_processing.find_ack(p_batch uuid,p_holders text[],p_joint boolean,
  p_latest boolean DEFAULT false,p_working boolean DEFAULT false) RETURNS jsonb
LANGUAGE sql STABLE SET search_path=pg_catalog AS $$
  WITH donors AS (
    SELECT p.account_number,
      CASE WHEN p_working THEN p.after_values ELSE p.before_values END snapshot
    FROM rws_processing.gold_account_reference g
    JOIN rws_processing.planned_change p USING(batch_id,account_number)
    WHERE g.batch_id=p_batch AND g.is_joint=p_joint AND p.target_count<=1
      AND cardinality(g.holder_keys)=CASE WHEN p_joint THEN 2 ELSE 1 END
      AND CASE WHEN p_joint THEN g.holder_keys=p_holders ELSE g.holder_keys && p_holders END
      AND NOT rws_processing.has_exception(p_batch,p.account_number)
  ), valid AS (
    SELECT d.*, (d.snapshot->>'rws_date')::date ack_date FROM donors d
    JOIN rws_processing.gold_account_reference g ON g.batch_id=p_batch AND g.account_number=d.account_number
    JOIN rws_processing.batch_run b ON b.batch_id=p_batch
    WHERE d.snapshot IS NOT NULL AND (d.snapshot->>'rws_date')::date>date '1900-01-01'
      AND (d.snapshot->>'rws_date')::date<=b.processing_date
      AND upper(btrim(d.snapshot->>'nric'))=upper(btrim(g.nric))
  ), chosen AS (SELECT CASE WHEN p_latest THEN max(ack_date) ELSE min(ack_date) END ack_date FROM valid)
  SELECT CASE WHEN c.ack_date IS NOT NULL THEN jsonb_build_object('rws_date',c.ack_date,
    'strategy',CASE WHEN p_latest THEN 'INHERITED_LATEST' ELSE 'INHERITED_EARLIEST' END,
    'donors',(SELECT jsonb_agg(jsonb_build_object('account_number',v.account_number,'snapshot',v.snapshot)
      ORDER BY v.account_number) FROM valid v WHERE v.ack_date=c.ack_date)) END FROM chosen c
$$;

CREATE PROCEDURE rws_processing.plan_gold_creation(p_batch uuid,p_account text,p_ack jsonb)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  UPDATE rws_processing.planned_change p SET action='CREATE',reason='GOLD_ONBOARDING',
    acknowledgment_evidence=p_ack,
    after_values=jsonb_build_object('acctno',g.account_number,'nric',g.nric,
      'rws_date',p_ack->'rws_date','channel_type','4','block_ind',false,
      'block_date',NULL,'block_remarks',NULL,'remarks',NULL,
      'created_by','RWS Daily Refresh','created_date',b.started_at,'updated_by',NULL,'updated_date',NULL)
  FROM rws_processing.gold_account_reference g JOIN rws_processing.batch_run b USING(batch_id)
  WHERE p.batch_id=p_batch AND p.account_number=p_account
    AND g.batch_id=p.batch_id AND g.account_number=p.account_number
    AND p.target_count=0 AND p.action='NOOP' AND g.eligible
    AND cardinality(g.holder_keys)=CASE WHEN g.is_joint THEN 2 ELSE 1 END
    AND rws_processing.usable_id(g.nric) AND NOT rws_processing.has_exception(p_batch,p_account);
  UPDATE rws_processing.gold_account_reference SET proposed_ack_date=(p_ack->>'rws_date')::date,
    acknowledgment_evidence=p_ack WHERE batch_id=p_batch AND account_number=p_account;
END $$;

CREATE PROCEDURE rws_processing.daily_close_accounts_from_gold(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  UPDATE rws_processing.planned_change p SET action=CASE WHEN p.before_values IS NULL THEN 'NOOP' ELSE 'DELETE' END,
    after_values=NULL,reason=CASE WHEN p.before_values IS NULL THEN 'ACCOUNT_ALREADY_ABSENT' ELSE 'ACCOUNT_CLOSED' END
  WHERE p.batch_id=p_batch AND NOT rws_processing.has_exception(p_batch,p.account_number)
    AND EXISTS(SELECT FROM rws_processing.batch_event be JOIN rws_processing.source_event e USING(event_key)
      WHERE be.batch_id=p_batch AND be.status='PENDING' AND e.feed='DELETE' AND e.account_number=p.account_number);
END $$;

CREATE PROCEDURE rws_processing.daily_update_accounts_from_gold(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
#variable_conflict use_column
DECLARE p record; e record; g rws_processing.gold_account_reference; latest_date date; n integer; bad_order boolean;
BEGIN
  FOR p IN SELECT x.* FROM rws_processing.planned_change x WHERE x.batch_id=p_batch
    AND x.before_values IS NOT NULL AND x.action<>'DELETE'
    AND NOT rws_processing.has_exception(p_batch,x.account_number)
  LOOP
    SELECT * INTO g FROM rws_processing.gold_account_reference WHERE batch_id=p_batch AND account_number=p.account_number;
    -- Code 15 is identity-related only for a verified special-account path.
    SELECT max(s.source_date) INTO latest_date FROM rws_processing.batch_event be
    JOIN rws_processing.source_event s USING(event_key)
    WHERE be.batch_id=p_batch AND be.status='PENDING' AND s.account_number=p.account_number AND s.feed='CHANGE'
      AND ((s.payload->>'chgcde'='01' AND btrim(s.payload->>'chgdes')='NRIC NO.')
        OR (s.payload->>'chgcde'='15' AND btrim(s.payload->>'chgdes')='ER ADDRESS 3'
          AND (g.special_identity_link OR s.payload->>'clinm1' ILIKE '%SBL%'
            OR left(s.payload->>'clinm1',1) IN ('*','#'))));
    IF latest_date IS NULL THEN CONTINUE; END IF;
    SELECT count(DISTINCT s.payload->>'newfda'),
      coalesce(bool_or(coalesce(s.source_time,'') !~ '^[0-9]{6}$'),false)
    INTO n,bad_order FROM rws_processing.batch_event be JOIN rws_processing.source_event s USING(event_key)
    WHERE be.batch_id=p_batch AND be.status='PENDING' AND s.account_number=p.account_number
      AND s.feed='CHANGE' AND s.source_date=latest_date
      AND ((s.payload->>'chgcde'='01' AND btrim(s.payload->>'chgdes')='NRIC NO.')
        OR (s.payload->>'chgcde'='15' AND btrim(s.payload->>'chgdes')='ER ADDRESS 3'
          AND (g.special_identity_link OR s.payload->>'clinm1' ILIKE '%SBL%'
            OR left(s.payload->>'clinm1',1) IN ('*','#'))));
    IF n>1 AND (bad_order OR EXISTS(
      SELECT FROM rws_processing.batch_event be JOIN rws_processing.source_event s USING(event_key)
      WHERE be.batch_id=p_batch AND s.account_number=p.account_number AND s.source_date=latest_date
        AND s.feed='CHANGE' AND ((s.payload->>'chgcde'='01' AND btrim(s.payload->>'chgdes')='NRIC NO.')
          OR (s.payload->>'chgcde'='15' AND btrim(s.payload->>'chgdes')='ER ADDRESS 3'
            AND (g.special_identity_link OR s.payload->>'clinm1' ILIKE '%SBL%'
              OR left(s.payload->>'clinm1',1) IN ('*','#'))))
      GROUP BY s.source_time HAVING count(DISTINCT s.payload->>'newfda')>1)) THEN
      INSERT INTO rws_processing.exception(batch_id,account_number,reason)
      VALUES(p_batch,p.account_number,'AMBIGUOUS_IDENTITY_EVENT_ORDER') ON CONFLICT DO NOTHING;
      CONTINUE;
    END IF;
    SELECT s.* INTO e FROM rws_processing.batch_event be JOIN rws_processing.source_event s USING(event_key)
    WHERE be.batch_id=p_batch AND be.status='PENDING' AND s.account_number=p.account_number AND s.feed='CHANGE'
      AND ((s.payload->>'chgcde'='01' AND btrim(s.payload->>'chgdes')='NRIC NO.')
        OR (s.payload->>'chgcde'='15' AND btrim(s.payload->>'chgdes')='ER ADDRESS 3'
          AND (g.special_identity_link OR s.payload->>'clinm1' ILIKE '%SBL%'
            OR left(s.payload->>'clinm1',1) IN ('*','#'))))
    ORDER BY s.source_date DESC,s.source_time DESC NULLS LAST,s.event_key LIMIT 1;
    IF g.account_number IS NULL OR NOT rws_processing.usable_id(g.nric)
      OR NOT rws_processing.usable_id(e.payload->>'newfda')
      OR upper(btrim(e.payload->>'newfda')) IS DISTINCT FROM upper(btrim(g.nric)) THEN
      INSERT INTO rws_processing.exception(batch_id,account_number,reason)
      VALUES(p_batch,p.account_number,'SOURCE_IDENTITY_DISAGREES_WITH_GOLD') ON CONFLICT DO NOTHING;
      CONTINUE;
    END IF;
    UPDATE rws_processing.planned_change SET action='UPDATE',reason='SOURCE_IDENTITY_CHANGE',
      after_values=jsonb_set(after_values,'{nric}',to_jsonb(g.nric))
    WHERE batch_id=p_batch AND account_number=p.account_number AND after_values->>'nric' IS DISTINCT FROM g.nric;
  END LOOP;
END $$;

CREATE PROCEDURE rws_processing.daily_block_accounts_from_gold(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
#variable_conflict use_column
DECLARE p record; g rws_processing.gold_account_reference; codes text[]; why text; run_date date;
BEGIN
  SELECT processing_date INTO run_date FROM rws_processing.batch_run WHERE batch_id=p_batch;
  FOR p IN SELECT * FROM rws_processing.planned_change x WHERE x.batch_id=p_batch
    AND x.before_values IS NOT NULL AND x.action<>'DELETE' AND x.after_values->>'rws_date' IS NULL
    AND NOT coalesce((x.after_values->>'block_ind')::boolean,false)
    AND NOT rws_processing.has_exception(p_batch,x.account_number)
  LOOP
    SELECT array_agg(DISTINCT s.payload->>'chgcde') INTO codes
    FROM rws_processing.batch_event be JOIN rws_processing.source_event s USING(event_key)
    WHERE be.batch_id=p_batch AND be.status='PENDING' AND s.account_number=p.account_number AND s.feed='CHANGE'
      AND ((s.payload->>'chgcde' IN ('05','06') AND s.payload->>'newfda'='1')
        OR (s.payload->>'chgcde'='34' AND s.payload->>'newfda'='Y'));
    IF codes IS NULL THEN CONTINUE; END IF;
    SELECT * INTO g FROM rws_processing.gold_account_reference WHERE batch_id=p_batch AND account_number=p.account_number;
    IF g.account_number IS NULL
      OR ('06'=ANY(codes) AND (g.is_pr IS NULL OR g.is_singapore_resident IS NULL))
      OR ('34'=ANY(codes) AND (g.is_singapore_national IS NULL OR g.is_singapore_resident IS NULL))
      OR ('05'=ANY(codes) AND (g.is_singapore_national IS NULL OR g.is_pr IS NULL)) THEN
      INSERT INTO rws_processing.exception(batch_id,account_number,reason)
      VALUES(p_batch,p.account_number,'DEMOGRAPHIC_MAPPING_REQUIRED') ON CONFLICT DO NOTHING;
      CONTINUE;
    END IF;
    why=NULL;
    IF '06'=ANY(codes) AND g.is_pr IS FALSE AND g.is_singapore_resident IS FALSE THEN why='NATIONALITY'; END IF;
    IF '34'=ANY(codes) AND g.is_singapore_national IS FALSE AND g.is_singapore_resident IS FALSE THEN why='PR'; END IF;
    IF '05'=ANY(codes) AND g.is_singapore_national IS FALSE AND g.is_pr IS FALSE THEN why='RESIDENCE'; END IF;
    IF why IS NOT NULL THEN
      UPDATE rws_processing.planned_change SET action='UPDATE',reason=CASE WHEN action='UPDATE'
        THEN reason||'+DEMOGRAPHIC_BLOCK' ELSE 'DEMOGRAPHIC_BLOCK' END,
        after_values=after_values||jsonb_build_object('block_ind',true,'block_date',run_date,
          'block_remarks','Automatic RWS block: '||why||' change without acknowledgment')
      WHERE batch_id=p_batch AND account_number=p.account_number;
    END IF;
  END LOOP;
END $$;

CREATE PROCEDURE rws_processing.daily_insert_accounts_from_gold(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
#variable_conflict use_column
DECLARE g record; related record; ack jsonb; fallback jsonb; run_date date;
BEGIN
  SELECT processing_date INTO run_date FROM rws_processing.batch_run WHERE batch_id=p_batch;
  fallback=jsonb_build_object('rws_date',run_date,'strategy','PROCESSING_DATE_FALLBACK','donors','[]'::jsonb);
  -- 1. Seed both legacy individual/corporate and joint paths from this batch.
  WITH seeds AS (
    SELECT s.account_number,array_agg(s.event_key) keys FROM rws_processing.batch_event be
    JOIN rws_processing.source_event s USING(event_key)
    WHERE be.batch_id=p_batch AND be.status='PENDING' AND s.feed='ADD'
      AND NOT rws_processing.has_exception(p_batch,s.account_number) GROUP BY s.account_number
  ) UPDATE rws_processing.gold_account_reference r
    SET candidate_path=CASE WHEN r.is_joint THEN 'JOINT_SEED' ELSE 'INDIVIDUAL_SEED' END,seed_event_keys=s.keys
    FROM seeds s WHERE r.batch_id=p_batch AND r.account_number=s.account_number AND r.eligible;
  -- 2. Include older, missing individual/corporate accounts for the same identity.
  WITH expanded AS (
    SELECT t.account_number,array_agg(DISTINCT k) keys
    FROM rws_processing.gold_account_reference s JOIN rws_processing.gold_account_reference t
      ON t.batch_id=s.batch_id AND t.holder_keys && s.holder_keys
    CROSS JOIN LATERAL unnest(s.seed_event_keys) k
    WHERE s.batch_id=p_batch AND s.candidate_path='INDIVIDUAL_SEED' AND t.eligible AND t.is_joint IS FALSE
    GROUP BY t.account_number
  ) UPDATE rws_processing.gold_account_reference t SET candidate_path=coalesce(t.candidate_path,'INDIVIDUAL_RELATED'),
    seed_event_keys=ARRAY(SELECT DISTINCT x FROM unnest(t.seed_event_keys||e.keys) x)
    FROM expanded e WHERE t.batch_id=p_batch AND t.account_number=e.account_number;
  -- 3. Include joint accounts found by individual seeds, and accounts with the
  -- same full holder set as a direct joint seed. Do not recurse indefinitely.
  WITH expanded AS (
    SELECT t.account_number,array_agg(DISTINCT k) keys,
      bool_or(s.candidate_path='JOINT_SEED') direct
    FROM rws_processing.gold_account_reference s JOIN rws_processing.gold_account_reference t ON t.batch_id=s.batch_id
      AND ((s.candidate_path='INDIVIDUAL_SEED' AND t.holder_keys && s.holder_keys)
        OR (s.candidate_path='JOINT_SEED' AND t.holder_keys=s.holder_keys))
    CROSS JOIN LATERAL unnest(s.seed_event_keys) k
    WHERE s.batch_id=p_batch AND t.eligible AND t.is_joint IS TRUE AND cardinality(t.holder_keys)=2
    GROUP BY t.account_number
  ) UPDATE rws_processing.gold_account_reference t SET candidate_path=coalesce(t.candidate_path,
      CASE WHEN e.direct THEN 'JOINT_DIRECT_RELATED' ELSE 'JOINT_RELATED' END),
    seed_event_keys=ARRAY(SELECT DISTINCT x FROM unnest(t.seed_event_keys||e.keys) x)
    FROM expanded e WHERE t.batch_id=p_batch AND t.account_number=e.account_number;
  -- Direct joint seeds also create missing individual holder accounts, using
  -- that joint path's acknowledgment date (the second indirect legacy helper).
  WITH expanded AS (
    SELECT t.account_number,array_agg(DISTINCT k) keys
    FROM rws_processing.gold_account_reference s JOIN rws_processing.gold_account_reference t
      ON t.batch_id=s.batch_id AND t.holder_keys && s.holder_keys
    CROSS JOIN LATERAL unnest(s.seed_event_keys) k
    WHERE s.batch_id=p_batch AND s.candidate_path IN ('JOINT_SEED','JOINT_DIRECT_RELATED')
      AND t.eligible AND t.is_joint IS FALSE GROUP BY t.account_number
  ) UPDATE rws_processing.gold_account_reference t SET candidate_path=coalesce(t.candidate_path,'JOINT_HOLDER_RELATED'),
    seed_event_keys=ARRAY(SELECT DISTINCT x FROM unnest(t.seed_event_keys||e.keys) x)
    FROM expanded e WHERE t.batch_id=p_batch AND t.account_number=e.account_number;
  -- Capture donor accounts as well as targets, so manual changes invalidate the plan.
  UPDATE rws_processing.gold_account_reference t SET candidate_path='DONOR_ONLY'
  WHERE t.batch_id=p_batch AND t.candidate_path IS NULL AND EXISTS(
    SELECT FROM rws_processing.gold_account_reference s WHERE s.batch_id=p_batch
      AND s.candidate_path IN ('INDIVIDUAL_SEED','JOINT_SEED','INDIVIDUAL_RELATED','JOINT_DIRECT_RELATED','JOINT_RELATED','JOINT_HOLDER_RELATED')
      AND s.holder_keys && t.holder_keys);
  CALL rws_processing.observe_accounts(p_batch);
  INSERT INTO rws_processing.exception(batch_id,account_number,event_key,reason)
    SELECT p_batch,g.account_number,k,'UNUSABLE_RELATED_IDENTITY'
    FROM rws_processing.gold_account_reference g CROSS JOIN LATERAL unnest(g.seed_event_keys) k
    WHERE g.batch_id=p_batch AND g.candidate_path<>'DONOR_ONLY' AND g.eligible
      AND (NOT rws_processing.usable_id(g.nric)
        OR cardinality(g.holder_keys)<>CASE WHEN g.is_joint THEN 2 ELSE 1 END) ON CONFLICT DO NOTHING;
  -- 4. Individual/corporate dates: earliest existing evidence, otherwise today.
  FOR g IN SELECT * FROM rws_processing.gold_account_reference WHERE batch_id=p_batch
    AND candidate_path IN ('INDIVIDUAL_SEED','INDIVIDUAL_RELATED') ORDER BY account_number
  LOOP
    ack=coalesce(rws_processing.find_ack(p_batch,g.holder_keys,false),fallback);
    CALL rws_processing.plan_gold_creation(p_batch,g.account_number,ack);
  END LOOP;
  -- 5. Direct joint path: inherit same-holder joint evidence or use today's
  -- processing date; propagate that date to missing individual holder accounts.
  FOR g IN SELECT * FROM rws_processing.gold_account_reference WHERE batch_id=p_batch
    AND candidate_path IN ('JOINT_SEED','JOINT_DIRECT_RELATED') ORDER BY account_number
  LOOP
    IF rws_processing.has_exception(p_batch,g.account_number) THEN CONTINUE; END IF;
    ack=coalesce(rws_processing.find_ack(p_batch,g.holder_keys,true),fallback);
    CALL rws_processing.plan_gold_creation(p_batch,g.account_number,ack);
    FOR related IN SELECT * FROM rws_processing.gold_account_reference WHERE batch_id=p_batch
      AND is_joint IS FALSE AND eligible AND holder_keys && g.holder_keys ORDER BY account_number
    LOOP
      CALL rws_processing.plan_gold_creation(p_batch,related.account_number,ack);
    END LOOP;
  END LOOP;
  -- 6. Joint accounts discovered from individuals require both individual
  -- holders to exist in the working result. Legacy uses the latest date here.
  FOR g IN SELECT * FROM rws_processing.gold_account_reference WHERE batch_id=p_batch
    AND candidate_path='JOINT_RELATED' ORDER BY account_number
  LOOP
    IF NOT EXISTS(SELECT FROM unnest(g.holder_keys) h WHERE NOT EXISTS(
      SELECT FROM rws_processing.gold_account_reference d JOIN rws_processing.planned_change p USING(batch_id,account_number)
      WHERE d.batch_id=p_batch AND d.is_joint IS FALSE AND h=ANY(d.holder_keys)
        AND p.after_values IS NOT NULL AND p.target_count<=1
        AND NOT rws_processing.has_exception(p_batch,p.account_number))) THEN
      ack=coalesce(rws_processing.find_ack(p_batch,g.holder_keys,false,true,true),fallback);
      CALL rws_processing.plan_gold_creation(p_batch,g.account_number,ack);
    END IF;
  END LOOP;
  -- 7. Equivalent of the third legacy call: explain direct source additions
  -- still absent after both onboarding paths, rather than silently losing them.
  INSERT INTO rws_processing.exception(batch_id,account_number,event_key,reason)
  SELECT p_batch,s.account_number,s.event_key,'ACCOUNT_NOT_ONBOARDED'
  FROM rws_processing.batch_event be JOIN rws_processing.source_event s USING(event_key)
  JOIN rws_processing.planned_change p ON p.batch_id=p_batch AND p.account_number=s.account_number
  WHERE be.batch_id=p_batch AND be.status='PENDING' AND s.feed='ADD' AND p.after_values IS NULL
    AND NOT rws_processing.has_exception(p_batch,s.account_number) ON CONFLICT DO NOTHING;
END $$;
