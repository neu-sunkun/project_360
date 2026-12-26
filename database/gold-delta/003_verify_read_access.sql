-- Read-only acceptance in inhousesystems; returns counts/permission checks only.
\set ON_ERROR_STOP on
BEGIN READ ONLY;
DO $$
DECLARE reader text; n bigint;
BEGIN
  FOREACH reader IN ARRAY ARRAY['workbench_rws_writer','workbench_pdpa_writer'] LOOP
    EXECUTE format('SET LOCAL ROLE %I',reader);
    SELECT count(*) INTO n FROM gold_delta.runs;
    IF n<1 THEN RAISE EXCEPTION 'Baseline not available to %',reader; END IF;
    PERFORM count(*) FROM gold_delta.account_deltas;
    PERFORM count(*) FROM gold_delta.field_deltas;
    IF has_schema_privilege(current_user,'gold_delta','CREATE')
      OR has_table_privilege(current_user,'gold_delta.account_deltas','INSERT,UPDATE,DELETE,TRUNCATE')
      OR has_table_privilege(current_user,'gold_delta.field_deltas','INSERT,UPDATE,DELETE,TRUNCATE') THEN
      RAISE EXCEPTION 'Consumer access exceeds read-only contract';
    END IF;
    EXECUTE 'RESET ROLE';
  END LOOP;
END $$;
SELECT run_id,business_date,is_baseline,account_count,missing_account_numbers,
       added_count,changed_count,removed_count,source_completed_at
FROM gold_delta.runs ORDER BY run_id DESC LIMIT 2;
ROLLBACK;
