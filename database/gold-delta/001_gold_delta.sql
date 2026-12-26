-- Owner-run in gold. New objects only; no source/business records are rewritten.
\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF current_database()<>'gold' THEN RAISE EXCEPTION 'Run in gold'; END IF;
END $$;
ALTER DATABASE gold SET timezone='Asia/Singapore';
CREATE SCHEMA gold_changes;
REVOKE ALL ON SCHEMA gold_changes FROM PUBLIC;

CREATE TABLE gold_changes.snapshot_runs (
  run_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  source_completed_at timestamptz NOT NULL UNIQUE,
  business_date date NOT NULL,
  previous_run_id bigint REFERENCES gold_changes.snapshot_runs,
  projection_version integer NOT NULL DEFAULT 1 CHECK(projection_version=1),
  is_baseline boolean NOT NULL,
  captured_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  source_row_counts jsonb NOT NULL,
  account_count bigint NOT NULL DEFAULT 0,
  missing_account_numbers bigint NOT NULL DEFAULT 0,
  added_count bigint NOT NULL DEFAULT 0,
  changed_count bigint NOT NULL DEFAULT 0,
  removed_count bigint NOT NULL DEFAULT 0,
  snapshot_retained boolean NOT NULL DEFAULT true,
  source_completed_at_sgt timestamp GENERATED ALWAYS AS (source_completed_at AT TIME ZONE 'Asia/Singapore') STORED,
  captured_at_sgt timestamp GENERATED ALWAYS AS (captured_at AT TIME ZONE 'Asia/Singapore') STORED
);

CREATE TABLE gold_changes.account_snapshots (
  run_id bigint NOT NULL REFERENCES gold_changes.snapshot_runs,
  account_id integer NOT NULL,
  account_number text,
  business_values jsonb NOT NULL,
  PRIMARY KEY(run_id,account_id)
);

CREATE TABLE gold_changes.delta_accounts (
  run_id bigint NOT NULL REFERENCES gold_changes.snapshot_runs,
  account_id integer NOT NULL,
  account_number text,
  change_kind text NOT NULL CHECK(change_kind IN ('ADDED','CHANGED','REMOVED')),
  changed_fields text[] NOT NULL,
  old_values jsonb,
  new_values jsonb,
  PRIMARY KEY(run_id,account_id)
);
CREATE INDEX ON gold_changes.delta_accounts(account_number,run_id);
CREATE INDEX ON gold_changes.delta_accounts(run_id,change_kind);

CREATE TABLE gold_changes.delta_fields (
  run_id bigint NOT NULL,
  account_id integer NOT NULL,
  field_name text NOT NULL,
  old_value jsonb,
  new_value jsonb,
  account_number text,
  PRIMARY KEY(run_id,account_id,field_name),
  FOREIGN KEY(run_id,account_id) REFERENCES gold_changes.delta_accounts
);
CREATE INDEX ON gold_changes.delta_fields(run_id,field_name);
CREATE INDEX ON gold_changes.account_snapshots(account_number,run_id);
CREATE INDEX ON gold_changes.delta_fields(account_number,run_id);

-- Denormalized lookup keys always come from this run's parent, never today's master.
CREATE FUNCTION gold_changes.fill_field_account_numbers() RETURNS trigger
LANGUAGE plpgsql SECURITY INVOKER SET search_path=pg_catalog,gold_changes AS $$
BEGIN
  SELECT account_number INTO NEW.account_number
  FROM gold_changes.delta_accounts WHERE run_id=NEW.run_id AND account_id=NEW.account_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Parent account delta required'; END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER gold_field_account_numbers
BEFORE INSERT OR UPDATE OF run_id,account_id,account_number
ON gold_changes.delta_fields FOR EACH ROW EXECUTE FUNCTION gold_changes.fill_field_account_numbers();

-- Public read contract. Snapshots remain private to the gold owner.
CREATE VIEW gold_changes.runs AS SELECT * FROM gold_changes.snapshot_runs;
CREATE VIEW gold_changes.account_deltas AS
SELECT d.*,r.source_completed_at AS observed_at,r.business_date,r.previous_run_id,
  CASE WHEN d.account_number IS NULL OR btrim(d.account_number)=''
       THEN 'MISSING_ACCOUNT_NUMBER' ELSE 'OK' END AS account_quality,
  r.source_completed_at AT TIME ZONE 'Asia/Singapore' AS observed_at_sgt
FROM gold_changes.delta_accounts d JOIN gold_changes.snapshot_runs r USING(run_id);
CREATE VIEW gold_changes.field_deltas AS
SELECT f.run_id,f.account_id,f.field_name,f.old_value,f.new_value,
  f.account_number,d.change_kind,
  r.source_completed_at AS observed_at,r.business_date,
  CASE
    WHEN f.field_name IN ('account_nationality','customer_nationality') THEN 'NATIONALITY'
    WHEN f.field_name IN ('account_residence_country','customer_residence_country') THEN 'RESIDENCE'
    WHEN f.field_name='customer_pr_status' THEN 'PR'
    WHEN f.field_name IN ('account_id_number','customer_id_number') THEN 'IDENTITY'
    WHEN f.field_name IN ('customer_id','customer_key','joint_customer_id_1','joint_customer_id_2',
      'joint_customer_key_1','joint_customer_key_2','joint_id_number_1','joint_id_number_2') THEN 'HOLDERS'
    WHEN f.field_name IN ('account_status','date_closured') THEN 'STATUS'
    ELSE 'STATIC'
  END AS field_group,
  r.source_completed_at AT TIME ZONE 'Asia/Singapore' AS observed_at_sgt
FROM gold_changes.delta_fields f
JOIN gold_changes.delta_accounts d USING(run_id,account_id)
JOIN gold_changes.snapshot_runs r USING(run_id);

CREATE FUNCTION gold_changes.capture_snapshot(p_allow_large_removal boolean DEFAULT false)
RETURNS bigint LANGUAGE plpgsql SECURITY INVOKER
SET search_path=pg_catalog,gold_changes
SET timezone='Asia/Singapore'
AS $$
DECLARE
  source_time timestamptz; counts jsonb; previous_id bigint; previous_count bigint;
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
  SELECT run_id,account_count INTO previous_id,previous_count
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

  INSERT INTO gold_changes.snapshot_runs(source_completed_at,business_date,previous_run_id,is_baseline,source_row_counts)
  VALUES(source_time,(source_time AT TIME ZONE 'Asia/Singapore')::date,previous_id,previous_id IS NULL,counts)
  RETURNING run_id INTO current_id;

  -- Account and customer values stay separate: do not silently choose a RWS policy.
  -- Audit/load timestamps are excluded so a routine reload does not create changes.
  INSERT INTO gold_changes.account_snapshots
  SELECT current_id,a.account_id,a.account_number,
    jsonb_build_object(
      'account_number',a.account_number,'account_name',a.account_name,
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
    FULL JOIN (SELECT * FROM gold_changes.account_snapshots WHERE run_id=current_id) n USING(account_id)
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

CREATE FUNCTION gold_changes.on_gold_publication() RETURNS trigger
LANGUAGE plpgsql SECURITY INVOKER SET search_path=pg_catalog,gold_changes AS $$
BEGIN
  PERFORM gold_changes.capture_snapshot();
  RETURN NEW;
END $$;
CREATE TRIGGER gold_capture_delta_after_publication
AFTER INSERT OR UPDATE OF completed_at,row_counts ON app_meta.source_sync
FOR EACH ROW WHEN (NEW.source='gold')
EXECUTE FUNCTION gold_changes.on_gold_publication();

REVOKE ALL ON ALL TABLES IN SCHEMA gold_changes FROM PUBLIC;
REVOKE ALL ON ALL ROUTINES IN SCHEMA gold_changes FROM PUBLIC;
-- The daily jobs copy these relations into the consuming databases, reading Gold as gold_role.
COMMIT;
