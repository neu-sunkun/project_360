\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
DO $$ BEGIN
  IF current_database() NOT IN ('inhousesystems','rws_processing_test') THEN
    RAISE EXCEPTION 'Run in inhousesystems or rws_processing_test';
  END IF;
END $$;
SET LOCAL ROLE inhousesystems_batch_role;

CREATE FUNCTION rws_processing.outbound_snapshot(p_date date) RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE snapshot jsonb;
BEGIN
  SELECT jsonb_build_object('gold_run_id',g.run_id,'processing_date',b.processing_date,
    'source_business_date',g.subs8_lbusdt,'rws_batch_id',b.batch_id,'rws_status',b.status)
  INTO snapshot
  FROM (SELECT run_id,business_date,subs8_lbusdt FROM gold_delta.runs ORDER BY run_id DESC LIMIT 1) g
  JOIN rws_processing.batch_run b ON b.gold_run_id=g.run_id
  WHERE g.business_date=p_date AND b.processing_date=p_date AND g.subs8_lbusdt IS NOT NULL
    AND b.rule_version='subs8-v1' AND b.status IN ('APPLIED','WITH_EXCEPTIONS')
    AND b.source_business_date=g.subs8_lbusdt
  ORDER BY b.applied_at DESC LIMIT 1;
  IF snapshot IS NULL THEN
    RAISE EXCEPTION 'RWS outbound publication is not ready';
  END IF;
  RETURN snapshot;
END $$;

CREATE FUNCTION rws_processing.outbound_clients() RETURNS TABLE (
  acctno text, ack_date text, remarks text, channel text, blocked integer, block_date text,
  block_remarks text, created_by text, created_date text, updated_by text, updated_date text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
  SELECT btrim(r.acctno), to_char(r.rws_date::timestamp,'YYYY-MM-DD HH24:MI:SS'),
    r.remarks, r.channel_type::text, r.block_ind::integer,
    to_char(r.block_date::timestamp,'YYYY-MM-DD HH24:MI:SS'), r.block_remarks, r.created_by::text,
    to_char(r.created_date AT TIME ZONE 'Asia/Singapore','YYYY-MM-DD HH24:MI:SS.US') || '000',
    r.updated_by::text,
    to_char(r.updated_date AT TIME ZONE 'Asia/Singapore','YYYY-MM-DD HH24:MI:SS.US') || '000'
  FROM rws.rws_clients r
  ORDER BY r.acctno COLLATE "C",r.rws_date,r.created_date,r.updated_date,r.channel_type,
    r.remarks,r.block_ind,r.block_date,r.block_remarks,r.created_by,r.updated_by
$$;

CREATE FUNCTION rws_processing.outbound_oms() RETURNS TABLE (acctno text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
  WITH account_categories AS MATERIALIZED (
    SELECT btrim(account_number) AS account_number,btrim(customer_category_code) AS category,
      btrim(customer_corporation_code) AS subtype FROM gold.dim_account
  ), rws_keys AS (
    SELECT DISTINCT rws_processing.canonical_account_no(btrim(r.acctno)) AS account_number
    FROM rws.rws_clients r
  ), eligible AS (
    SELECT account_number FROM account_categories
    WHERE category IN ('ARBITRAGE ACCOUNT','OTHERS','KLSE MEMBER','BROKER (NON SGX MEMBER)',
      'NOMINEES','TRUSTEE','MEMBER OF SGX','STOCK ACCOUNT','SUSPENSE ACCOUNT')
      OR (category='CORPORATION' AND subtype<>'OTHERS')
    UNION
    SELECT a.account_number FROM account_categories a JOIN rws_keys r USING (account_number)
    WHERE a.category IN ('INDIVIDUAL','JOINT ACCOUNT') OR (a.category='CORPORATION' AND a.subtype='OTHERS')
  )
  SELECT account_number FROM eligible ORDER BY account_number COLLATE "C"
$$;

REVOKE ALL ON FUNCTION rws_processing.outbound_snapshot(date), rws_processing.outbound_clients(),
  rws_processing.outbound_oms() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION rws_processing.outbound_snapshot(date), rws_processing.outbound_clients(),
  rws_processing.outbound_oms() TO rws_batch_runner;
RESET ROLE;
COMMIT;
