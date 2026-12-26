CREATE OR REPLACE FUNCTION cdb_daily.trim_identity(p_identity text) RETURNS text
LANGUAGE sql IMMUTABLE SET search_path=pg_catalog AS $$
  SELECT regexp_replace(p_identity,'^[[:space:]]+|[[:space:]]+$','','g');
$$;

-- Preserve case and require the same complete set. An unknown or duplicate
-- applicant invalidates the match instead of shortening the set.
CREATE OR REPLACE FUNCTION cdb_daily.identity_set(p_ids text[], p_customer_ids integer[]) RETURNS text[]
LANGUAGE sql IMMUTABLE SET search_path=pg_catalog AS $$
  SELECT CASE WHEN count(*) >= 2 AND count(*)=count(DISTINCT id)
                   AND count(*)=count(DISTINCT customer_id)
                   AND bool_and(coalesce(app_meta.usable_id(id),false))
              THEN array_agg(id ORDER BY id COLLATE "C") END
  FROM unnest(p_ids,p_customer_ids) AS m(raw_id,customer_id)
  CROSS JOIN LATERAL (SELECT cdb_daily.trim_identity(raw_id) AS id) trimmed
  WHERE customer_id IS NOT NULL;
$$;

CREATE OR REPLACE FUNCTION cdb_daily.account_type(p_category text, p_account_number text) RETURNS text
LANGUAGE sql IMMUTABLE PARALLEL SAFE SET search_path=pg_catalog AS $$
  SELECT CASE
    WHEN p_account_number IS NULL OR p_account_number LIKE '%COMM%' OR p_account_number LIKE '%COLL%' THEN NULL
    WHEN upper(trim(p_category)) = 'INDIVIDUAL' THEN 'individual'
    WHEN upper(trim(p_category)) = 'JOINT ACCOUNT' THEN 'joint'
    WHEN upper(trim(p_category)) = 'OTHERS'
         AND p_account_number IN ('0069997', '0069999', '0189628', '1063966', '3122749') THEN NULL
    WHEN upper(trim(p_category)) IN
         ('OTHERS', 'KLSE MEMBER', 'BROKER (NON SGX MEMBER)', 'NOMINEES', 'CORPORATION', 'TRUSTEE', 'MEMBER OF SGX')
         THEN 'corporate'
  END;
$$;

CREATE OR REPLACE FUNCTION cdb_daily.source_accounts(previous_run bigint, through_run bigint,
    previous_date date, through_date date) RETURNS TABLE(account_number text, source_paths text[])
LANGUAGE sql STABLE SET search_path=pg_catalog AS $$
  WITH dates AS (SELECT to_char(previous_date,'YYYYMMDD') AS from_day,
                       to_char(through_date,'YYYYMMDD') AS through_day),
  subs8_events AS (
    SELECT clino,'CLIADD' AS path FROM cdb_daily.cliadd CROSS JOIN dates WHERE dateup>from_day AND dateup<=through_day
    UNION ALL
    SELECT clino,CASE WHEN btrim(chgcde)='64' THEN 'CLICHG64' ELSE 'CLICHG' END
      FROM cdb_daily.clichg CROSS JOIN dates WHERE dateup>from_day AND dateup<=through_day
    UNION ALL
    SELECT clino,'CLIDEL' FROM cdb_daily.clidel CROSS JOIN dates WHERE dateup>from_day AND dateup<=through_day
  ), candidates AS (
    SELECT CASE WHEN clino=trunc(clino) AND clino BETWEEN 1 AND 9999999
                THEN lpad(clino::bigint::text,7,'0') END AS account_number,path
    FROM subs8_events
    UNION ALL
    SELECT account_number,'OPENED' FROM cdb_daily.gold_accounts
    WHERE cdb_daily.account_type(customer_category_code, account_number)='individual' AND date_account_open>previous_date
      AND date_account_open<=through_date
    UNION ALL
    SELECT account_number,'SPECIND2' FROM cdb_daily.gold_accounts
    WHERE account_id=ANY(ARRAY(
      SELECT DISTINCT account_id FROM cdb_daily.gold_fields
      WHERE run_id>previous_run AND run_id<=through_run
        AND field_name='special_indicator_2' AND change_kind='CHANGED'
    ))
  )
  SELECT coalesce(nullif(account_number,''),'<missing number>'),
         array_agg(DISTINCT path ORDER BY path)
  FROM candidates GROUP BY coalesce(nullif(account_number,''),'<missing number>');
$$;

CREATE OR REPLACE PROCEDURE cdb_daily.capture_sources(p_batch cdb_daily.batch)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  INSERT INTO cdb_daily.work_item(gold_run_id,account_number,source_paths)
  SELECT p_batch.gold_run_id, a.account_number, a.source_paths
  FROM cdb_daily.source_accounts(p_batch.previous_run_id,p_batch.gold_run_id,
    p_batch.previous_business_date,p_batch.business_date) a;
END $$;

CREATE OR REPLACE PROCEDURE cdb_daily.resolve_accounts(p_run bigint)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE numbers text[];
BEGIN
  SELECT array_agg(account_number) INTO numbers FROM cdb_daily.work_item
    WHERE gold_run_id=p_run AND outcome IS NULL AND gold_account_id IS NULL;

  WITH matched AS (
    SELECT account_number,min(account_id) AS gold_id,count(*) AS matches,
           min(cdb_daily.account_type(customer_category_code, account_number)) AS account_type
    FROM cdb_daily.gold_accounts WHERE account_number=ANY(numbers) GROUP BY account_number
  )
  UPDATE cdb_daily.work_item w SET gold_account_id=CASE WHEN m.matches=1 THEN m.gold_id END,
    account_type=CASE WHEN m.matches=1 THEN m.account_type END,
    outcome=CASE WHEN m.matches>1 THEN 'HELD' END,
    hold_reason=CASE WHEN m.matches>1 THEN 'AMBIGUOUS_GOLD_ACCOUNT' END
  FROM matched m WHERE w.gold_run_id=p_run AND w.account_number=m.account_number
    AND w.outcome IS NULL AND w.gold_account_id IS NULL;

  UPDATE cdb_daily.work_item SET outcome='HELD',hold_reason='NO_GOLD_ACCOUNT'
    WHERE gold_run_id=p_run AND outcome IS NULL AND gold_account_id IS NULL;
END $$;

CREATE OR REPLACE FUNCTION cdb_daily.related_accounts(candidate_ids integer[]) RETURNS TABLE(account_number text)
LANGUAGE plpgsql STABLE SET search_path=pg_catalog AS $$
DECLARE applicant_ids text[];
BEGIN
  IF coalesce(cardinality(candidate_ids),0)=0 THEN RETURN; END IF;
  SELECT array_agg(DISTINCT cdb_daily.trim_identity(id)) INTO applicant_ids
  FROM cdb_daily.gold_accounts g CROSS JOIN LATERAL unnest(g.member_numbers) t(id)
  WHERE g.account_id=ANY(candidate_ids) AND id IS NOT NULL;
  IF applicant_ids IS NULL THEN RETURN; END IF;

  RETURN QUERY WITH seeds AS MATERIALIZED (
    SELECT g.primary_number,
           cdb_daily.identity_set(g.member_numbers,g.member_ids) AS joint_ids, a.account_type
    FROM cdb_daily.gold_accounts g
    CROSS JOIN LATERAL (SELECT cdb_daily.account_type(g.customer_category_code,g.account_number) AS account_type) a
    WHERE g.account_id=ANY(candidate_ids) AND g.account_status<>'CLOSED'
      AND (a.account_type='joint' OR EXISTS(
        SELECT 1 FROM cdb_daily.classify_risk(a.account_type,g.special_indicator_1,g.special_indicator_2) r
        WHERE r.hold_reason IS NULL AND cardinality(r.codes)>0
      ))
  )
  SELECT DISTINCT g.account_number
  FROM cdb_daily.gold_accounts g
  WHERE g.primary_number=ANY(applicant_ids) AND g.account_status<>'CLOSED'
    AND nullif(g.account_number,'') IS NOT NULL
    AND EXISTS(SELECT 1 FROM seeds s
      WHERE s.account_type=cdb_daily.account_type(g.customer_category_code, g.account_number)
        AND ((s.account_type='individual' AND app_meta.usable_id(s.primary_number)
             AND s.primary_number=g.primary_number)
          OR (s.account_type='joint' AND s.joint_ids=cdb_daily.identity_set(g.member_numbers,g.member_ids))));
END $$;

CREATE OR REPLACE PROCEDURE cdb_daily.expand_related_accounts(p_run bigint)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE candidate_ids integer[];
BEGIN
  SELECT array_agg(gold_account_id) INTO candidate_ids FROM cdb_daily.work_item
  WHERE gold_run_id=p_run AND outcome IS NULL AND NOT ('CLIDEL'=ANY(source_paths))
    AND ((account_type='joint' AND source_paths && ARRAY['CLIADD','CLICHG64'])
      OR (account_type='individual' AND source_paths && ARRAY['OPENED','CLICHG64','SPECIND2']));
  INSERT INTO cdb_daily.work_item(gold_run_id,account_number,source_paths)
  SELECT p_run,a.account_number,ARRAY['RELATED'] FROM cdb_daily.related_accounts(candidate_ids) a
  ON CONFLICT(gold_run_id,account_number) DO UPDATE SET
    source_paths=array_append(cdb_daily.work_item.source_paths,'RELATED')
  WHERE cdb_daily.work_item.outcome IS NULL
    AND NOT ('CLIDEL'=ANY(cdb_daily.work_item.source_paths));
END $$;
