\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='15s';
SELECT pg_advisory_xact_lock(hashtextextended('trop:cdb:daily',0));
SET LOCAL ROLE cdb_batch_role;
\ir 002_sources.sql
\ir process_account.sql

CREATE TABLE IF NOT EXISTS cdb_daily.recovery_account (
  missed_run_id bigint NOT NULL,
  account_number text NOT NULL,
  verified_run_id bigint NOT NULL,
  missed_at timestamptz NOT NULL,
  processed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  gold_account_id integer,
  outcome text NOT NULL,
  hold_reason text,
  operation_id uuid,
  PRIMARY KEY (missed_run_id,account_number,verified_run_id)
);

CREATE OR REPLACE PROCEDURE cdb_daily.recover_missed(IN expected timestamptz, IN missed_at timestamptz, INOUT p_status text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE current_gold cdb_daily.gold_runs; missed cdb_daily.gold_runs; prior cdb_daily.gold_runs;
  settings cdb_daily.control; context cdb_daily.batch; item cdb_daily.work_item;
  candidate record; processed integer:=0; held integer:=0;
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended('trop:cdb:daily',0));
  SELECT * INTO STRICT settings FROM cdb_daily.control WHERE singleton;
  IF NOT settings.enabled THEN p_status:='DISABLED'; RETURN; END IF;
  SELECT * INTO STRICT current_gold FROM cdb_daily.gold_runs ORDER BY run_id DESC LIMIT 1;
  IF expected IS NULL OR missed_at IS NULL OR missed_at>clock_timestamp()
      OR expected IS DISTINCT FROM current_gold.source_completed_at
      OR expected IS DISTINCT FROM (SELECT completed_at FROM gold.source_publication WHERE source='gold')
      OR current_gold.projection_version<>2 OR current_gold.subs8_lbusdt IS NULL
      OR (current_gold.source_row_counts->>'subs8_datepf')::integer IS DISTINCT FROM 1
      OR NOT current_gold.source_row_counts ?& ARRAY['subs8_cliadd','subs8_clichg','subs8_clidel'] THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='A verified current Gold publication is required';
  END IF;
  SELECT * INTO missed FROM cdb_daily.gold_runs WHERE source_completed_at<=missed_at ORDER BY run_id DESC LIMIT 1;
  IF missed.subs8_lbusdt IS NULL THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='Missed Gold publication is unavailable';
  END IF;
  SELECT * INTO STRICT prior FROM cdb_daily.gold_runs WHERE run_id=greatest(settings.start_after_run,
    (SELECT max(gold_run_id) FROM cdb_daily.batch WHERE completed_at<=missed_at));
  IF prior.run_id>=missed.run_id THEN p_status:='ALREADY_PROCESSED'; RETURN; END IF;
  IF prior.subs8_lbusdt IS NULL OR prior.subs8_lbusdt>missed.subs8_lbusdt
    OR missed.subs8_lbusdt>current_gold.subs8_lbusdt THEN
    RAISE EXCEPTION USING ERRCODE='55000', MESSAGE='Missed business window could not be verified';
  END IF;
  IF missed.subs8_lbusdt>prior.subs8_lbusdt AND (
      NOT EXISTS (SELECT FROM cdb_daily.cliadd WHERE dateup>=to_char(missed.subs8_lbusdt,'YYYYMMDD'))
      OR NOT EXISTS (SELECT FROM cdb_daily.clichg WHERE dateup>=to_char(missed.subs8_lbusdt,'YYYYMMDD'))
      OR NOT EXISTS (SELECT FROM cdb_daily.clidel WHERE dateup>=to_char(missed.subs8_lbusdt,'YYYYMMDD'))) THEN
    p_status:='SOURCE_COVERAGE_UNVERIFIED'; RETURN;
  END IF;
  context.gold_run_id:=current_gold.run_id;
  context.publication:=expected;
  context.business_date:=missed.subs8_lbusdt;

  FOR candidate IN
    WITH missed_sources AS MATERIALIZED (
      SELECT a.account_number,a.source_paths FROM cdb_daily.source_accounts(
        prior.run_id,missed.run_id,prior.subs8_lbusdt,missed.subs8_lbusdt) a
    ), seeds AS (
      SELECT array_agg(g.account_id) AS ids FROM missed_sources s
      JOIN cdb_daily.gold_accounts g USING (account_number)
      WHERE NOT ('CLIDEL'=ANY(s.source_paths))
        AND (SELECT count(*) FROM cdb_daily.gold_accounts a WHERE a.account_number=g.account_number)=1
        AND CASE cdb_daily.account_type(g.customer_category_code,g.account_number)
          WHEN 'joint' THEN s.source_paths && ARRAY['CLIADD','CLICHG64']
          WHEN 'individual' THEN s.source_paths && ARRAY['OPENED','CLICHG64','SPECIND2']
          ELSE false END
    ), required AS (
      SELECT s.account_number,s.source_paths FROM missed_sources s
      UNION ALL
      SELECT a.account_number,ARRAY['RELATED'] FROM seeds s CROSS JOIN LATERAL cdb_daily.related_accounts(s.ids) a
    ), grouped AS (
      SELECT r.account_number,array_agg(DISTINCT p.path ORDER BY p.path) AS source_paths
      FROM required r CROSS JOIN LATERAL unnest(r.source_paths) p(path) GROUP BY r.account_number
    )
    SELECT r.account_number,r.source_paths,ref.gold_account_id,ref.account_type,ref.matches
    FROM grouped r
    CROSS JOIN LATERAL (
      SELECT min(a.account_id) AS gold_account_id,
        min(cdb_daily.account_type(a.customer_category_code,a.account_number)) AS account_type,
        count(*) AS matches FROM cdb_daily.gold_accounts a WHERE a.account_number=r.account_number
    ) ref
    WHERE NOT EXISTS (
      SELECT FROM cdb_daily.work_item w JOIN cdb_daily.batch b USING (gold_run_id)
      WHERE b.gold_run_id>=missed.run_id AND b.completed_at IS NOT NULL AND w.account_number=r.account_number
        AND w.outcome IS NOT NULL AND w.outcome<>'HELD'
        AND (w.gold_account_id=ref.gold_account_id OR w.gold_account_id IS NULL)
    ) AND NOT EXISTS (
      SELECT FROM cdb_daily.recovery_account done
      WHERE done.missed_run_id=missed.run_id AND done.account_number=r.account_number
        AND (done.outcome<>'HELD' OR done.verified_run_id=current_gold.run_id)
    ) ORDER BY r.account_number
  LOOP
    item:=NULL;
    item.gold_run_id:=current_gold.run_id;
    item.account_number:=candidate.account_number;
    item.source_paths:=candidate.source_paths;
    item.gold_account_id:=CASE WHEN candidate.matches=1 THEN candidate.gold_account_id END;
    item.account_type:=candidate.account_type;
    IF candidate.matches<>1 THEN
      item.outcome:='HELD';
      item.hold_reason:=CASE WHEN candidate.matches=0 THEN 'NO_GOLD_ACCOUNT' ELSE 'AMBIGUOUS_GOLD_ACCOUNT' END;
    ELSE
      BEGIN
        CALL cdb_daily.evaluate_account(context,item);
      EXCEPTION WHEN integrity_constraint_violation OR raise_exception THEN
        item.outcome:='HELD'; item.hold_reason:='CDB_INTEGRITY_'||SQLSTATE; item.operation_id:=NULL;
      END;
    END IF;
    INSERT INTO cdb_daily.recovery_account(missed_run_id,account_number,verified_run_id,missed_at,
      gold_account_id,outcome,hold_reason,operation_id)
    VALUES(missed.run_id,item.account_number,current_gold.run_id,missed_at,
      item.gold_account_id,item.outcome,item.hold_reason,item.operation_id);
    processed:=processed+1;
    IF item.outcome='HELD' THEN held:=held+1; END IF;
  END LOOP;
  p_status:=CASE WHEN processed=0 THEN 'ALREADY_PROCESSED' WHEN held>0 THEN 'WITH_EXCEPTIONS' ELSE 'APPLIED' END;
END $$;
REVOKE ALL ON PROCEDURE cdb_daily.recover_missed(timestamptz,timestamptz,text) FROM PUBLIC;
GRANT EXECUTE ON PROCEDURE cdb_daily.recover_missed(timestamptz,timestamptz,text) TO cdb_batch_runner;
COMMIT;
