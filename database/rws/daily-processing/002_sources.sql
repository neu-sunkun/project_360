CREATE FUNCTION rws_processing.canonical_account_no(p_value text) RETURNS text
LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
  SELECT CASE WHEN p_value ~ '^[0-9]{1,7}$' THEN pg_catalog.lpad(p_value,7,'0') ELSE p_value END
$$;
CREATE FUNCTION rws_processing.usable_id(p_value text) RETURNS boolean
LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
  SELECT coalesce(length(btrim(p_value)) BETWEEN 1 AND 50 AND p_value !~ '[*•]|[Xx]{2,}',false)
$$;
CREATE FUNCTION rws_processing.parse_source_date(p_value text) RETURNS date
LANGUAGE plpgsql IMMUTABLE SET search_path=pg_catalog AS $$
DECLARE result date; BEGIN
  IF p_value IS NULL OR p_value !~ '^[0-9]{8}$' THEN RETURN NULL; END IF;
  result=to_date(p_value,'YYYYMMDD');
  IF to_char(result,'YYYYMMDD')<>p_value THEN RETURN NULL; END IF;
  RETURN result;
EXCEPTION WHEN OTHERS THEN RETURN NULL;
END $$;

CREATE PROCEDURE rws_processing.capture_gold_events(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE source_run bigint; BEGIN
  SELECT gold_run_id INTO STRICT source_run FROM rws_processing.batch_run WHERE batch_id=p_batch;
  WITH raw AS (
    SELECT 'ADD'::text feed,f.client_add_id::text source_id,
      to_jsonb(f)-ARRAY['client_add_id','account_id','created_at','updated_at','updated_by','is_active'] business
      FROM gold.fact_client_add f
    UNION ALL
    SELECT 'CHANGE',f.client_change_id::text,
      to_jsonb(f)-ARRAY['client_change_id','account_id','created_at','updated_at','updated_by','is_active']
      FROM gold.fact_client_change f
    UNION ALL
    SELECT 'DELETE',f.client_delete_id::text,
      to_jsonb(f)-ARRAY['client_delete_id','account_id','created_at','updated_at','updated_by','is_active']
      FROM gold.fact_client_delete f
  ), prepared AS (
    SELECT feed,source_id,
      feed||':'||encode(sha256(convert_to(business::text,'UTF8')),'hex') event_key,
      coalesce(rws_processing.canonical_account_no(business->>'clino'),'') account_number,
      rws_processing.parse_source_date(business->>'dateup') source_date,business->>'timeup' source_time,
      jsonb_build_object('chgcde',business->'chgcde','chgdes',business->'chgdes',
        'oldfda',business->'oldfda','newfda',business->'newfda','userup',business->'userup',
        'nric',business->'nric','eradd3',business->'eradd3','catycd',business->'catycd',
        'clinm1',business->'clinm1') payload FROM raw
  ), grouped AS (
    SELECT event_key,feed,account_number,source_date,source_time,payload,
      min(source_id) source_id,count(*) occurrences FROM prepared
    GROUP BY event_key,feed,account_number,source_date,source_time,payload
  )
  INSERT INTO rws_processing.source_event(event_key,feed,account_number,source_date,source_time,
    source_id,payload,observed_occurrences,first_seen_run,last_seen_run)
  SELECT event_key,feed,account_number,source_date,source_time,source_id,payload,occurrences,source_run,source_run FROM grouped
  ON CONFLICT(event_key) DO UPDATE SET observed_occurrences=excluded.observed_occurrences,
    last_seen_run=excluded.last_seen_run,source_id=excluded.source_id;
  ANALYZE rws_processing.source_event;
END $$;

CREATE PROCEDURE rws_processing.prepare_gold_reference(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog
SET enable_nestloop=off SET enable_mergejoin=off SET work_mem='64MB' AS $$
BEGIN
  -- One frozen reference generation replaces EIP_SUBS8. Include older related
  -- accounts: onboarding expansion must not be restricted to today's add feed.
  -- Materialize bulk FDW reads once. Gold is read-only and lacks declared FK/PK
  -- constraints in its foreign definitions; parameterized joins can otherwise
  -- generate hundreds of thousands of remote lookups. These settings are local
  -- to this procedure and do not change planner settings for the web application.
  WITH accounts AS MATERIALIZED (
    SELECT account_number,account_id,customer_id,joint_account_customer_id_linkage_1,
      joint_account_customer_id_linkage_2,id_number,account_name,account_status,
      customer_category_code,account_group_code FROM gold.dim_account
  ), customers AS MATERIALIZED (
    SELECT customer_id,id_number,nationality,pr_status,residential_country FROM gold.dim_customer
  ), market_links AS MATERIALIZED (
    SELECT acctno FROM gold.dim_account_marketinfo
    WHERE left(btrim(secacctno),3)='205' AND secacctlnk='D' GROUP BY acctno
  )
  INSERT INTO rws_processing.gold_account_reference(
    batch_id,account_number,account_id,customer_id,holder_ids,holder_keys,nric,
    account_name,account_status,account_category,account_group,is_joint,eligible,
    is_singapore_national,is_pr,is_singapore_resident,special_identity_link)
  SELECT p_batch,a.account_number,a.account_id,a.customer_id,
    ARRAY(SELECT DISTINCT x FROM unnest(ARRAY[a.customer_id,a.joint_account_customer_id_linkage_1,
      a.joint_account_customer_id_linkage_2]) x WHERE x IS NOT NULL ORDER BY x),
    ARRAY(SELECT DISTINCT upper(btrim(x)) FROM unnest(ARRAY[
      coalesce(nullif(btrim(c.id_number),''),nullif(btrim(a.id_number),'')),j1.id_number,j2.id_number]) x
      WHERE rws_processing.usable_id(x) ORDER BY upper(btrim(x))),
    coalesce(nullif(btrim(c.id_number),''),nullif(btrim(a.id_number),'')),
    a.account_name,a.account_status,a.customer_category_code,a.account_group_code,
    CASE WHEN a.customer_category_code IS NOT NULL THEN a.customer_category_code='JOINT ACCOUNT' END,
    coalesce(a.account_status IN ('ACTIVE','SUSPENDED') AND a.customer_category_code IS NOT NULL
      AND a.account_number ~ '^[0-9]{7}$'
      AND coalesce(a.account_group_code,'') NOT IN ('ICFD','CCFD')
      AND upper(coalesce(a.account_name,'')) NOT LIKE 'CFD%'
      AND NOT (a.account_number BETWEEN '2170001' AND '2174001'
        OR a.account_number BETWEEN '2640001' AND '2642000'),false),
    upper(btrim(c.nationality))='SG',c.pr_status,
    upper(btrim(c.residential_country))='SINGAPORE',m.acctno IS NOT NULL
  FROM accounts a
  LEFT JOIN customers c ON c.customer_id=a.customer_id
  LEFT JOIN customers j1 ON j1.customer_id=a.joint_account_customer_id_linkage_1
  LEFT JOIN customers j2 ON j2.customer_id=a.joint_account_customer_id_linkage_2
  LEFT JOIN market_links m ON m.acctno=a.account_number
  WHERE nullif(a.account_number,'') IS NOT NULL;
  ANALYZE rws_processing.gold_account_reference;
END $$;

CREATE PROCEDURE rws_processing.observe_accounts(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  INSERT INTO rws_processing.planned_change(batch_id,account_number,raw_account_number,
    target_count,before_values,after_values)
  SELECT p_batch,k.account_number,s.raw_account,s.n,s.snapshot,s.snapshot
  FROM (
    SELECT e.account_number FROM rws_processing.batch_event be
      JOIN rws_processing.source_event e USING(event_key) WHERE be.batch_id=p_batch
    UNION
    SELECT account_number FROM rws_processing.gold_account_reference
      WHERE batch_id=p_batch AND candidate_path IS NOT NULL
  ) k
  CROSS JOIN LATERAL (
    SELECT count(*)::integer n,min(r.acctno) raw_account,
      (jsonb_agg(to_jsonb(r) ORDER BY md5(to_jsonb(r)::text))->0) snapshot
    FROM rws.rws_clients r WHERE rws_processing.canonical_account_no(r.acctno)=k.account_number
  ) s
  ON CONFLICT(batch_id,account_number) DO NOTHING;
  INSERT INTO rws_processing.exception(batch_id,account_number,reason,details)
    SELECT p_batch,account_number,'AMBIGUOUS_EXISTING_RECORDS',jsonb_build_object('record_count',target_count)
    FROM rws_processing.planned_change WHERE batch_id=p_batch AND target_count>1
    ON CONFLICT DO NOTHING;
END $$;

CREATE FUNCTION rws_processing.has_exception(p_batch uuid,p_account text) RETURNS boolean
LANGUAGE sql STABLE SET search_path=pg_catalog AS $$
  SELECT EXISTS(SELECT FROM rws_processing.exception WHERE batch_id=p_batch AND account_number=p_account)
$$;

CREATE PROCEDURE rws_processing.validate_source_events(p_batch uuid)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE cutoff date; run_date date; BEGIN
  SELECT cutover_date INTO cutoff FROM rws_processing.settings;
  SELECT processing_date INTO run_date FROM rws_processing.batch_run WHERE batch_id=p_batch;
  INSERT INTO rws_processing.exception(batch_id,account_number,event_key,reason)
  SELECT p_batch,e.account_number,e.event_key,v.reason FROM rws_processing.batch_event be
  JOIN rws_processing.source_event e USING(event_key)
  LEFT JOIN rws_processing.gold_account_reference g ON g.batch_id=p_batch AND g.account_number=e.account_number
  CROSS JOIN LATERAL (SELECT CASE
    WHEN e.account_number !~ '^[0-9]{7}$' THEN 'UNSUPPORTED_ACCOUNT_NUMBER'
    WHEN e.source_date IS NULL THEN 'INVALID_SOURCE_DATE'
    WHEN e.source_date<cutoff THEN 'HISTORICAL_EVENT_REQUIRES_REVIEW'
    WHEN e.source_date>run_date THEN 'FUTURE_SOURCE_EVENT'
    WHEN e.feed='ADD' AND g.account_number IS NULL THEN 'MISSING_GOLD_ACCOUNT'
    WHEN e.feed='ADD' AND g.eligible AND NOT rws_processing.usable_id(g.nric) THEN 'UNUSABLE_SOURCE_ID'
    WHEN e.feed='ADD' AND g.eligible AND g.is_joint IS FALSE AND cardinality(g.holder_keys)<>1 THEN 'UNRESOLVED_SINGLE_HOLDER'
    WHEN e.feed='ADD' AND g.eligible AND g.is_joint AND cardinality(g.holder_keys)<>2 THEN 'UNRESOLVED_JOINT_HOLDERS'
    WHEN e.feed='DELETE' AND g.account_status IN ('ACTIVE','SUSPENDED') THEN 'CLOSURE_CONFLICTS_WITH_GOLD'
    END reason) v
  WHERE be.batch_id=p_batch AND v.reason IS NOT NULL ON CONFLICT DO NOTHING;
  UPDATE rws_processing.batch_event be SET status='EXCLUDED',reason='ACCOUNT_NOT_ELIGIBLE'
  FROM rws_processing.source_event e JOIN rws_processing.gold_account_reference g
    ON g.batch_id=p_batch AND g.account_number=e.account_number
  WHERE be.batch_id=p_batch AND be.event_key=e.event_key AND e.feed='ADD'
    AND (NOT g.eligible OR upper(coalesce(e.payload->>'clinm1','')) LIKE 'CFD%')
    AND NOT rws_processing.has_exception(p_batch,e.account_number);
END $$;
