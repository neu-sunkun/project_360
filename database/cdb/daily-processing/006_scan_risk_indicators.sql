\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='10s';
SELECT pg_advisory_xact_lock(hashtextextended('trop:cdb:daily',0));
SET LOCAL ROLE cdb_batch_role;
\ir classify_risk.sql
COMMIT;
