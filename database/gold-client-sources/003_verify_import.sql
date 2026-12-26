-- Read-only acceptance in gold. Compares publication counts. Gold is read only by gold_role (the daily jobs copy it).
\set ON_ERROR_STOP on
BEGIN READ ONLY;
DO $$
DECLARE
  source_table text;
  published_counts jsonb;
  row_count bigint;
BEGIN
  IF current_database() <> 'gold' THEN
    RAISE EXCEPTION 'Run in gold';
  END IF;
  SELECT row_counts INTO STRICT published_counts FROM app_meta.source_sync WHERE source = 'gold';
  FOREACH source_table IN ARRAY ARRAY[
    'dim_account', 'dim_customer', 'dim_dealer', 'dim_account_marketinfo',
    'fact_client_add', 'fact_client_change', 'fact_client_delete'
  ] LOOP
    EXECUTE format('SELECT count(*) FROM gold.%I', source_table) INTO row_count;
    IF row_count < 1 OR row_count IS DISTINCT FROM (published_counts->>source_table)::bigint THEN
      RAISE EXCEPTION 'Publication count does not match gold.%', source_table;
    END IF;
    RAISE NOTICE 'gold.%: % rows and publication count verified', source_table, row_count;
  END LOOP;
END $$;
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM gold.dim_account_marketinfo m
    LEFT JOIN gold.dim_account a ON a.account_number = m.acctno
    WHERE a.account_id IS NULL OR m.account_id IS DISTINCT FROM a.account_id
  ) THEN
    RAISE EXCEPTION 'Market-information account IDs do not match master account numbers';
  END IF;
  RAISE NOTICE 'Market-information account IDs match the account-number lookup';
END $$;
SELECT source, completed_at, row_counts FROM app_meta.source_sync WHERE source = 'gold';
ROLLBACK;
