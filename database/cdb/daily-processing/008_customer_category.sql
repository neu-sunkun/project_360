\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
SELECT pg_advisory_xact_lock(hashtextextended('trop:cdb:daily', 0));
SET LOCAL ROLE cdb_batch_role;
ALTER TABLE cdb_daily.gold_accounts ADD COLUMN IF NOT EXISTS customer_category_code text;
\ir 002_sources.sql
\ir outbound/third_party_rows.sql
DROP FUNCTION IF EXISTS cdb_daily.account_type(text);
COMMIT;
