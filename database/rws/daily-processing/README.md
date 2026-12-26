# PostgreSQL RWS daily processing

The SUBS8 event source upgrade and validation steps are in [SUBS8.md](SUBS8.md).

Phase one, authorised 4 November 2026. All business logic runs in PostgreSQL in
`inhousesystems.rws_processing`; business records remain in `inhousesystems.rws`.
There are no application endpoints, Java/Node batch workers, startup migrations,
UI changes, PDPA changes or RWS notification publishers.

## Execution and access

After the Windows gold refresh task completes successfully, its server-side
PowerShell wrapper starts one disposable PostgreSQL client container and calls:

```sql
CALL rws_processing.run_daily_rws_from_gold();
```

Gold is scheduled for 10:00 Singapore time Monday-Friday. There is no separate
RWS clock schedule, five-minute polling or persistent scheduler container. RWS
runs once after gold succeeds, so source-refresh duration does not require guessing
a later start time. A failed gold import never invokes RWS. The procedure reads
the latest completed `gold_delta.runs` publication, checks all seven published
source counts against the local copies, and returns `ALREADY_PROCESSED` if that
publication is complete. No RWS database trigger is added to gold.

The Windows task retries failures three times at 15-minute intervals. If gold
succeeded and RWS failed, a nonsecret `rws-pending.json` marker makes same-day
retries call RWS only. On a subsequent day the chain refreshes gold first, allowing
fresh source data to become available while existing database receipts continue
to prevent duplicate successful processing. Gold commits are retained if RWS fails.
The task allows 165 minutes for preflight, the two-hour gold child timeout and the
30-minute RWS SQL timeout. No recurring retry/poll loop runs inside the container.

The RWS Job connects using the prefixed `inhousesystems_role` login. It refreshes the local Gold tables
and SUBS8 copies, then selects `rws_batch_runner` for procedure execution. The runner has no direct RWS
DML, internal-table SELECT or private-helper EXECUTE. The NOLOGIN owner `inhousesystems_batch_role`
owns the processing objects and PDPA’s `pdpa_daily` schema.

## Processing rules

The first BASELINE captures all existing source event fingerprints and occurrence
counts without changing RWS or writing its audit. Subsequent runs process unseen
events, including pending exceptions still present in gold. ETL timestamps,
surrogate fact IDs, source account IDs and is_active are excluded from the event
fingerprint. Duplicate identical occurrences are counted, not turned into multiple
RWS records. Events arriving with a date before the cutover are held for review.

`prepare_gold_reference` writes a persistent batch-scoped
`rws_processing.gold_account_reference`, replacing the EIP_SUBS8 staging role.
It includes older related accounts, not only today's add events. It stores the
limited identity/holder, status/category, demographic and market-link fields
required by the rules. Customer nationality and `residential_country` implement
the legacy customer-based definitions; account-first demographic fallback is not
used. Unknown PR remains unknown rather than being guessed as non-PR.
Copied dimensions are materialized once and joined locally in bulk. Hash-join
planner settings and work memory are scoped to this procedure only. Fresh stage
statistics are gathered before the downstream account-expansion queries. The live
full-reference preflight completed in 51.6 seconds, with its writes rolled back.

`daily_insert_accounts_from_gold` incorporates all three direct legacy calls and
both indirect multiple-account helpers:

1. Eligible individual/corporate seeds and older missing accounts for the same
   verified identity inherit the earliest valid existing acknowledgment.
2. Direct joint seeds and same-holder joint accounts inherit existing joint
   acknowledgment evidence; the date also propagates to missing individual holder
   accounts, matching the legacy joint path.
3. Joint accounts discovered from an individual seed require both individual
   holders in the working result and use the latest qualifying acknowledgment,
   matching that separate legacy path.
4. If no date can be inherited, new eligible records use the Singapore processing
   date, as explicitly requested. This never fills NULL dates on existing rows.
5. Remaining direct additions are recorded as exceptions. Intentional exclusions
   are distinguished from failures. No unbounded recursive holder expansion occurs.

New records use channel 4 and an unblocked default. Existing dates, channels,
operator remarks and existing manual/system block dates and reasons are preserved.
Eligibility retains ACTIVE/SUSPENDED (legacy not-closed), the CFD name/group/range
exclusions and verified identities. Unsupported, ambiguous and duplicate accounts
are held rather than truncated, merged or arbitrarily selected. More than two
distinct joint holders is an exception in this phase.

`daily_update_accounts_from_gold` handles code 01 NRIC NO. and verified special
code 15 ER ADDRESS 3 cases. The new identity must agree with the current unmasked
gold identity. The special `205`/`D`, SBL or designated name-prefix paths are
explicit; the legacy `LIKE '%'` condition is not reproduced. Conflicting identity
events without reliable ordering are held. Address lines 1/2 do not update NRIC.

`daily_block_accounts_from_gold` retains the actual legacy triggers for accounts
without an acknowledgment: 06/new1 with non-PR and overseas residence; 34/newY
with foreign nationality and overseas residence; 05/new1 with foreign nationality
and non-PR. Only fields required by a rule must be known. New blocks use the
processing date and an explicit mandatory reason. There is no automatic unblock.

`daily_close_accounts_from_gold` requires an unconsumed explicit delete event.
A missing gold account alone never closes an account. A delete contradicting a
current ACTIVE/SUSPENDED master is held for review. Historical CFD cleanup and
automatic reopening are not attempted.

Known account-level exceptions are withheld while independent valid accounts
proceed. Original snapshots include no-op targets and acknowledgment donors.
Apply rechecks them under the API-compatible account advisory locks, then takes
a finite table write lock. Unchanged records receive no audit/timestamp churn.
Mutations, source receipts and existing-format audit entries commit together.
Unexpected SQL/audit errors roll back the business subtransaction and retain a
FAILED batch with SQLSTATE only. Connection/timeout failures also roll back and
are visible in server logs. Original source user/date evidence is separate from
the actual `RWS Daily Refresh` system actor.

## Installation

1. Take a full custom-format inhousesystems backup; record SHA-256 and validate
   its archive listing. Keep it in a directory restricted to the user and SYSTEM.
2. Concatenate 001_schema.sql through 005_access.sql, in order, and run as owner
   using `psql -X -v ON_ERROR_STOP=1`. Installation is one transaction and starts
   with `enabled=false`. It refuses to overwrite an existing installation. Provision NOLOGIN batch roles with `rds-check.cjs` first.
3. Execute 006_account_index.sql separately (CREATE INDEX CONCURRENTLY).
4. Fill the `inhousesystems` and `rws` copy sets from the same Gold publication before baseline.
5. Run `CALL rws_processing.run_daily_rws_from_gold('BASELINE');` as the batch owner.
   Verify unchanged business counts and denied app-role execution.
6. Apply `026_gold_reference_retention.sql` before `011_enable.sql`. Follow the [jobs guide](../../../services/database_jobs/README.md) for dispatch and scheduling.

Owner preview and explicit apply:

```sql
CALL rws_processing.run_daily_rws_from_gold('PREVIEW');
SELECT batch_id,status,summary,error_code FROM rws_processing.daily_status ORDER BY started_at DESC LIMIT 10;
-- Review the selected batch's planned_change and exception rows securely.
CALL rws_processing.run_daily_rws_from_gold('APPLY','BATCH-UUID',NULL);
```

Prepare again if the publication, processing date, target or donor has changed.
The post-gold call prepares and applies current input automatically after activation.
The first business mutations await a later gold publication; baseline is not a
backfill of the accepted historical source differences.

## Rollback and recovery

Prevent new scheduled chains first:

```powershell
Disable-ScheduledTask -TaskName 'Workbench Gold Refresh (Local)'
```

Run 010_disable.sql as database owner. This also prevents calls from applying new
work even if the job is accidentally invoked. A running transaction must
finish or be cancelled/rolled back before reversing its committed result.

For applied batches, reverse newest first:

```sql
CALL rws_processing.reverse_gold_batch('BATCH-UUID','Reason for rollback');
```

Reversal validates every affected current snapshot BEFORE any reversal mutation.
It refuses if a record was manually changed, replaced or recreated after the batch.
It restores exact pre-batch business values and receipt counters, retaining original
audits and appending compensating rollback audit events. Repeated reversal is a
no-op. Unrelated manual/PDPA records are not reverted. A conflict requires manual
reconciliation, not forced overwrite or a blanket database restore.

Once all business-changing batches have been safely reversed/reconciled, execute
900_uninstall.sql. It refuses enabled processing or unreversed business changes.
It removes this installation's index, processing schema, copy checkpoint and grants. The DBA-managed roles remain. It does not drop rws, cars, gold or inhousesystems. It is intentionally
an owner-only operation and is not executed by the scheduler.

The full backup is the last-resort recovery source: restore to a NEW isolated
recovery database, reconcile the affected RWS records, and preserve later PDPA/
manual work. Do not restore over the shared live database as a first response.

## Monitoring and retention

Inspect `daily_status` for FAILED/WITH_EXCEPTIONS, the exception table for reasons,
the Windows task result, and `workbench_backend/.local/gold-refresh-logs/rws-*.log`
and `.stderr.log` for connection failures. The client returns failure for FAILED,
BUSY, DISABLED or unexpected statuses even when PostgreSQL exits without a SQL
error; APPLIED, WITH_EXCEPTIONS and ALREADY_PROCESSED are successful calls.
`WITH_EXCEPTIONS` still requires operator review. Logs do not contain client records or
credentials. No email alerts, UI exception queue or RWS outbox delivery is installed.

`026_gold_reference_retention.sql` installs automatic cleanup in `inhousesystems`.
When a batch becomes `APPLIED` or `WITH_EXCEPTIONS`, it prunes
`rws_processing.gold_account_reference` to the five most recently completed
batches that contain reference rows. A reversed batch counts by its original
completion time. Batches without reference rows use no slot, and the cleanup
protects `PREPARED` and `CAPTURING` snapshots. Source receipts, planned
before/after images, batch history and audit remain available for rollback and
troubleshooting. Five batches cover one normal weekday cycle when one batch
with reference rows completes each weekday.

On an existing install, take and verify a database or reference-table backup.
After applying `026_gold_reference_retention.sql`, a database operator with
access to `inhousesystems_batch_role` can trim existing history outside the RWS run window:

```sql
BEGIN;
SET LOCAL lock_timeout = '15s';
SET LOCAL ROLE inhousesystems_batch_role;
SELECT rws_processing.prune_gold_account_reference() AS rows_removed;
COMMIT;
```

Cleanup uses the same transaction lock as RWS processing. The initial cleanup
can delete several batches in one transaction. Later cleanup normally removes
one batch at a time. Monitor the relation and its autovacuum activity.

## Validation

`tests/integration.cjs` runs only against a disposable PostgreSQL 15 cluster with
synthetic gold/RWS/PDPA records, the Gold copies RWS refreshes before its batch, and one login per database.
It covers inheritance/fallback, related accounts, both joint paths, identity and
special market rules, all blocks, aliases, closures, exceptions, preview/stale
donors, missing publications, late history, ID reseeding, duplicate occurrences,
audit-failure rollback/retry, restricted roles, compensating reversal and uninstall.
Never use application credentials/data for fixture tests.

`tests/after-gold.ps1` tests orchestration with synthetic stage calls: gold failure
does not call RWS, success orders both stages, failed RWS retries skip gold,
next-day invocations refresh gold, check-only remains read-only and concurrent
chains are refused. `tests/one-shot.sh` tests client status/SQL failure exits in
an isolated networkless container with a mocked psql.

## This local installation

Installed and enabled on 4 November 2026 in local `search-db` only. No cloud or
application deployment was performed. On 5 November 2026, polling was replaced by
the gold task's post-success call. The original `rws-daily-scheduler` container is
retained stopped with restart policy `no`; it must not be restarted alongside the
chain. Disposable one-shot containers use Compose project `rws-daily-processing`,
service `rws-after-gold`. The real one-shot call returned ALREADY_PROCESSED using
the existing restricted password-authenticated role, without business changes.

Historical baseline: gold run 6, batch
`72466e00-18ea-4ca6-863b-33c266e9ee8e`, cutover date 2026-11-04. It accounted for
386,093 source rows as 360,480 distinct event fingerprints, retaining duplicate
occurrence counts. Live RWS remains 318,480 client rows and 508,795 audit rows,
with unchanged latest creation/update/audit timestamps. Full staging was validated
against 929,857 accounts (537,750 eligible) and rolled back. Its first inefficient
foreign plan was replaced with the tested bulk-read procedure before activation.

Private rollback material is under
`C:/Users/raynerchia/Documents/TROP/.local/rws-processing-20261104/`:

- `inhousesystems-before-rws-processing.dump`: full pre-installation backup,
  34,792,820 bytes; archive listing validated.
- `backup-manifest.json`: SHA-256 and pre-installation counts.
- `installation-manifest.json`: baseline and installed artifact checksums.
- `runtime/scheduler.env`: protected scheduler configuration path reference.
- `runtime/pgpass`: private job credential; never print or share it.

SHA-256 of the backup:
`96D2C1860399D260ED642B511E51DF4D9A2DE353C7B32D6D231D9D2BBBEE9363`.

Immediate local stop (from the TROP workspace), followed by the owner SQL disable:

```powershell
Disable-ScheduledTask -TaskName 'Workbench Gold Refresh (Local)'
Get-Content -Raw database/rws/daily-processing/010_disable.sql | docker exec -i workbench_appshell-search-db-1 psql -X -U workbench -d inhousesystems -v ON_ERROR_STOP=1 -f -
```

At installation there are no applied business-changing batches to reverse. Once
future batches apply, use the guarded reversal procedure newest first before
uninstalling. Compensating audit entries remain visible in existing action-based
reports under the `RWS Daily Rollback` actor. They are not deleted or concealed.
The first live business-changing daily batch awaits a new completed gold
publication; synthetic mutation and rollback cases have passed, but that first
new real publication has not yet been observed.

Scheduling-only rollback files, including the original task XML and six changed
files, are in `.local/rws-after-gold-20261105/`. Stop scheduled/running chains before
restoring those files and the task's old settings; only then restore the retained
container's `unless-stopped` restart policy and explicitly start it. Do not run
both scheduling methods.
Database schema, business rules, permissions and the business rollback procedures
were unchanged by this scheduling update.

## EKS preparation (10 November 2026)

The separate [EKS deployment package](../../../workbench_backend/deployment/gold-refresh/README.md)
now contains `gold-daily-refresh` and `inhousesystems-daily-processing` CronJobs.
Gold creates a Job from the suspended inhousesystems template after commit; its
exact expected publication is checked both by a metadata-only reader and by an
additive `run_expected_daily_rws_from_gold` SQL wrapper before calling the existing
master. The package contains the owner-run wrapper installation SQL for RDS.
It has not installed that wrapper locally or changed this Windows task, business
logic or the existing processing history. Follow the cloud runbook before enabling
either deployment; do not run local/cloud schedulers against the same databases.
