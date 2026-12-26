\set ON_ERROR_STOP on
BEGIN;
SELECT pg_advisory_xact_lock(hashtextextended('trop:cdb:daily',0));
UPDATE cdb_daily.control SET enabled=false WHERE singleton;
COMMIT;
