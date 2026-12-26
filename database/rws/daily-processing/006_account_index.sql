-- Execute separately, after 001-005 commit; avoids blocking normal CRUD writes.
\set ON_ERROR_STOP on
CREATE INDEX CONCURRENTLY IF NOT EXISTS rws_clients_processing_account
  ON rws.rws_clients((CASE WHEN acctno::text ~ '^[0-9]{1,7}$'
    THEN pg_catalog.lpad(acctno::text,7,'0') ELSE acctno::text END));
