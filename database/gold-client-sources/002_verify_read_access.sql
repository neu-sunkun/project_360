-- Read-only acceptance in inhousesystems. Output contains counts only.
\set ON_ERROR_STOP on
BEGIN READ ONLY;
DO $$
DECLARE
  reader text;
  source_table text;
  row_count bigint;
BEGIN
  IF current_database() <> 'inhousesystems' THEN
    RAISE EXCEPTION 'Run in inhousesystems';
  END IF;
  FOREACH reader IN ARRAY ARRAY['workbench_rws_writer', 'workbench_pdpa_writer'] LOOP
    EXECUTE format('SET LOCAL ROLE %I', reader);
    FOREACH source_table IN ARRAY ARRAY[
      'dim_account_marketinfo', 'fact_client_add', 'fact_client_change', 'fact_client_delete'
    ] LOOP
      EXECUTE format('SELECT count(*) FROM gold.%I', source_table) INTO row_count;
      IF row_count < 1 THEN
        RAISE EXCEPTION 'Empty gold.% for %', source_table, reader;
      END IF;
      -- Exercise every column through the actual mapping without displaying records.
      EXECUTE format('SELECT * FROM gold.%I LIMIT 1', source_table);
      IF has_table_privilege(current_user, format('gold.%I', source_table), 'INSERT,UPDATE,DELETE,TRUNCATE')
        OR has_schema_privilege(current_user, 'gold', 'CREATE') THEN
        RAISE EXCEPTION 'Gold access exceeds SELECT-only contract for %', reader;
      END IF;
      RAISE NOTICE '%: gold.% readable, % rows; no write privileges', reader, source_table, row_count;
    END LOOP;
    RESET ROLE;
  END LOOP;
END $$;
ROLLBACK;
