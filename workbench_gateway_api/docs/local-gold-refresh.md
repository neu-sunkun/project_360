# Local gold refresh schedule

Windows Task Scheduler task: **Workbench Gold Refresh (Local)**.

- Schedule: **10:00 Singapore time, Monday-Friday**, including weekday public holidays.
- First eligible run on initial installation: the following day, so installation
  does not unexpectedly start a missed refresh today.
- Account: the registering Windows user, limited privileges, interactive logon.
  Remain signed in; a locked desktop is fine. No Windows password is stored.
- The machine must be on and Docker Desktop plus the local gold container must
  be running. Sleep wake-up is requested but depends on Windows/hardware policy.
- Missed starts run when available. Catch-up can occur outside the normal weekday
  10:00 slot; it is not a guarantee of replaying every missed day.
- Failures retry up to three times, 15 minutes apart. Another scheduled instance
  is ignored while one is running. The server wrapper serializes the gold/RWS
  chain; the importer also retains its database advisory lock.
- After gold succeeds, the server wrapper calls RWS processing once in PostgreSQL.
  There is no five-minute RWS polling or persistent RWS scheduler container.
- After a successful RWS run, the same local job checks
  `Dropbox/inbound/RWS/UTRADE_EIP.csv.YYYYMMDD` for the current Singapore date.
  A missing file is logged as `NO_FILE`. Use the dated replay command below for a late file.
- The RWS job then publishes `EIP_clients.csv` and `USG_ERPT_FEIPFLG_YYYYMMDD`
  to `Dropbox/outbound/RWS`. Publication uses the completed RWS snapshot for the
  current Singapore processing date. `NO_FILE` allows export to continue.
- A failed gold refresh never calls RWS. If gold succeeds but RWS fails, the wrapper
  retains `rws-pending.json` in the log directory. Same-day task retries skip gold
  and retry only RWS. A new day's invocation refreshes gold first, so an older
  pending RWS attempt cannot indefinitely block fresh source data.
- The Node child has a two-hour timeout; RWS has a 30-minute SQL timeout. The
  Windows task limit is 165 minutes to accommodate both stages and preflight.
- No automatic Docker startup or container restart, and no email/desktop failure
  notifications, are configured. Check the task result and log files.

## Files and local-only target

The task calls `scripts/Invoke-LocalGoldRefresh.ps1`, which invokes
`tools/data-import/local-gold-refresh.js` with the installed Node executable,
then `scripts/Invoke-LocalRwsProcessing.ps1` only after a successful gold refresh.
The latter starts a disposable `rws-after-gold` PostgreSQL client container and
calls `rws_processing.run_daily_rws_from_gold()` using the restricted
`rws_batch_runner` role. All RWS business logic remains in PostgreSQL; application
services and browser endpoints do not invoke this chain.
The runner reads the Git-ignored `.env.gold-refresh.local`; there are no passwords
in its arguments or the scheduled-task definition. It rejects non-loopback
PostgreSQL hosts and databases other than `gold`, so this entry point cannot
accidentally refresh RDS. The current verified target is `127.0.0.1:5435/gold`.

Each run checks dependencies, authenticates to local gold with a read-only session,
checks the existing sync metadata, and authenticates to Redshift using `SELECT 1`.
Only then does it run the existing `migrate-client-data.js --gold` action. No setup,
PDPA import or application-runtime changes are performed by this task. Like the
existing importer, Redshift TLS is enabled but certificate verification remains
disabled; that importer hardening is not implemented by this scheduling change.

Logs are in `.local/gold-refresh-logs`:

- `refresh-<UTC timestamp>-<pid>.log`: importer progress and result for each started refresh.
- `latest.json`: most recent started refresh's final status and log path.
- `failures.log`: preflight/runner errors, including unavailable databases.
- `rws-<UTC timestamp>-<pid>.log` and `.stderr.log`: one-shot RWS status, UTRADE
  file outcome, outbound publication and client failures. `FAILED`, `BUSY`, `DISABLED`, unexpected
  statuses and SQL failures give a nonzero task result; `WITH_EXCEPTIONS` is
  completed RWS processing requiring review. UTRADE and outbound failures use
  the same pending state for retry. A retry after RWS already applied skips its writes.
- `cdb-<UTC timestamp>-<pid>.log` and `.log.stderr`: CDB starts, completions
  and errors for each step. Look at the `step`, `code` and `reason` in the failure
  record. Once the GOLD publication is pinned, records carry its run ID, business
  date and timestamp. Database errors include SQLSTATE and routine/line when
  available. A coverage failure also lists feeds that did not reach the business
  date when the read-only coverage check succeeds.
- `pdpa-<UTC timestamp>-<pid>.log` and `.log.stderr`: downstream PDPA refresh
  diagnostics in the same format. `cdb-outbound-<UTC timestamp>-<pid>.log` records
  the Third Party file publication and checksum.
- `rws-pending.json`: nonsecret retry state written after gold succeeds and removed
  after all downstream stages finish. `refresh-chain.lock` serializes wrapper invocations.

If preflight fails, no importer starts and `latest.json` may still describe the
previous refresh; check `failures.log` and Task Scheduler too. Logs are not
automatically pruned. The authoritative successful publication record remains
`app_meta.source_sync` in the local gold database.

If the CDB connection drops during the procedure call, check `cdb_daily.batch`
for the logged GOLD run ID to see whether it committed. If the process exits
without a failure record, the last `started` step in the main log and the
Windows Task Scheduler result show where to resume investigation.

## Check without refreshing

From the backend repository root:

```powershell
./scripts/Invoke-LocalGoldRefresh.ps1 -NodePath (Get-Command node.exe).Source -CheckOnly
Get-ScheduledTask -TaskName 'Workbench Gold Refresh (Local)'
Get-ScheduledTaskInfo -TaskName 'Workbench Gold Refresh (Local)'
```

The first command uses read-only checks; it does not run the importer or call RWS. Confirm the
Node path saved in the task if Node is moved or reinstalled. Changes to repository
location also require explicitly replacing the task's saved action paths.

## Pause, resume, or manually refresh

```powershell
Disable-ScheduledTask -TaskName 'Workbench Gold Refresh (Local)'
Enable-ScheduledTask -TaskName 'Workbench Gold Refresh (Local)'
# This DOES perform a real refresh:
Start-ScheduledTask -TaskName 'Workbench Gold Refresh (Local)'
```

Disabling prevents future scheduled starts, not a running refresh. Before stopping
a running task, inspect its state and consider whether publication has committed.
Do not remove Docker volumes or database tables to stop a scheduled job.

To retry RWS alone after investigating a failure, without importing gold:

```powershell
./scripts/Invoke-LocalRwsProcessing.ps1
```

This also provides the manual call after a deliberate import using the underlying
Node tools directly. Automatic chaining applies to the scheduled PowerShell entry
point, not every possible SQL/import command. Duplicate successful calls are safe:
the procedure returns `ALREADY_PROCESSED` for an already completed publication.
The gold `latest.json` file describes the gold stage only; inspect the Windows
task result, RWS log and `inhousesystems.rws_processing.daily_status` for RWS.

## UTRADE file intake and exception history

Install `deployment/gold-refresh/rws-migrations/023_utrade_import.sql` in local
`inhousesystems` before enabling the file stage. The runner uses its existing
PostgreSQL identity and the same disposable local client. The default file has
six positional, headerless CSV fields. The importer retains the source fields
and the actual load timestamp. Its acknowledgment date is `LBUSDT` from the
successful Gold/RWS publication for the date in the filename. Historical replays
use the archived publication for that date and current Gold/RWS account lookup.

`rws_processing.utrade_import_status` lists the file date, Gold run, LBUSDT and
row counts. `utrade_import_row` contains the staged records and
`utrade_import_exception` contains one result per staged row missing from RWS.
An account found in Gold receives the linked primary customer ID as reference
information when usable. The exception step writes only its own processing tables.

To replay a late or historical file already placed in `Dropbox/inbound/RWS`, run
the script from the backend repository. The date is the filename date in
Singapore. The matching Gold/RWS publication must already exist.

```powershell
./scripts/Invoke-LocalUtradeImport.ps1 -FileDate '2026-11-30'
```

A replay of identical bytes returns `ALREADY_IMPORTED`. A different file with
the same date returns `FILE_CHANGED` and preserves the original receipt for
review. To roll back the integration, remove the UTRADE stage call from
`Invoke-LocalRwsProcessing.ps1` and retain the private staging tables for review.

## RWS outbound delivery

Install `deployment/gold-refresh/rws-migrations/024_outbound.sql` in local `inhousesystems`
before enabling delivery. RWS owns the definitions under
`deployment/gold-refresh/rws-outbound`. The shared runner lives in
`services/shared_services/batch-export`. Both queries run against the same
read-only snapshot. `WITH_EXCEPTIONS` remains a completed RWS batch.

- `EIP_clients.csv` is a headerless, 11-column RWS snapshot in Windows-1252.
  Acknowledgment and block dates are written at midnight Singapore time because
  those database fields store calendar dates. Remarks retain their full length.
- `USG_ERPT_FEIPFLG_YYYYMMDD` has one unique, seven-digit account number per
  CRLF line. The filename is extensionless and uses the Singapore run date.

The runner validates both files before delivery, then replaces each file
atomically. `.local/rws-outbound/rws-outbound/YYYY-MM-DD` holds the snapshot,
checksums and row counts. A completed receipt returns `ALREADY_PUBLISHED` on
retry. An unfinished delivery resumes from the prepared snapshot.

To retry only delivery for the current date after RWS and UTRADE have completed,
run `./scripts/Invoke-LocalRwsOutbound.ps1` from the backend repository. To
disable publication, remove the outbound stage call from
`Invoke-LocalRwsProcessing.ps1` and preserve the files and receipts for review.

To install on a fresh local checkout after preparing its ignored operator config
and installing importer dependencies, run
`scripts/Register-LocalGoldRefresh.ps1` under the desktop user. It checks the Windows
Singapore time zone and refuses to overwrite an existing task. `-WhatIf` validates
the definition without registering it. The installer does not run a refresh.

The separate EKS package in `deployment/gold-refresh` now prepares one gold
CronJob and one completion-triggered inhousesystems CronJob (10 November 2026).
That cloud package does not change this local Windows scheduling chain.

## Client source tables (4 November 2026)

The existing `--gold` importer now includes `dim_account_marketinfo`,
`fact_client_add`, `fact_client_change` and `fact_client_delete` alongside the three
dimensions. Subsequent runs of this local task refresh all seven tables from one
Redshift transaction and publish them in one PostgreSQL transaction. Each table
is checked against its source row count and a complete, order-independent value
fingerprint before publication. Redshift's corrected market-information IDs are
now imported unchanged. One read-only validation checks the account relationship
against the newly imported account dimension: exact `acctno = account_number`,
one parent per market row, and the same nonnull `account_id`. A mismatch rejects
the refresh rather than repairing source data. The temporary remapping pass and
repair command were removed after the upstream fix was verified. Existing live
table identities and complete source checksums are retained.
The `app_meta.source_sync` gold marker records all seven table counts; the existing
gold delta trigger continues to run on the same successful publication.

The importer itself copies source data only. Since 5 November 2026, the scheduled
server wrapper follows a successful import with one RWS processing call; this can
create/update/close RWS records and write RWS audit entries under the approved
daily-processing rules. PDPA records are not processed by this chain.
The existing `inhousesystems.gold` SELECT-only links are extended by the owner-run
SQL under `database/gold-client-sources` in the TROP workspace. No new credentials
or runtime Redshift dependency are introduced.

Reference: [Windows task settings](https://learn.microsoft.com/en-us/powershell/module/scheduledtasks/new-scheduledtasksettingsset).

## Scheduling rollback (5 November 2026)

The pre-change task XML and orchestration files are saved privately under
`C:/Users/raynerchia/Documents/TROP/.local/rws-after-gold-20261105/`.
To stop automatic RWS writes, disable RWS with `database/rws/daily-processing/010_disable.sql`
as database owner and disable the Windows task while investigating. This prevents
new calls from applying changes; it does not cancel an already-running transaction.
The previous polling container is retained stopped with restart policy `no`.
Do not start it while the post-gold chain is enabled. To restore the previous
scheduling, stop active chain invocations, restore only the six saved source files,
restore the task's original execution limit/description from its XML, then restore
the retained container's restart policy with `docker update --restart=unless-stopped rws-daily-scheduler`
and explicitly start it. Re-enable processing only when intended.
No business data needs to be restored for a scheduling rollback. Applied batches
retain the guarded reversal plan in the RWS daily-processing runbook.
