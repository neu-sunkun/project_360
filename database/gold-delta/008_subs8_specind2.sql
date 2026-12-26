-- Owner-run in gold. Retain existing snapshots/deltas and baseline SPECIND2 on the next publication.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='10s';
DO $$ BEGIN IF current_database()<>'gold' THEN RAISE EXCEPTION 'Run in gold'; END IF; END $$;
SELECT pg_advisory_xact_lock(360,1);

ALTER TABLE gold_changes.snapshot_runs
  DROP CONSTRAINT snapshot_runs_projection_version_check,
  ADD CONSTRAINT snapshot_runs_projection_version_check CHECK (projection_version IN (1,2)),
  ADD COLUMN subs8_lbusdt date;
CREATE OR REPLACE VIEW gold_changes.runs AS SELECT * FROM gold_changes.snapshot_runs;

CREATE OR REPLACE FUNCTION gold_changes.capture_snapshot(p_allow_large_removal boolean DEFAULT false)
RETURNS bigint LANGUAGE plpgsql SECURITY INVOKER
SET search_path=pg_catalog,gold_changes
SET timezone='Asia/Singapore'
AS $$
DECLARE
  source_time timestamptz; counts jsonb; previous_id bigint; previous_count bigint;
  previous_version integer; subs8_date date;
  current_id bigint; actual_count bigint; add_n bigint; change_n bigint; remove_n bigint;
BEGIN
  -- Same lock as the existing importer. Its session lock is reentrant here.
  PERFORM pg_advisory_xact_lock(360,1);
  -- A baseline/catch-up call cannot read dimensions halfway through publication.
  LOCK TABLE gold.dim_account,gold.dim_customer,gold.dim_dealer IN SHARE MODE;
  SELECT completed_at,row_counts INTO STRICT source_time,counts
    FROM app_meta.source_sync WHERE source='gold';
  SELECT run_id INTO current_id FROM gold_changes.snapshot_runs WHERE source_completed_at=source_time;
  IF FOUND THEN RETURN current_id; END IF;
  SELECT run_id,account_count,projection_version INTO previous_id,previous_count,previous_version
    FROM gold_changes.snapshot_runs ORDER BY run_id DESC LIMIT 1;
  IF previous_id IS NOT NULL AND source_time <=
      (SELECT source_completed_at FROM gold_changes.snapshot_runs WHERE run_id=previous_id) THEN
    RAISE EXCEPTION 'Gold completion marker must increase';
  END IF;

  IF (SELECT count(*) FROM gold.dim_account) IS DISTINCT FROM (counts->>'dim_account')::bigint
    OR (SELECT count(*) FROM gold.dim_customer) IS DISTINCT FROM (counts->>'dim_customer')::bigint
    OR (SELECT count(*) FROM gold.dim_dealer) IS DISTINCT FROM (counts->>'dim_dealer')::bigint
    OR coalesce((counts->>'dim_account')::bigint,0)=0
    OR coalesce((counts->>'dim_customer')::bigint,0)=0
    OR coalesce((counts->>'dim_dealer')::bigint,0)=0 THEN
    RAISE EXCEPTION 'Complete nonempty gold dimensions and matching completion counts required';
  END IF;
  IF EXISTS(SELECT 1 FROM gold.dim_account WHERE account_id IS NULL)
    OR EXISTS(SELECT 1 FROM gold.dim_account GROUP BY account_id HAVING count(*)>1)
    OR EXISTS(SELECT 1 FROM gold.dim_customer WHERE customer_id IS NULL)
    OR EXISTS(SELECT 1 FROM gold.dim_customer GROUP BY customer_id HAVING count(*)>1) THEN
    RAISE EXCEPTION 'Gold account/customer identity must be unique and nonnull';
  END IF;

  IF counts ? 'subs8_datepf' THEN
    SELECT lbusdt INTO STRICT subs8_date FROM gold.subs8_datepf;
    IF subs8_date IS NULL THEN
      RAISE EXCEPTION 'SUBS8 DATEPF must supply a business date';
    END IF;
  END IF;

  INSERT INTO gold_changes.snapshot_runs(source_completed_at,business_date,previous_run_id,is_baseline,source_row_counts,
                                         projection_version,subs8_lbusdt)
  VALUES(source_time,(source_time AT TIME ZONE 'Asia/Singapore')::date,previous_id,previous_id IS NULL,counts,2,subs8_date)
  RETURNING run_id INTO current_id;

  -- Account and customer values stay separate: do not silently choose a RWS policy.
  -- Audit/load timestamps are excluded so a routine reload does not create changes.
  INSERT INTO gold_changes.account_snapshots
  SELECT current_id,a.account_id,a.account_number,
    jsonb_build_object(
      'account_number',a.account_number,'account_name',a.account_name,
      'special_indicator_2',a.special_indicator_2,
      'account_status',a.account_status,'date_account_open',a.date_account_open,
      'date_closured',a.date_closured,'account_origin',a.account_origin,
      'customer_category_code',a.customer_category_code,'account_group_code',a.account_group_code,
      'customer_corporation_code',a.customer_corporation_code,'dealer_code',a.dealer_code,
      'account_id_number',a.id_number,'account_nationality',a.nationality,
      'account_residence_country',a.residence_country,'account_permanent_residence',a.permanent_residence,
      'correspondence_address',a.correspondence_address,'correspondence_postal_code',a.correspondence_postal_code,
      'customer_id',a.customer_id,'customer_key',a.customer_key,
      'customer_id_number',c.id_number,'customer_name',c.name,
      'customer_nationality',c.nationality,'customer_pr_status',c.pr_status,
      'customer_residence_country',c.residence_country,
      'customer_residential_address',c.residential_address,'customer_residential_postal_code',c.residential_postal_code,
      'customer_company_address',c.company_address,'customer_employer_name',c.employer_name,
      'customer_record_present',c.customer_id IS NOT NULL,
      'joint_customer_id_1',a.joint_account_customer_id_linkage_1,
      'joint_customer_id_2',a.joint_account_customer_id_linkage_2,
      'joint_customer_key_1',a.customer_key_j1,'joint_customer_key_2',a.customer_key_j2,
      'joint_id_number_1',j1.id_number,'joint_id_number_2',j2.id_number,
      'joint_record_present_1',j1.customer_id IS NOT NULL,'joint_record_present_2',j2.customer_id IS NOT NULL
    )
  FROM gold.dim_account a
  LEFT JOIN gold.dim_customer c ON c.customer_id=a.customer_id
  LEFT JOIN gold.dim_customer j1 ON j1.customer_id=a.joint_account_customer_id_linkage_1
  LEFT JOIN gold.dim_customer j2 ON j2.customer_id=a.joint_account_customer_id_linkage_2;
  GET DIAGNOSTICS actual_count=ROW_COUNT;

  IF previous_id IS NOT NULL THEN
    INSERT INTO gold_changes.delta_accounts
      (run_id,account_id,account_number,change_kind,changed_fields,old_values,new_values)
    SELECT current_id,coalesce(n.account_id,o.account_id),
      CASE WHEN n.account_id IS NOT NULL THEN n.account_number ELSE o.account_number END,
      CASE WHEN o.account_id IS NULL THEN 'ADDED' WHEN n.account_id IS NULL THEN 'REMOVED' ELSE 'CHANGED' END,
      ARRAY(SELECT k FROM jsonb_object_keys(coalesce(n.business_values,o.business_values)) k
            WHERE o.business_values->k IS DISTINCT FROM n.business_values->k ORDER BY k),
      o.business_values,n.business_values
    FROM (SELECT * FROM gold_changes.account_snapshots WHERE run_id=previous_id) o
    -- Compare only the old projection on its first transition. The full new
    -- snapshot becomes the SPECIND2 baseline for the next publication.
    FULL JOIN (SELECT account_id,account_number,
                     CASE WHEN previous_version=1 THEN business_values - 'special_indicator_2'
                          ELSE business_values END AS business_values
               FROM gold_changes.account_snapshots WHERE run_id=current_id) n USING(account_id)
    WHERE o.business_values IS DISTINCT FROM n.business_values;

    SELECT count(*) FILTER(WHERE change_kind='ADDED'),count(*) FILTER(WHERE change_kind='CHANGED'),
           count(*) FILTER(WHERE change_kind='REMOVED') INTO add_n,change_n,remove_n
    FROM gold_changes.delta_accounts WHERE run_id=current_id;
    IF remove_n > previous_count * 0.20 AND NOT p_allow_large_removal THEN
      RAISE EXCEPTION 'More than 20 percent of accounts disappeared; operator review required';
    END IF;

    INSERT INTO gold_changes.delta_fields(run_id,account_id,field_name,old_value,new_value,account_number)
    SELECT d.run_id,d.account_id,k,d.old_values->k,d.new_values->k,d.account_number
    FROM gold_changes.delta_accounts d CROSS JOIN LATERAL unnest(d.changed_fields) k
    WHERE d.run_id=current_id;
  END IF;
  UPDATE gold_changes.snapshot_runs SET account_count=actual_count,
    missing_account_numbers=(SELECT count(*) FROM gold_changes.account_snapshots
                            WHERE run_id=current_id AND nullif(btrim(account_number),'') IS NULL),
    added_count=coalesce(add_n,0),changed_count=coalesce(change_n,0),removed_count=coalesce(remove_n,0)
  WHERE run_id=current_id;

  -- Keep two full comparison generations, while retaining run metadata and deltas.
  DELETE FROM gold_changes.account_snapshots WHERE run_id<>current_id
    AND run_id IS DISTINCT FROM previous_id;
  UPDATE gold_changes.snapshot_runs SET snapshot_retained=false
    WHERE run_id<>current_id AND run_id IS DISTINCT FROM previous_id;
  RETURN current_id;
END $$;

COMMIT;
