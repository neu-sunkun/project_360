CREATE FUNCTION pdpa_daily.account_number(value text) RETURNS text
LANGUAGE sql IMMUTABLE SET search_path = pg_catalog AS $$
  SELECT CASE WHEN btrim(value) ~ '^[0-9]{1,7}$' THEN lpad(btrim(value), 7, '0') END;
$$;

CREATE FUNCTION pdpa_daily.publication(expected timestamptz)
RETURNS pdpa_daily.gold_runs
LANGUAGE plpgsql STABLE SET search_path = pg_catalog AS $$
DECLARE
  gold_run pdpa_daily.gold_runs;
BEGIN
  SELECT * INTO STRICT gold_run FROM pdpa_daily.gold_runs ORDER BY run_id DESC LIMIT 1;
  IF expected IS NULL OR gold_run.source_completed_at IS DISTINCT FROM expected
    OR gold_run.subs8_lbusdt IS NULL
    OR (gold_run.source_row_counts->>'subs8_clidel') IS NULL THEN
    RAISE EXCEPTION 'Expected current GOLD publication with CLIDEL is required';
  END IF;
  IF NOT EXISTS (
    SELECT FROM pdpa_daily.cdb_publication c
    WHERE c.gold_run_id = gold_run.run_id AND c.publication = expected
      AND c.business_date = gold_run.subs8_lbusdt AND c.completed_at IS NOT NULL
  ) THEN
    RAISE EXCEPTION 'CDB has not completed this GOLD publication';
  END IF;
  RETURN gold_run;
END $$;

CREATE FUNCTION pdpa_daily.pending_deletes(after_date date, through_date date)
RETURNS TABLE (account_number text, source_date text, source_time text)
LANGUAGE sql STABLE SET search_path = pg_catalog AS $$
  WITH source_events AS (
    SELECT DISTINCT pdpa_daily.account_number(g.clino::text) AS account_number,
      btrim(g.dateup) AS source_date, coalesce(btrim(g.timeup), '') AS source_time
    FROM pdpa_daily.gold_deletes g
    WHERE g.dateup > to_char(after_date, 'YYYYMMDD') AND g.dateup <= to_char(through_date, 'YYYYMMDD')
      AND g.dateup ~ '^[0-9]{8}$'
  )
  SELECT s.account_number, s.source_date, s.source_time FROM source_events s
  WHERE s.account_number IS NOT NULL AND NOT EXISTS (
    SELECT FROM pdpa_daily.delete_event e
    WHERE (e.account_number, e.source_date, e.source_time) = (s.account_number, s.source_date, s.source_time)
  );
$$;

CREATE FUNCTION pdpa_daily.plan_removals(expected timestamptz, after_date date)
RETURNS TABLE (account_number text, events bigint, consent_rows bigint)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog AS $$
  WITH source_events AS MATERIALIZED (
    SELECT e.account_number, count(*) AS events
    FROM pdpa_daily.publication(expected) r
    CROSS JOIN LATERAL pdpa_daily.pending_deletes(after_date, r.subs8_lbusdt) e
    GROUP BY e.account_number
  ), consent_counts AS (
    SELECT pdpa_daily.account_number(p.clino) AS account_number, count(*) AS consent_rows
    FROM cars.pdpa_clients p GROUP BY 1
  )
  SELECT e.account_number, e.events, coalesce(p.consent_rows, 0)
  FROM source_events e LEFT JOIN consent_counts p USING (account_number)
  ORDER BY e.account_number;
$$;

CREATE FUNCTION pdpa_daily.plan_joint_applicants()
RETURNS TABLE (account_number text, applicant_index integer, gold_customer_id integer, outcome text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog SET work_mem = '32MB' AS $$
  WITH consents AS MATERIALIZED (
    SELECT pdpa_daily.account_number(p.clino) AS account_number, p.applicantindex AS applicant_index,
      count(*) AS records, min(upper(btrim(p.nric))) AS existing_id
    FROM cars.pdpa_clients p WHERE p.applicantindex IS NOT NULL GROUP BY 1, 2
  ), holders AS MATERIALIZED (
    SELECT pdpa_daily.account_number(h.account_number) AS account_number, h.holder_sequence,
      count(*) AS records, min(h.gold_customer_id) AS customer_id
    FROM pdpa_daily.cdb_joint_holder h GROUP BY 1, 2
  ), customers AS MATERIALIZED (
    SELECT g.customer_id, count(*) AS records, min(upper(btrim(g.id_number))) AS current_id
    FROM gold.dim_customer g GROUP BY g.customer_id
  ), classified AS (
    SELECT p.account_number, p.applicant_index, h.customer_id,
      CASE WHEN p.records <> 1 THEN 'DUPLICATE_CONSENT_SLOT'
        WHEN h.customer_id IS NULL THEN 'NO_CDB_HOLDER'
        WHEN h.records <> 1 THEN 'AMBIGUOUS_CDB_HOLDER'
        WHEN g.records IS DISTINCT FROM 1::bigint THEN 'NO_UNIQUE_GOLD_CUSTOMER'
        WHEN nullif(g.current_id, '') IS NULL OR g.current_id ~ '[*•]'
          OR p.existing_id IS DISTINCT FROM g.current_id THEN 'ID_MISMATCH'
        ELSE 'MATCHED' END AS outcome
    FROM consents p
    LEFT JOIN holders h ON (h.account_number, h.holder_sequence) = (p.account_number, p.applicant_index)
    LEFT JOIN customers g ON g.customer_id = h.customer_id
    WHERE p.account_number IS NOT NULL
  )
  SELECT c.account_number, c.applicant_index, CASE WHEN c.outcome = 'MATCHED' THEN c.customer_id END,
    c.outcome FROM classified c;
$$;

CREATE FUNCTION pdpa_daily.audit_consent(row_image cars.pdpa_clients) RETURNS jsonb
LANGUAGE sql STABLE SET search_path = pg_catalog AS $$
  SELECT jsonb_build_object('accountNumber', row_image.clino, 'applicantIndex', row_image.applicantindex,
    'consentDate', row_image.consentdte, 'updatedDate', row_image.consent_updateddte,
    'phoneIndicator', row_image.phoneind, 'textMessageIndicator', row_image.text_messageind,
    'faxIndicator', row_image.faxind, 'remark', row_image.remark, 'updatedBy', row_image.pdpa_updated_by,
    'sourceUpdatedAt', CASE WHEN row_image.timestamp_timezone = 'Asia/Singapore'
      THEN replace(row_image.pdpa_updated_date::text, ' ', 'T') || '+08:00'
      ELSE row_image.pdpa_updated_date::text END);
$$;

CREATE PROCEDURE pdpa_daily.audit_change(operation uuid, action_kind text, rows jsonb, rollback_actor text DEFAULT NULL)
LANGUAGE sql SET search_path = pg_catalog AS $$
  INSERT INTO cars.pdpa_audit_log
    (audit_id, operation_id, action, account_number, applicant_index, occurred_at, actor_subject,
     actor_provider, actor_username, snapshot_version, before_values, after_values, changed_fields,
     operation_size, timestamp_timezone)
  SELECT gen_random_uuid()::text, operation::text, action_kind, r.clino, r.applicantindex,
    statement_timestamp() AT TIME ZONE 'Asia/Singapore',
    CASE WHEN action_kind = 'DELETE' THEN 'pdpa-daily-gold' ELSE rollback_actor END,
    'SYSTEM', CASE WHEN action_kind = 'DELETE' THEN 'PDPA daily GOLD refresh' ELSE 'PDPA daily rollback' END,
    1, CASE WHEN action_kind = 'DELETE' THEN pdpa_daily.audit_consent(r)::text END,
    CASE WHEN action_kind = 'CREATE' THEN pdpa_daily.audit_consent(r)::text END,
    '["consentDate","updatedDate","phoneIndicator","textMessageIndicator","faxIndicator","remark"]',
    jsonb_array_length(rows), 'Asia/Singapore'
  FROM jsonb_populate_recordset(NULL::cars.pdpa_clients, rows) r;
$$;

CREATE PROCEDURE pdpa_daily.run_after_cdb(IN expected timestamptz, INOUT p_status text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
  config pdpa_daily.control;
  gold_run pdpa_daily.gold_runs;
  target record;
  before_rows jsonb;
  operation uuid;
  account_count integer := 0;
  removed_count integer := 0;
BEGIN
  IF NOT pg_try_advisory_xact_lock(360, 4) THEN p_status := 'BUSY'; RETURN; END IF;
  SELECT * INTO STRICT config FROM pdpa_daily.control;
  IF NOT config.enabled THEN p_status := 'DISABLED'; RETURN; END IF;
  gold_run := pdpa_daily.publication(expected);
  IF EXISTS (SELECT FROM pdpa_daily.batch WHERE gold_run_id = gold_run.run_id) THEN
    p_status := 'ALREADY_PROCESSED'; RETURN;
  END IF;

  -- Serialize with existing interactive consent edits and deletes.
  LOCK TABLE cars.pdpa_clients IN SHARE ROW EXCLUSIVE MODE;
  INSERT INTO pdpa_daily.batch VALUES (gold_run.run_id, expected, gold_run.subs8_lbusdt,
    clock_timestamp(), 0, 0, 0, 0, NULL);
  INSERT INTO pdpa_daily.delete_event (account_number, source_date, source_time, gold_run_id)
  SELECT e.account_number, e.source_date, e.source_time, gold_run.run_id
  FROM pdpa_daily.pending_deletes(config.start_after_business_date, gold_run.subs8_lbusdt) e;

  FOR target IN SELECT DISTINCT account_number FROM pdpa_daily.delete_event
    WHERE gold_run_id = gold_run.run_id ORDER BY account_number
  LOOP
    WITH removed AS (
      DELETE FROM cars.pdpa_clients p
      WHERE pdpa_daily.account_number(p.clino) = target.account_number
      RETURNING p.*
    )
    SELECT jsonb_agg(to_jsonb(r)) INTO before_rows FROM removed r;
    IF before_rows IS NULL THEN CONTINUE; END IF;
    operation := gen_random_uuid();
    CALL pdpa_daily.audit_change(operation, 'DELETE', before_rows);
    INSERT INTO pdpa_daily.removal (gold_run_id, account_number, operation_id, deleted_at, before_rows)
    VALUES (gold_run.run_id, target.account_number, operation, clock_timestamp() AT TIME ZONE 'Asia/Singapore', before_rows);
    account_count := account_count + 1;
    removed_count := removed_count + jsonb_array_length(before_rows);
  END LOOP;

  DELETE FROM pdpa_daily.joint_applicant;
  INSERT INTO pdpa_daily.joint_applicant SELECT * FROM pdpa_daily.plan_joint_applicants();
  UPDATE pdpa_daily.batch SET completed_at = clock_timestamp(), removal_accounts = account_count,
    removed_rows = removed_count,
    joint_matches = (SELECT count(*) FROM pdpa_daily.joint_applicant WHERE outcome = 'MATCHED'),
    joint_exceptions = (SELECT count(*) FROM pdpa_daily.joint_applicant WHERE outcome <> 'MATCHED')
  WHERE gold_run_id = gold_run.run_id;
  p_status := 'APPLIED';
END $$;
