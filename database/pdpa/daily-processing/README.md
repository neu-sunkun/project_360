# PDPA daily refresh

GOLD publishes `DATEPF` and `CLIDEL`. CDB records the completed GOLD publication and supplies the holder sequence. After CDB succeeds, `pdpa_daily.run_after_cdb` checks the same publication in both databases, takes the PDPA batch lock and processes in one transaction. It deletes active PDPA consent rows when a `CLIDEL` event names their exact account number. A short numeric source account is padded to seven characters to match PDPA. No additional account-status filter applies.

The batch records each source account/date/time once. Subsequent runs look for unprocessed events after the agreed rollout cutoff through the current GOLD business date. This catches late deliveries within the rollout window while excluding historical events before the cutoff. Duplicate consent rows are all removed for a confirmed account deletion, with one audit event per row. Consent values and source dates are preserved for other accounts. System audit events use the existing snapshot format and are grouped by account operation ID. The restricted `pdpa_daily.removal` table keeps the full row image for compensation, including the consent identifier. Apply the same access and retention controls as for the consent data and its backups.

The refresh records joint applicant mappings by CDB account number and holder sequence. It verifies the stored PDPA ID against the linked GOLD customer before using the mapping. Exceptions are queryable in `pdpa_daily.joint_applicant`. The PDPA service reads the applicant name directly from GOLD. Unresolved joint rows still display the account name and retain their consent, with the applicant name left blank. Manual consent changes keep their current path and audit behaviour.

## Installation and read-only acceptance

1. Back up the `cars` schema in the `inhousesystems` database. Verify that the latest GOLD publication includes `subs8_datepf` and `subs8_clidel`, and that CDB daily processing completes for that publication.
2. Provision both databases using [the database guide](../../README.md). Render the scripts with the target prefix. Apply `001_cdb_reference.sql` as the CDB owner after installing the CDB batch.
3. Apply `002_install.sql` as the Inhouse Systems owner. Refresh the `inhousesystems`, `pdpa` and `pdpa-cdb` copy sets for the same published run after CDB completes. The PDPA Job reads the two reference views using the CDB IAM login and calls the batch as `pdpa_batch_runner`.
4. Run `preview.sql` with a completed GOLD `publication` timestamp and the exclusive source `after_date`. Review account numbers and consent-row counts with PDPA operators. Joint results are counted by holder position and outcome. This runs inside `BEGIN READ ONLY`.
5. As owner, set `pdpa_daily.control.start_after_business_date` to the approved exclusive cutoff and set `enabled = true`. For the PDPA API release, initialise the derived joint lookup before deploying the updated Inhouse Systems service:

   ```sql
   BEGIN;
   SELECT pg_advisory_xact_lock(360, 4);
   DELETE FROM pdpa_daily.joint_applicant;
   INSERT INTO pdpa_daily.joint_applicant SELECT * FROM pdpa_daily.plan_joint_applicants();
   UPDATE pdpa_daily.control
   SET start_after_business_date = DATE 'YYYY-MM-DD', enabled = true;
   COMMIT;
   ```

Locally, the existing weekday GOLD scheduled task invokes PDPA after CDB. Set `PDPA_PROCESSING_DATABASE_URL` for the dedicated role in the private workspace `.local/pdpa-daily.env`. PDPA gets a separate log and retry flag. An optional owner dry-run does not invoke the scheduler or change any consent rows. For the EKS build and dispatch instructions, use `workbench_backend/deployment/gold-refresh/PDPA.md`.

## Monitoring

```sql
SELECT * FROM pdpa_daily.batch ORDER BY gold_run_id DESC LIMIT 10;
SELECT applicant_index, outcome, count(*)
FROM pdpa_daily.joint_applicant GROUP BY 1, 2 ORDER BY 1, 2;
SELECT gold_run_id, account_number, operation_id, jsonb_array_length(before_rows) AS removed_rows
FROM pdpa_daily.removal WHERE gold_run_id = 123;
```

Use `operation_id` to find the matching CARS audit events. Keep the same exact publication when retrying. If a newer publication has replaced it, finish CDB for that newer publication and let PDPA consume missing in-window events. A current publication with no CDB completion is rejected.

## Rollback

1. Run `005_disable.sql` on `inhousesystems`. It waits on the same advisory lock as the worker, so an in-flight transaction finishes before the disable takes effect. On Windows, moving the PDPA private settings file out of the active path stops the PDPA step while the other steps keep running. On EKS, re-render Gold without `-DispatchPdpa` and inspect any active coordinators or PDPA Jobs. Keep the other approved Gold render flags.
2. Review the affected batch and deleted account operations. In a controlled session as database owner, call `CALL pdpa_daily.restore_batch(123, 'verified-operator-subject');` for the newest unrestored batch. It restores the complete consent rows from the restricted snapshot and appends compensating `CREATE` audit events. It aborts if an affected account has current consent rows or a subsequent audit event. Reconcile such accounts manually from the snapshot and audit. A failure rolls back the entire compensation transaction.
3. Leave the original audit and event receipts in place. A restored event stays recorded so a scheduler restart cannot delete it again. To roll back the applicant display, restore the previous Inhouse Systems service image before removing any database objects. Retain the PDPA processing schema for receipt, audit and recovery history. Use the backup in an isolated database if manual reconciliation needs it.
