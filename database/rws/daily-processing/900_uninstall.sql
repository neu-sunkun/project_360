-- Stop the server scheduler FIRST. Reversal is deliberately not automatic here.
-- Reverse affected batches newest first, or reconcile conflicts, before uninstall.
\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF (SELECT enabled FROM rws_processing.settings) THEN RAISE EXCEPTION 'Disable processing first'; END IF;
  IF EXISTS(SELECT FROM rws_processing.batch_run WHERE status IN ('APPLIED','WITH_EXCEPTIONS')
    AND EXISTS(SELECT FROM rws_processing.planned_change p WHERE p.batch_id=batch_run.batch_id AND p.action<>'NOOP')) THEN
    RAISE EXCEPTION 'Applied business changes must be reversed or reconciled before uninstall';
  END IF;
END $$;
DROP INDEX IF EXISTS rws.rws_clients_processing_account;
DROP SCHEMA rws_processing CASCADE;
REVOKE ALL ON rws.rws_clients,rws.rws_audit_log,rws.channel_mapping FROM inhousesystems_batch_role;
REVOKE ALL ON gold.dim_account,gold.dim_dealer,gold.dim_account_marketinfo,
  gold.fact_client_add,gold.fact_client_change,gold.fact_client_delete,gold_delta.runs FROM inhousesystems_batch_role;
REVOKE USAGE ON SCHEMA rws,gold_delta FROM inhousesystems_batch_role;
-- Batch roles belong to the DBA provisioning script. PDPA shares the batch owner and Gold copies.
DO $ BEGIN
  IF to_regclass('gold_copy.state') IS NOT NULL THEN
    DELETE FROM gold_copy.state WHERE copy_set = 'rws';
  END IF;
END $;
COMMIT;
