-- Require a dated, same-holder GOLD correction before applying a masked
-- SUBS8 identity event. The event ledger retains the original masked values.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
SELECT pg_advisory_xact_lock(hashtextextended('rws-processing',0));
DO $$ BEGIN
  IF NOT EXISTS (SELECT FROM rws_processing.settings WHERE rule_version='subs8-v1' AND NOT enabled) THEN
    RAISE EXCEPTION 'Install the held SUBS8 upgrade first';
  END IF;
END $$;
GRANT SELECT ON gold_delta.account_deltas TO inhousesystems_batch_role;
SET LOCAL ROLE inhousesystems_batch_role;

CREATE OR REPLACE FUNCTION rws_processing.subs8_mask_agrees(masked_value text,clear_value text)
RETURNS boolean LANGUAGE sql IMMUTABLE SET search_path=pg_catalog AS $$
  SELECT coalesce(upper(btrim(masked_value)) ~ '^[A-Z0-9*•-]+$'
    AND length(regexp_replace(upper(btrim(masked_value)),'[^A-Z0-9]','','g'))>=3
    AND upper(btrim(clear_value)) LIKE translate(upper(btrim(masked_value)),'*•','__'), false)
$$;

CREATE OR REPLACE FUNCTION rws_processing.subs8_masked_identity_verified(
  reference rws_processing.gold_account_reference, existing_id text,
  old_source_value text, new_source_value text, event_date date, current_run bigint)
RETURNS boolean LANGUAGE sql STABLE SET search_path=pg_catalog AS $$
  SELECT rws_processing.usable_id(existing_id)
     AND rws_processing.usable_id(reference.nric)
     AND rws_processing.subs8_mask_agrees(old_source_value,existing_id)
     AND rws_processing.subs8_mask_agrees(new_source_value,reference.nric)
     AND EXISTS (
       SELECT FROM gold_delta.runs p
       JOIN gold_delta.account_deltas d USING(run_id)
       WHERE p.run_id<=current_run AND p.subs8_lbusdt=event_date
         AND d.account_number=reference.account_number AND d.account_id=reference.account_id
         AND d.change_kind='CHANGED'
         AND d.old_values->>'account_number'=reference.account_number
         AND d.new_values->>'account_number'=reference.account_number
         AND d.old_values->>'customer_id'=reference.customer_id::text
         AND d.new_values->>'customer_id'=reference.customer_id::text
         AND d.old_values->>'joint_customer_id_1' IS NOT DISTINCT FROM d.new_values->>'joint_customer_id_1'
         AND d.old_values->>'joint_customer_id_2' IS NOT DISTINCT FROM d.new_values->>'joint_customer_id_2'
         AND ((d.changed_fields @> ARRAY['customer_id_number']
               AND upper(btrim(d.new_values->>'customer_id_number'))=upper(btrim(reference.nric)))
           OR (d.changed_fields @> ARRAY['account_id_number']
               AND upper(btrim(d.new_values->>'account_id_number'))=upper(btrim(reference.nric))))
     )
$$;

CREATE OR REPLACE PROCEDURE rws_processing.daily_update_accounts_from_gold(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
#variable_conflict use_column
DECLARE p record; e record; g rws_processing.gold_account_reference; latest_date date;
  current_run bigint; event_count bigint; ambiguous boolean; evidence text;
BEGIN
  SELECT gold_run_id INTO STRICT current_run FROM rws_processing.batch_run WHERE batch_id=p_batch;
  FOR p IN SELECT x.* FROM rws_processing.planned_change x WHERE x.batch_id=p_batch
    AND x.before_values IS NOT NULL AND x.action<>'DELETE'
    AND NOT rws_processing.has_exception(p_batch,x.account_number)
  LOOP
    SELECT * INTO g FROM rws_processing.gold_account_reference WHERE batch_id=p_batch AND account_number=p.account_number;
    WITH candidates AS MATERIALIZED (
      SELECT s.source_date,s.source_time,s.event_key,be.observed_occurrences,s.payload
      FROM rws_processing.batch_event be JOIN rws_processing.source_event s USING(event_key)
      WHERE be.batch_id=p_batch AND be.status='PENDING' AND s.account_number=p.account_number AND s.feed='CHANGE'
        AND ((s.payload->>'chgcde'='01' AND btrim(s.payload->>'chgdes')='NRIC NO.')
          OR (s.payload->>'chgcde'='15' AND btrim(s.payload->>'chgdes')='ER ADDRESS 3'
            AND (g.special_identity_link OR s.payload->>'clinm1' ILIKE '%SBL%'
              OR left(s.payload->>'clinm1',1) IN ('*','#'))))
    ), latest AS MATERIALIZED (
      SELECT * FROM candidates WHERE source_date=(SELECT max(source_date) FROM candidates)
    )
    SELECT (SELECT max(source_date) FROM latest) AS event_date,
           (SELECT sum(observed_occurrences) FROM latest) AS occurrences,
           (SELECT count(DISTINCT payload->>'newfda')>1 AND
             (coalesce(bool_or(coalesce(source_time,'') !~ '^[0-9]{6}$'),false)
              OR EXISTS (SELECT FROM latest GROUP BY source_time HAVING count(DISTINCT payload->>'newfda')>1))
            FROM latest) AS is_ambiguous,
           (SELECT payload FROM latest ORDER BY source_time DESC NULLS LAST,event_key LIMIT 1) AS payload
    INTO e;
    latest_date=e.event_date; event_count=e.occurrences; ambiguous=e.is_ambiguous;
    IF latest_date IS NULL THEN CONTINUE; END IF;
    IF ambiguous THEN
      INSERT INTO rws_processing.exception(batch_id,account_number,reason)
      VALUES(p_batch,p.account_number,'AMBIGUOUS_IDENTITY_EVENT_ORDER') ON CONFLICT DO NOTHING;
      CONTINUE;
    END IF;
    evidence=NULL;
    IF g.account_number IS NOT NULL AND rws_processing.usable_id(g.nric) THEN
      IF rws_processing.usable_id(e.payload->>'newfda')
        AND upper(btrim(e.payload->>'newfda'))=upper(btrim(g.nric)) THEN
        evidence='SOURCE_IDENTITY_CHANGE';
      ELSIF e.payload->>'chgcde'='01' AND event_count=1
        AND e.payload->>'newfda' ~ '[*•]'
        AND rws_processing.subs8_masked_identity_verified(g,p.before_values->>'nric',
          e.payload->>'oldfda',e.payload->>'newfda',latest_date,current_run) THEN
        evidence='MASKED_SUBS8_GOLD_IDENTITY_EVIDENCE';
      END IF;
    END IF;
    IF evidence IS NULL THEN
      INSERT INTO rws_processing.exception(batch_id,account_number,reason)
      VALUES(p_batch,p.account_number,CASE WHEN e.payload->>'newfda' ~ '[*•]' THEN 'MASKED_IDENTITY_EVIDENCE_REQUIRED'
        ELSE 'SOURCE_IDENTITY_DISAGREES_WITH_GOLD' END) ON CONFLICT DO NOTHING;
      CONTINUE;
    END IF;
    UPDATE rws_processing.planned_change SET action='UPDATE',reason=evidence,
      after_values=jsonb_set(after_values,'{nric}',to_jsonb(g.nric))
    WHERE batch_id=p_batch AND account_number=p.account_number AND after_values->>'nric' IS DISTINCT FROM g.nric;
  END LOOP;
END $$;
REVOKE ALL ON FUNCTION rws_processing.subs8_mask_agrees(text,text),
  rws_processing.subs8_masked_identity_verified(rws_processing.gold_account_reference,text,text,text,date,bigint) FROM PUBLIC;
RESET ROLE;
COMMIT;
