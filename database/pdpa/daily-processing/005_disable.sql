\set ON_ERROR_STOP on
BEGIN;
SELECT pg_advisory_xact_lock(360, 4);
UPDATE pdpa_daily.control SET enabled = false;
COMMIT;
