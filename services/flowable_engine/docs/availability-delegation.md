# Availability and delegation

For step-by-step usage, capabilities, limitations and troubleshooting, see the
[Availability & Delegation user and module guide](delegation-user-guide.md).

## Department availability for all users (2026-10-26)

Every authenticated user with access to Delegation can read colleagues' unavailable
periods in their current exact nonempty Entra department. Only the department period
list (/department-periods and /periods?department=true) is widened; it still excludes
self and scopes records before count/filter/order/paging, capped at25. No caller
role, ownerId or department parameter changes that scope. Missing/unverified
profile, directory errors or inconsistent department pages fail closed. My
availability remains independent of Graph. All writes stay persisted-owner-only;
reviewer-gated cross-owner metadata, attention, user lookup, audit/export, incoming
cover and individual-owner live subscriptions are unchanged. Public UI Department
availability is read-only for normal users too; Covering others remains reviewer-only.
No schema/config/new endpoint/timer/cache/dependency/platform change. Release only
Workflow Service with all saved overlays and its existing no-op migration gate,
then DEV mfe-delegation1.3.3 through existing branch/health guards. See ADR-017.
This supersedes the department-list reviewer gate
in the earlier owner/department and paging notes; it grants no audit or write access.

## Paged period tables (1.3.0, 2026-10-23)

DEV My availability and Department availability render compact tables, capped at
25 periods per page. Department opens all other owners in the authenticated viewer's
current exact department without a user-selection prerequisite. It is read-only;
successful empty results say `No records found`. Name, Period from/to and Status
filters apply together on Search, reset page0 and remain through paging. Dates
match overlapping periods on inclusive Singapore days; stored ends stay exclusive.
Status order is Active, Scheduled, Ended, Cancelled, then owner name alphabetically
and stable end/start/id ties. Future scheduled periods remain visible.

GET `/api/v1/delegation/department-periods` adds the current-department read using
the existing verified Entra/gateway boundary. Existing `/periods` response shape
is unchanged and adds optional `fromDate`, `toDate`, `status`, `search` filters;
both endpoints reject sizes above25. No old-server/global fallback is permitted.
Authorization and filters precede count/order/paging. Personal period reads remain
independent of Graph; department membership uses existing100-user directory batches
with continuation bounds, no per-row directory calls or cached authorization.
Populated pages use three DB reads: count, at most25 periods, and one cover-rule
batch. Read-only REPEATABLE_READ plus one captured instant aligns counts/status
and rule projections. No long browser transaction or new timer/cache/schema/index.
Loading, failed refresh/stale rows and Retry remain explicit; dirty owner edits
keep their original revision during refresh. Headers/actions use existing policy.

Release Workflow Service with the existing no-op MigrateApplication gate and all
five saved overlays, then DEV mfe-delegation1.3.0 only. Retain rollback images and
LAN/TLS/keys/Graph settings. No new host, credential, dependency, configuration,
background work or platform impact. No gateway/Case/Notification/SPA replacement.

## Owner-only management and department visibility (2026-10-22)

This policy supersedes the earlier supervisor create/edit/cancel behavior below.
Every user creates, edits and cancels only their own unavailable periods. Normal
users may also read colleague periods through the department table (2026-10-26
amendment above). Other-owner evidence reads remain restricted: supervisors
(`sup`/`supervisor`), HODs
(`hod`) and superadmins can additionally view other owners in their current exact
nonempty Entra department; that view is read-only. A superadmin's existing ability
to nominate cross-department cover for their own period remains separate.

Server enforcement covers periods, metadata, attention, user search, incoming-cover
periods, public audit/export and live invalidations. A supplied owner ID, period ID,
supervisor reason or privileged role never authorizes a cross-owner write. Updates
and cancellation check the stored owner as well as the existing revision guards.
Department search is filtered by Graph before paging with department/search-bound
continuations. Audit and incoming-cover count/order/paging use authorized owner IDs
before selecting rows; neither actor nor delegate involvement bypasses period
privacy. Existing immutable audit history stays in the database. Missing/unavailable
department evidence denies other-owner reads; own period-list reads need no Graph.
SSE uses current role/department checks on open and existing heartbeat/invalidation.

DEV Delegation1.2.0 replaces supervisor management with Department availability.
No create/edit/cancel form appears there. Normal users have no Covering others
navigation; its API also cannot expose another owner's schedule. Task cover and
delegated task decisions still follow their existing runtime policy.

Attention distinguishes loading, successful empty, initial failure and a failed
refresh of retained data. Retry targets the selected owner's attention query;
the existing visible60s/focus/live refresh and backend cover retries remain.
Save/cancel displays a non-dismissible native processing modal, disables the
workspace and captures mouse/keyboard activation through command and refresh.
Escape, repeated submit and shell clicks cannot dismiss it. Confirmed failures
retain entered values; uncertain outcomes ask users to refresh/check status before
retrying. OS/browser force-close cannot be blocked or cancel an accepted write.
Dirty edits retain their original revision across background refresh, so a stale
save conflicts instead of overwriting another update.

No schema, dependency, credential, configuration, host or new background work.
Release Workflow Service with all existing overlays and MigrateApplication's
no-op gate, then DEV mfe-delegation1.2.0 only. No platform impact.

2026-10-22: current RBAC superadmin may nominate across departments, retaining all
enabled Singapore Member/shared-group/availability checks. V21 records the
authorizer; runtime and decision checks require that actor to retain superadmin.
Other users remain restricted to the owner's exact department. Live invalidations
refresh the module; the 60s due-period/expired-lease fallback and exact action-time
expiry checks remain. See [RBAC/live integration](workflow-cases-live-rbac.md).

## Current start and one-minute defaults (2026-10-21)

Delegation1.1.4 defaults a new timed period to the current Singapore minute and
ends one minute later. Changing the start date/time resets the end to one minute
later, including the next date at23:59. Users can then adjust the end manually.
Existing periods keep saved times when opened for editing. All day and its
user-authored description remain unchanged. No extra background requests.

New precise saves accept the current whole minute; earlier minutes/prior dates
remain invalid. The server repeats this check after eligibility/locking, so a
stale default cannot create a period that already ended. Existing active-period
start edits and exact expiry remain guarded. Release Workflow Service first with
the existing V20 gate, then mfe-delegation only; no schema/platform/config changes.

## Pending-task audit display (2026-10-21)

Audit history and its CSV show events for currently pending, active Flowable
tasks, including cover that Needs attention. Completed/cancelled/suspended and
missing tasks, and period/rule configuration without a task, are omitted from
display/export. Every original event remains stored unchanged, including raw
IDs and before/after snapshots. Multiple genuine events for the same pending
task remain history; filtering does not rewrite or collapse evidence.

Task liveness comes from public TaskService queries, not historical outcome or
eventually updated delegation transfer status. Only authorized, filter-matching
audit task IDs are resolved, in batches of 200. The resulting membership applies
before count, global Singapore/status sorting and paging in the same read-only
repeatable snapshot; CSV shares it. Internal unfiltered history supports retained
evidence/as-of date reads, with no public all-history option. No new background
loop, cache, ledger, schema or platform configuration. Release Workflow Service
first with the existing no-op V20 gate and all overlays, then mfe-delegation1.1.1.

## Timed periods and economical reconciliation (2026-10-21)

The current UI1.1.0 supports All day or minute-precision start/end fields in
Asia/Singapore. All-day dates remain inclusive; precise windows are [start,end).
Adjacent windows are allowed. New precise starts must be the current minute or later; retain
an active period's original start on edits. An exact-time period is edited with
times; older date-only edits are rejected. Metadata periodTimes gates creation.

V19 adds starts_at/ends_at TIMESTAMPTZ and all_day, preserves old midnight-to-next-
midnight instants and retains date-only fields for compatibility. PostgreSQL V20's trigger
keeps old all-day writers consistent but prevents date-only changes to a precise
window. Existing migrations/audit rows are untouched. Audit projections add
periodStartsAt/periodEndsAt from the as-of lifecycle snapshot, never today's dates.
Old snapshots retain their original day-only meaning. CSV shape and audit day
filters remain unchanged; new snapshot values include explicit +08:00 timestamps.

Workflow Service Hikari connections run SET TIME ZONE 'Asia/Singapore'. PostgreSQL
still stores timestamptz as an absolute instant; zone_id records Singapore and
the connection determines display. External DBeaver/psql sessions can use:

```sql
SET TIME ZONE 'Asia/Singapore';
```

No RDS-wide parameter, database or role setting is changed. Hibernate's explicit
instant handling is retained; timestamps are not offset by adding eight hours.

Task create/assign/complete and period saves/cancellation persist actual work.
After-commit wakeups accelerate processing, with60-second fallback for due
periods, pending retries and expired leases. Each transition enumerates25-row
task pages in a repeatable-read snapshot before assignments run. Stable tasks
are no longer requeued every15 seconds. No Graph call, work receipt or business
audit is created for an unchanged periodic check. New/changed assignments and
every delegated decision still require directory eligibility. Exact expiry is
checked again after directory calls. Return/cancellation reconciliation can lag
up to the fallback interval plus processing; authority expires immediately.

Recording, cancelling or ending a nominee's absence requeues affected cover
periods. Transient required-operation failures retry with increasing delay capped
at15 minutes; permanent eligibility failures stay Needs attention until corrected.
Existing verification-recovery audit semantics apply when a real blocked operation
recovers, rather than through routine directory polling.

Pending work coalesces via a generation counter, preserving events arriving during
processing. Leases coordinate replicas and stale leases cannot settle replacement
work. Cleanup runs hourly, deleting at most500 DONE receipts older than24 hours
since completion; DELEGATION_WORK_RETENTION_HOURS supports1–720. Pending work and
audit are retained. Delegation alert fallback also defaults to60 seconds. UI
Attention refresh uses60 seconds while visible, plus command/focus refresh.

Release Workflow Service with the V19/V20 gate, then mfe-delegation1.1.0 only. Local
overlay enables times; dev chart leaves DELEGATION_PERIOD_TIMES_ENABLED=false
until all serving replicas are upgraded. Do not restore a date-only runtime
after timed records exist. New deployment impact is V19/V20 and existing-service
settings; no new AWS resources, ports, credentials or Graph permissions. See
[ADR-020](decisions/ADR-020-timed-delegation-event-work.md).

## Existing cover verification recovery (2026-10-20)

Cover lasting several days creates no daily assignment event. Routine successful
checks of the same active task/rule/period/delegate are silent. A failed check
records TASK_COVER_BLOCKED / NEEDS_ATTENTION once while blocked; it does not move
the task back from the delegate. Decisions remain blocked until revalidated.

After eligibility and live assignment/scope checks succeed, the same recorded and
current delegate restores the transfer to ACTIVE under the existing participant
locks. Record TASK_COVER_VERIFIED / SUCCEEDED once for that recovery, with status
NEEDS_ATTENTION -> ACTIVE and the same effectiveAssignee in both snapshots. The
summary explicitly says the assignment was unchanged. Do not repeat setAssignee,
TASK_COVER_APPLIED, TASK_DELEGATED or the Task assigned for cover alert. A later
distinct outage may have its own blocked/recovered pair; stable polling is silent.
The existing UI can display the action/summary/status and readable snapshots.

If the first assignment failed and the owner still holds the task, recovery makes
the actual assignment and records/notifies once. Changes of scope/rule/nominee
retain their existing assignment path. Explicit independent reassignment wins;
TEST exclusion, cancellation/expiry and decision-time eligibility remain intact.
Existing historical duplicate events remain evidence and are never deleted;
the pending-task display projection above controls their page/export visibility.
Release Workflow Service only with all saved overlays and the existing migration
gate. No new schema/configuration/dependency or platform impact.

## Status wording and global audit order (2026-10-20)

Audit list and CSV sort by Singapore calendar day descending, rows with a native
CASE number first within each day, then ACTIVE -> NEEDS_ATTENTION -> SUCCEEDED ->
RETURNED -> SUPERSEDED -> APPROVED -> REJECTED -> REVIEWED -> CLOSED -> SKIPPED.
Unknown status values follow. Within equal day/case-presence/status, exact event
time and immutable id descend. This is a global server order before paging, not
a browser reordering of the current page. Row counts and personal/supervisor
authorization retain the same filters.

Only days intersecting the requested page are classified. Their distinct stored
root/execution IDs are resolved in batches of 200 through public Flowable history,
including child-to-root ancestry; missing history stays non-case/unavailable and
case-looking API/test keys never establish case ownership. Request-local context
is reused for displayed rows. A read-only repeatable-read transaction keeps count,
day selection, native classification and final page consistent. No new registry,
schema/index, data rewrite or row locks. Existing period-date projection remains.

DEV UI1.0.14 labels the column/filter Status and All statuses; dropdown options
follow that priority. CSV uses Status in the former Outcome header position.
API JSON/filter outcome and raw stored values remain unchanged for compatibility.
Release Workflow Service first, then mfe-delegation only with existing overlays
and migration gate. No platform impact or gateway/Case API/Notification release.

## Readable audit detail and historical period (2026-10-20)

Audit JSON adds optional periodFromDate/periodToDate for the schedule saved when
the event occurred. An indexed read-only join selects the latest same-period
PERIOD_CREATED/UPDATED/CANCELLED snapshot at/before the audit (occurred_at,id),
after existing authorization/filtering/paging. Later date edits do not change an
older task event's range. Missing snapshots leave dates null rather than using
the live period. All audit IDs, raw before/after values, append-only storage and
the existing CSV columns are retained; no data rewrite or new schema/index.

DEV mfe-delegation 1.0.8 shows only Original user and Delegate names, Period set
(inclusive Singapore dates) and Task name in the responsive detail card. It hides
raw JSON and technical IDs. Table context/filter/export remain available. Old API
responses fall back to dates in their own saved snapshot, otherwise an unavailable
label; missing names never fall back to identity IDs. Release Workflow Service
before the UI, retaining all overlays/migration gates. No platform impact.

## Workflow tests and case context (2026-10-20)

Automatic cover excludes native root TEST executions, including tasks inside
reusable workflows. This check runs before Graph eligibility reads. A configured
cover that would apply records `TASK_COVER_SKIPPED_TEST`, outcome `SKIPPED`, reason
`TEST_EXECUTION`, with an explicit explanation. The existing indexed audit and
owner lock deduplicate one skip per task/unavailable period across retries and
replicas. Skips generate no failure alerts. Unassigned queues remain unclaimed.

For pending tasks covered before this rule, reconciliation removes automatic
cover and returns the task to its recorded original assignee only if its current
assignment still matches the recorded delegate. An explicit reassignment remains
intact. Completed tasks and old audit events are not rewritten. Existing Entra
authentication remains required; test tasks can resume their ordinary test
actions after legacy cover is removed. Real CASE and API delegation is unchanged.

Audit reads add optional `executionOrigin` and `caseNumber`, resolved through the
native root history after existing authorization/filtering/paging. Root lookups
are cached within the read. Only CASE origin with an explicit reference supplies
the root business key as case number. TEST/API keys that look like case numbers
are not relabelled. Missing history leaves an unavailable context, retaining the
row. Raw business keys remain unchanged. CSV appends Execution origin and Case
number with the same filtering and formula protection. The independent audit UI
adds a Case number column: real number, Workflow test, Not a case, or Unavailable
for old/missing metadata; configuration events show Not applicable.

No migration, new configuration, dependency, route or platform change. Release
Workflow Service then mfe-delegation1.0.5, retaining the existing no-op migration
gate and all Compose overrides, including local group voting/publisher/auth.

Base group-voting tasks are excluded from automatic cover and cannot be claimed,
reassigned or delegated. Their distinct eligible-member snapshot must remain
intact; only the validated assigned voter can decide. Ordinary task delegation
is unchanged. See [group voting](group-voting.md).

DEV/EKS delegation now uses independently validated Entra access tokens, with
DELEGATION_AUTH_MODE=entra in both backends. No recovery Secret is required for
delegation. Follow [authentication setup](delegation-eks-trust.md) and ADR-018.
Existing recovery/publisher key files are preserved; their separate operations
still require their credentials. Database migration gates remain unchanged.

Phase 1/2 extension, 2026-10-16. User interface: independent DEV Workbench `mfe-delegation`, mounted at `/my/availability`. Workflow Service owns availability, cover policy, task transfers and audit. Case API and shared Notification are unchanged.

## Selection and dates

User candidates are ordered by Entra displayName ascending before cursor paging, including search results. Supervisor user search already uses the same name ordering. Do not sort only a loaded page or fetch all directory users into the browser. Continuation tokens remain bound to the complete query, including ordering; start a fresh search after an ordering change. This uses the existing Graph advanced-query/count/eventual-consistency contract documented by [Microsoft](https://learn.microsoft.com/en-us/graph/api/group-list-transitivemembers?view=graph-rest-1.0).

An enabled internal Entra Member with country exactly `Singapore` can save unavailable periods without arranging cover, regardless of pending tasks. Missing department or a group lookup failure does not prevent saving absence. All-day dates are inclusive calendar days in `Asia/Singapore`; activation starts at midnight on From and ends at midnight following To. Timed periods use an inclusive start and exclusive end to the minute. New periods cannot be backdated or overlap another non-cancelled period for that owner. Edits require the current revision.

Optional cover selects one primary delegate for each saved Entra group scope, up to ten scopes per period. Both accounts must be enabled Members, have country `Singapore`, have the same exact nonempty department, and belong transitively to the selected group. All readable groups the owner belongs to are available; there is no additional approved-group whitelist. Save snapshots stable group ID/name, department, owner and nominee identity. Disabled/guest/foreign-country accounts, self-selection, different departments and overlapping nominee absences are rejected server-side. Directory outages are errors rather than empty eligibility results.

The current scope covers the owner's directly assigned APPROVAL and REVIEW tasks, including tasks created or assigned later and tasks in reusable child processes. It does not claim an unassigned candidate queue, change approval counts/deadlines, automatically decide, or create new RBAC permissions. One task cannot be assigned to several people. If saved scopes nominate different people and the task cannot be resolved unambiguously, cover pauses with NEEDS_ATTENTION. The supervisor changes the saved cover to a consistent eligible nominee or cancels it; a reason is mandatory when acting for another user. There is no recursive delegation chain. Existing independent reassignment is retained.

Automatic cover excludes tasks that declare `app:delegatedService`, including PIF Verify Order and Correct Order tasks completed through the TR portal. Users and supervisors receive `403 TASK_SERVICE_BOUND` if they try to claim or reassign a delegated approval or review.

The Cases API refuses a cover delegate’s actions on external cases. For service commands, the owning application checks its own permissions and Workflow Service checks the current task assignment. The source application handles their task actions.

For already-assigned tasks retaining candidate-group links, match saved scopes against the task's Entra group object IDs (raw UUID or canonical tenant-qualified group identity). Several departments/groups can therefore nominate different delegates when task groups distinguish them. Legacy non-Entra group names require explicit mapping before they match a scope. A named assignment without any group link uses the saved cover only when its nominee is unambiguous; conflicting nominees pause instead of guessing a task's department.

Recording a new absence while already nominated as someone's delegate is allowed. It records a conflict, alerts affected people and blocks the covered action until replacement cover is arranged. Eligibility is checked during processing and again at the decision boundary. Expiry, cancellation, retired rules and new unavailability revoke delegated authority immediately even before the background worker returns unfinished tasks to their original assignee. Completed decisions are never reversed.

## Security and durability

Browser requests use the authenticated Workbench Gateway, which forwards the Entra user access token. Workflow Service validates it independently, derives the canonical `entra-<tenant>-<object>` actor and reads current roles from Workbench RBAC before replacing forwarded identity headers. Workbench `superadmin` grants supervisor authority. Ordinary approval reassignment restrictions remain in place. See ADR-018 for token validation and rollout constraints.

Migrations V15 and PostgreSQL V16 add independent availability/rules, transfer projection, participant locks, leased task work, append-only audit and alert outbox. Actor/profile lookups happen before save locks. Sorted participant row locks serialize overlapping saves and cover/absence changes. Flowable assignment, transfer state, successful decision audit and outbox writes share their successful command transaction. All engine access uses public Flowable APIs.

The scheduled worker captures task intents transactionally and reconciles existing assignments in bounded pages. Work uses PostgreSQL SKIP LOCKED, expiring leases and idempotent state checks, so replicas can recover interrupted work. Due periods are scanned five at a time, tasks/transfer checks in batches of 25 and claimed work in batches of 20. Reconciliation is eventual; polling/checkpoints retry changes and directory failures. No strict transfer latency SLA is claimed. Operational DONE work can be removed after seven days; audit is never removed by that cleanup.

Personal alerts use a separate private `/api/notifications/internal/delegation` intake on the existing Java Workbench inbox channel, with durable per-recipient receipts. Retries after Clear all do not resurrect delivered messages. Source alerts contain server-derived recipients; browsers cannot publish. Shared Notification/email is not involved.

## Retrieving evidence

The Audit tab uses the global Singapore-day/case-presence/status order described above, then exact timestamp and immutable sequence descending. Search by person name/event description, exact original user or delegate identity, period ID, task ID, execution/root execution ID, case business key, action, outcome and Singapore date range. Personal reads include events where the viewer is owner, delegate or actor; supervisors can search all records. Export applies identical authorization and filters, rejects more than 5,000 rows and protects CSV cells from formula interpretation.

Each event includes an immutable event UUID, UTC timestamp (displayed in Singapore time), actual actor ID/name, original user ID/name, nominee ID/name where applicable, period/rule IDs, task name/ID, child/root execution IDs, recorded business key, trace ID, reason, plain-language summary and before/after values. Cover-rule events retain the selected group ID/name and department. Task outcomes explicitly say who acted on whose behalf. The business key is shown as recorded; it is not inferred to be a case number. No full workflow XML, process variables, credentials or exception stack is stored in audit. PostgreSQL rejects audit UPDATE, DELETE and TRUNCATE.

Reads: `/api/v1/delegation/metadata`, `/candidates`, `/periods`, `/covering`, `/attention`, `/audit`, `/audit/export`; supervisor person lookup `/users`. Commands: POST `/periods`, PUT `/periods/{id}`, POST `/periods/{id}/cancel`. All require the configured authenticated channel: Entra tokens in DEV/EKS, or the explicit legacy gateway-key mode. Attention is a bounded 100-row personal/selected-user projection; audit provides durable searchable history.

## Local release and platform impact

Build/test Workflow Service and the standalone MFE separately. Runtime Flyway remains disabled. Build the service image, then run the existing `tools.MigrateApplication` gate before replacing the service:

```powershell
$files = @('-f','docker-compose.yml','-f','deployment/compose.case-notifications.local.yml','-f','deployment/compose.delegation.local.yml')
docker compose @files build workflow-service
docker compose @files run --rm --no-deps --entrypoint java workflow-service '-Dloader.main=com.uobkh.workflowplatform.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose @files up -d --no-deps --no-build workflow-service
```

Retain rollback images and the existing publisher/key mounts. The additive migrations can remain on rollback; do not undo audit history. New feature defaults off outside the local delegation override. Roll back or cancel active cover deliberately before disabling enforcement; do not disable the service while delegated assignments remain active.

Platform impact: one static MFE service on internal port 8080, gateway asset proxy and initial shell nginx forwarding, module registry entry, feature/authentication settings, optional recovery key mount, gated V15/V16 migration, database-backed workers and the existing private inbox publisher dependency. No new public browser origin, token store, case API dependency or email service is added. Cloud rollout is not performed: it must supply the MFE Deployment/Service/routing and network rules for gateway-to-MFE, Workflow-to-gateway and existing Graph HTTPS egress plus tenant-specific login.microsoftonline.com signing-key HTTPS egress (3-second connect/5-second read timeout), preserve private keys/publisher configuration, and run the migration gate. Batches are bounded and dates use explicit zone; workers persist no durable local files. Graph advanced-query relationship reads use ConsistencyLevel eventual and count; membership changes may take time to appear in Entra's query index.

Future business-specific separation-of-duties, monetary approval limits and responsibility catalogues need explicit policy integration; matching directory scope is not a substitute for those controls. See ADR-017.
