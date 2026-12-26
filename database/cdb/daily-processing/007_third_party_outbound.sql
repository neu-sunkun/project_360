\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
DO $$ BEGIN
  IF current_database() <> 'cdb' THEN RAISE EXCEPTION 'Run in CDB'; END IF;
END $$;

GRANT USAGE ON SCHEMA app_meta, gold, ref, shared, third_party TO cdb_batch_role;
GRANT SELECT ON third_party.relationship, third_party.person_static, third_party.audit_log,
  third_party.risk_assessment, third_party.tax_risk_assessment, third_party.email_address,
  third_party.access_grant, ref.country, ref.access_type, ref.relationship_type TO cdb_batch_role;
GRANT EXECUTE ON FUNCTION shared.effective_static(jsonb,jsonb,text),
  shared.gold_static_value(jsonb,text,text), ref.resolve_country(text) TO cdb_batch_role;

SET LOCAL ROLE cdb_batch_role;
CREATE OR REPLACE FUNCTION cdb_daily.third_party_outbound_snapshot(processing_date date) RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE result jsonb;
BEGIN
  SELECT jsonb_build_object('gold_run_id', g.run_id, 'processing_date', processing_date,
    'source_business_date', b.business_date, 'cdb_completed_at', b.completed_at)
  INTO result
  FROM (SELECT run_id, source_completed_at, subs8_lbusdt FROM cdb_daily.gold_runs ORDER BY run_id DESC LIMIT 1) g
  JOIN cdb_daily.batch b ON b.gold_run_id = g.run_id AND b.publication = g.source_completed_at
    AND b.business_date = g.subs8_lbusdt
  JOIN gold.source_publication s ON s.source = 'gold' AND s.completed_at = g.source_completed_at
  WHERE b.completed_at IS NOT NULL AND (g.source_completed_at AT TIME ZONE 'Asia/Singapore')::date = processing_date;
  IF result IS NULL THEN RAISE EXCEPTION 'CDB Third Party export requires a completed CDB batch for that GOLD publication'; END IF;
  RETURN result;
END $$;

\ir outbound/third_party_rows.sql

REVOKE ALL ON FUNCTION cdb_daily.third_party_outbound_snapshot(date), cdb_daily.third_party_outbound_rows(date) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION cdb_daily.third_party_outbound_snapshot(date), cdb_daily.third_party_outbound_rows(date) TO cdb_batch_runner;
RESET ROLE;
COMMIT;
