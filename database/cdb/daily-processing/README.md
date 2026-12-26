# CDB daily processing

GOLD publishes the inputs. PostgreSQL CDB owns the rules, business writes and
audit. The Windows GOLD task calls CDB after a successful publication. RWS and
CDB record their retry state independently. For EKS, the Gold Job dispatches a
separate CDB Job from a suspended CronJob template.

## Install and operate

1. Back up CDB and verify the audit triggers. Provision the IAM login and NOLOGIN roles using
   [the database guide](../../README.md). Apply the GOLD `008_subs8_specind2.sql` migration
   and publish a compatible GOLD run before installing CDB.
2. Run `000_gold_read_contract.sql` as the GOLD owner. In CDB, run
   `001_install.sql` as the database owner with psql. It includes the other SQL
   files and leaves processing disabled. Render every included SQL file with the environment prefix.
   Run the `cdb` copy set before verifying the projections.
   Existing installs can apply `006_scan_risk_indicators.sql` to update the
   shared risk classifier under the daily processing lock.
   To switch an existing install to customer category, reapply
   `000_gold_read_contract.sql` in GOLD and apply `008_customer_category.sql`
   in CDB after `007_third_party_outbound.sql`. The upgrade adds the source
   column and replaces the daily and outbound classifiers in one transaction.
   Verify `customer_category_code` is readable through both `gold.dim_account`
   and `cdb_daily.gold_accounts` as `cdb_batch_role` before enabling the job.
3. Grant the CDB Job access to both IAM logins, `gold_role` and `cdb_role`, with the environment prefix.
   The Job refreshes local copies as the owner, then selects `cdb_batch_runner` to call the procedure.
4. Choose the last reviewed compatible GOLD run as the opening checkpoint.
   To exercise the next run, begin a transaction as the database owner,
   update `cdb_daily.control` with `enabled=true` and the chosen
   `start_after_run`, and call
   `cdb_daily.run_after_gold(EXACT_PUBLICATION_TIMESTAMP, NULL)`
   as the runner. Check `cdb_daily.work_item` and `audit.all_history`, retry the
   same timestamp to verify `ALREADY_PROCESSED`, then roll back. Enable the
   control in a separate committed transaction when the results are approved.
5. Review each completed run in `cdb_daily.batch`. Group `cdb_daily.work_item`
   by `outcome` and `hold_reason`. Join its `operation_id` to `audit.all_history`
   for exact CDB changes. Existing History and Reports show the system actor
   under business activity. `WITH_EXCEPTIONS` commits eligible account changes
   and retains held accounts for review.

The batch uses the latest confirmed DATEPF date and catches up SUBS8 days after
its previous completed checkpoint. SPECIND2 is consumed by GOLD run range.
An exact GOLD publication is required and the native application account locks
are reused. Coverage is held when one of the three feeds does not reach the
DATEPF day. The feed has no independent completion marker to distinguish a
genuine zero-event day from delayed input. An already completed DATEPF window
is not rescanned for late corrections.

Corporate creation is manual. Related Joint accounts must have the same
complete set of trimmed applicant IDs. Existing IDs are kept. The batch uses
verified GOLD codes to reconcile account-level indicator reasons and the AML
and tax flags. It scans both indicator fields and ignores text or codes that
do not resolve to the scoped catalogue. Code-like fragments inside unrelated
words do not count as risks. Conflicting catalogue mappings still hold the
account for review. If there are zero recognised codes, the batch treats the
GOLD-driven risk reasons as empty. Other risk reasons and holder/person
assignments are retained. This change applies to future runs from the existing
checkpoint. Confirmed removals
archive the registry while retaining its profiles and history. A removal that
also affects a separately linked Third Party, Estate Trustee or DA is held.

## Third Party outbound file

Apply `007_third_party_outbound.sql` as the database owner to install the read-only export functions. The existing Windows GOLD scheduler invokes the shared batch exporter once CDB has completed the current GOLD publication. It writes `ThirdParty_AllClients_YYYYMMDD.csv` under `Dropbox/outbound/CDB`. The filename uses the Singapore publication date. The receipt also records the underlying GOLD business date and run ID. The export retries independently of CDB and PDPA. Its private receipt and checksum are under `.local/cdb-outbound`, with status logs in the GOLD refresh log directory.

The report preserves the 54 legacy column names and order, including `Appoinment_Date`, using a header and UTF-8 CSV. It emits one row per CDB authorisation on an open GOLD account. Migrated `UNRESOLVED` authorisations are included because the migration could not establish their status. Revoked, expired and archived entries are excluded. The output uses GOLD account, primary and joint holder, trader and client address details. Repeated CDB links, risks, relationships and access grants are aggregated per authorisation. The existing CDB static-data projection applies its GOLD and approved fallback rules to the Third Party. Appointment dates come from actual create audit or legacy source dates. UTrade fields only come from recorded grants. Missing values are blank.

For EKS, the [daily refresh package](../../../workbench_backend/deployment/gold-refresh/README.md) runs this same export from the CDB Job after the SQL batch commits. It writes the dated CSV under `outbound/CDB/` and a checksum receipt under `outbound/CDB/_runs/`. The CDB ServiceAccount uses its own S3 role. The Gold coordinator waits for the CDB Job, including file delivery, before starting PDPA.

To retry an unpublished file manually, run the following command from the workspace root with the completed publication date. The runner checks that the publication is still current before querying. A completed receipt prevents duplicate publication for that date. Stop future delivery by removing the outbound step from the local schedule and retain existing receipts for reconciliation.

```powershell
node workbench_backend/tools/data-import/local-cdb-outbound.js YYYY-MM-DD
```

## Rollback plan

1. Apply `005_disable.sql` to CDB. It takes the same lock as the batch, so an
   in-flight transaction finishes before the switch changes. The Windows GOLD
   task and RWS can continue. In EKS, remove CDB dispatch from the GOLD job and
   leave both downstream CronJob schedules suspended. To restore the original
   Windows orchestration, remove the CDB step and its private runner configuration
   after disabling CDB. Keep receipts, audits and the checkpoint.
2. Identify the affected run and inspect each exact before/after image:

   ```sql
   SELECT w.outcome,w.hold_reason,h.*
   FROM cdb_daily.work_item w
   JOIN audit.all_history h ON h.operation_id=w.operation_id
   WHERE w.gold_run_id=:run_id
   ORDER BY h.account_id,h.occurred_at,h.audit_id;
   ```

3. Repair newest affected operations first. Lock each account with the same
   application advisory keys, compare current rows with the recorded after
   images and check later audit events and references. Hold any account with
   an intervening edit or changed GOLD identity for manual reconciliation.
   Use a new `audit.operation` with the actual operator, affected run reference
   and reason, then set its ID as transaction-local `cdb.operation_id`.
   Reverse risk flags and reasons using the before images. Remove introduced
   reason UUIDs and restore removed reason UUIDs and remarks within the original
   scope. Restore a previously archived registry's prior status after checking
   current GOLD identity and links. For a batch-created registry, archive it
   under the existing lifecycle so audit evidence remains. If the batch added
   a profile to an existing registry, verify its dependent rows and reverse
   only the batch-created branch under its foreign keys. Review the effects in
   the same transaction before commit.
4. Restore the pre-install dump into an isolated database for comparison or
   disaster recovery. A full live restore needs an approved outage and a plan
   to preserve all later interactive CDB writes. Keep original and compensating
   audit entries when performing a selective recovery.

Re-enable only after reconciling the affected publication and agreeing the
restart checkpoint. Keep existing completion records to prevent replay.
