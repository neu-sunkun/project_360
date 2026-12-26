# Case API and Case Numbering

Stable browsing V10: optional stable=true on /cases/page returns snapshotToken
and snapshotRevision. Pass snapshot=<UUID> on later pages with identical filters.
Actor/exact active Workbench session/filter binding and current authorization are
checked on every read. Original list rows/order/count remain stable; access removal
may reduce them for security. No payloads or task authority copied.410 means the
temporary result expired: explicitly Refresh to create a new set. Session expiry/
revocation denies reads immediately; existing worker physically cleans in bounded
batches. No full-data browser poll/focus update. See ADR-024 for quotas and release.

Stable browsing V10: optional stable=true on /cases/page returns snapshotToken
and snapshotRevision. Pass snapshot=<UUID> on later pages with identical filters.
Actor/exact active Workbench session/filter binding and current authorization are
checked on every read. Original list rows/order/count remain stable; access removal
may reduce them for security. No payloads or task authority copied.410 means the
temporary result expired: explicitly Refresh to create a new set. Session expiry/
revocation denies reads immediately; existing worker physically cleans in bounded
batches. No full-data browser poll/focus update. See ADR-024 for quotas and release.

Creator alerts (2026-10-23): V9 durably captures distinct business status changes
to APPROVED, REJECTED, COMPLETED and CANCELLED for the original persisted creator.
Intent/status/history commit together. Existing recovery handles ordered retries
through private gateway intake and shared inbox receipts. No same-status duplicate,
individual-vote alert, historical backfill, email or browser polling. Gateway
precedes the explicit Case API V9 migration/release. See ADR-023.

Creator alerts (2026-10-23): V9 durably captures distinct business status changes
to APPROVED, REJECTED, COMPLETED and CANCELLED for the original persisted creator.
Intent/status/history commit together. Existing recovery handles ordered retries
through private gateway intake and shared inbox receipts. No same-status duplicate,
individual-vote alert, historical backfill, email or browser polling. Gateway
precedes the explicit Case API V9 migration/release. See ADR-023.

Durable live recovery (2026-10-23): V8 adds payload-free event receipts/work and
per-case revision intents, committed before broker ACK or with status/history.
The bounded worker never approves or assigns tasks. SSE protocol 2 carries scoped
revision signals; snapshots expose preceding X-Case-Revision. DEV Cases retries
failed reads and removes healthy protocol-2 full-data polling. Backend sweep,
lease and reconnect recovery remain. Run tools.MigrateApplication before replacing
Case API; startup Flyway is disabled and dev Helm has a separate hook. See ADR-022.

2026-10-22: Case API applies creator/current-action visibility before
count and paging, including detail/attachment/sync/retry routes. Current RBAC
superadmin sees all. Identity/roles are independently resolved from the original
Entra token through the private gateway lookup. Case-linked Workflow reads use
native root ancestry; private CASE-only service projection avoids recursive
authorization. RabbitMQ changes accelerate idempotent status sync and authorized
SSE refresh; 60s fallback remains. Case schema/numbering is unchanged. See
[implementation and rollout](workflow-cases-live-rbac.md); earlier presentation
notes below describe their original release scope.

Cases approval controls now use Workflow Service's current-viewer canApprove
hint (group tasks use canVote), while progress/assignments remain visible.
This changes no Case API source/schema/contract. Source precedes Cases release.

Paused group-voting correction (2026-10-21) is owned by Workflow Service and
Cases. Supervisor recovery re-reads this API's original createdBy/case number,
keeps the workflow thresholds, and records old/new voter snapshots. This adds
no Case API source/schema/contract change. See [group voting](group-voting.md).

Group voting (2026-10-19): Workflow Service resolves original `createdBy` from the
existing case GET using native CASE reference and matching case number. No Case
API schema/source/start contract change is required. Case detail weights voting
steps by approval threshold, reads durable stage snapshots and does not treat an
individual rejection as final until its threshold is reached. See
[base group voting](group-voting.md).

## Case approval route totals (2026-10-13)

DEV Workbench Case detail now excludes approval tasks on unselected exclusive/conditional
branches. It uses existing Workflow Service runtime diagram activity/child
history and exact pinned reusable versions to retain the selected route's later
sequential/shared/parallel approvals. Unknown alternative-route or repeated-task
totals are labelled rather than summed. Pending remains required minus approved,
with zero after rejection/terminal outcomes. This is a Cases UI projection only;
Case API, Workflow Service, database and notification contracts are unchanged.

## Created-date search (2026-10-12)

The paged list accepts optional ISO `createdFrom`/`createdTo` alongside its
literal text search. Bounds include the full calendar day in Asia/Singapore;
either bound may be absent, and equal dates search a single day. The service
converts start midnight to an inclusive timestamp and the midnight after the
end date to an exclusive timestamp. For 2026-10-11, the UTC interval is
`[2026-10-10T16:00:00Z, 2026-10-11T16:00:00Z)`. This includes subsecond timestamps
at day's end and keeps comparisons on the indexed created_at column.

Count and rows share the same filters, stable newest-first paging and maximum
page size 100. Invalid/reversed ranges return 400; omitted filters preserve the
existing endpoint contracts. No database migration, workflow start/retry or
Workflow/Notification Service change is introduced.

DEV Workbench provides labelled Created from/Created to fields, applies all
filters on Search, preserves them on paging/page-size changes/status refresh,
and resets them on Clear. Case creation timestamps in the list use Singapore
time, consistent with the filter. Empty filtered results show No cases match
your search. Narrow layouts wrap/stack the filter controls.

Build/test the standalone Case API and deploy it before the independent Cases
MFE. Validation covers actual PostgreSQL Singapore midnight/subsecond boundaries,
single-day/open-ended filters, combined literal text, matched counts/paging,
malformed dates and inverted ranges. No external authentication changes needed.

## Cases error presentation (2026-10-12)

The DEV Workbench Cases MFE now presents plain-language messages based on stored
workflow state. A saved case with an unstarted/failed start directs the user to
support with the case number; a processing error does not imply that completed
business work was rolled back. Cases no longer displays lastError diagnostics,
Retry start or recovery shortcuts. Supervisor recovery remains in Execution
Monitor. The existing Case API retry contract, safe diagnostics, incident history,
version pins, reconciliation and service ownership are unchanged. No backend,
database or Notification Service change is included. See Workbench
mfe-cases/README.md for UI checks and release instructions.

## Ownership

`../case_api_service` is an independently deployable Spring Boot application on port 8081. It owns business cases, request types, effective-dated numbering configuration, case-number counters, business-facing status, workflow associations, status history and configuration audit. It uses JDBC/Flyway against the `case_application` schema.

The frontend posts `requestTypeCode` and business payload to Case API. Case API resolves the request type, effective numbering scheme and configured published `MAIN` workflow. It persists the case before calling Workflow Service over HTTP. The frontend never chooses a workflow key and never reads Flowable tables for case status.

### Case data fields

Case Configuration publishes the allowed top-level `payloadFields` for each
request type. Use up to 100 unique names matching `^[A-Za-z_][A-Za-z0-9_]{0,63}$`.
Platform-owned names and the `__` prefix, including Workflow Service's
`__reusableOverrides`, are reserved. Publishing an explicit empty list permits
only empty case data. An omitted or null list in an authoring publication
preserves the active list. V22 seeds only existing `PIF` and `PIF_ORDER` types
with the eight names sent by PIF intake. Other existing types initially accept
only empty case data.

Release step: after running V22, publish the field list for every active
request type other than `PIF` and `PIF_ORDER` that needs case data; otherwise
case creation with non-empty data returns HTTP 400 `UNDEFINED_CASE_FIELD`.

Workflow start, retry, reconciliation and recovery forward only fields allowed
by the current request type, plus the service-owned variables. The saved case
payload remains available as case history. Removing a field from a request type
also removes it from later starts and retries of saved cases; if a started
case's reply was lost, changing its start-variable hash causes Workflow Service
to return HTTP 409 `CASE_START_REUSED`. Keep a field published while cases using
it are pending. For a pre-V22 `PENDING_START` case, publishing the missing
eligible fields allows the stable start command to match again when it restores
the original variable set. A pending case whose extra key is reserved or has an
invalid name cannot be recovered by publishing it.

Workflow Service owns BPMN/DMN definitions and Flowable execution. It publishes a `MAIN` catalogue and starts the selected definition through `/api/v1/process-instances`. The returned key, exact version and process instance ID are persisted in `case_workflow`; later request-type route changes do not affect existing cases.

## Numbering

The persisted immutable format is:

```text
{PREFIX}-{YYYYMM}-{SEQUENCE}
CA-202609-0001532
```

- prefix: configurable uppercase letters/numbers, 1–5 characters, enforced in UI, Bean Validation and PostgreSQL
- `YYYYMM`: creation date for readability; it is not the counter key
- sequence: seven digits
- counter key: `(numbering_scheme_id, calendar_year)`
- reset: yearly; September to October continues, December to January starts at 1

Allocation is one PostgreSQL `INSERT ... ON CONFLICT ... DO UPDATE ... RETURNING` operation. `MAX + 1`, frontend generation and month-keyed counters are forbidden. Each numbering version is a separate scheme ID, so a prefix change begins at `0000001` while the prior persisted numbers remain unchanged.

## Versioning and effective dates

Creating a future numbering version closes an open/current previous version the day before the new `effective_from`, then inserts an immutable row linked by `previous_version_id`. Remaining overlaps are rejected. Configuration audit records the actor, timestamp, previous/new versions and old/new prefixes. A request type must resolve exactly one effective scheme at case creation.

Workflow-route changes are validated against Workflow Service's published `MAIN` catalogue and audited. Existing cases keep their already snapshotted execution association; only later cases use the new route.

## Creation and failure behavior

1. Validate request type and effective configuration.
2. Atomically allocate the next scheme/year value.
3. Persist `business_case`, immutable number and `PENDING_START` workflow association.
4. Call Workflow Service with case ID, case number, request type and payload variables.
5. On success, store the exact definition version and process instance ID; an immediately completed process is stored as completed.
6. On failure, keep business status `SUBMITTED`, workflow status `PENDING_START`, store the safe error and allow `/workflow/retry`.

The synchronous boundary does not yet have a distributed idempotency key. If the HTTP outcome is ambiguous after Workflow Service accepted a request, an operator should reconcile before retrying to avoid a duplicate process. Phase 2 can replace this with an outbox and idempotent messages.

## Status projection

Workflow authors use the controlled **Update case status** internal activity, selecting a business status and optional current-step label. The Workflow Service adapter reads the `caseId` process variable and calls Case API's private service route `PATCH /api/v1/internal/cases/{id}/workflow-status` as Workflow Service (service JWT scope `case.status.service`, or the Case service key), with no user session. Case API checks that the process is the case's own, allows only permitted transitions (a finished case — `COMPLETED`, `REJECTED`, `CANCELLED`, `RETURNED` — is never reopened) and acknowledges repeats without a new history row; see [pif-service-integration.md](pif-service-integration.md). It never modifies `case_application` directly. Workflows must model this activity at points where a business status should change.

Services can also open cases without a user: `POST /api/v1/internal/cases` accepts only an explicitly granted request type and stable external reference, and is idempotent through the V15 `external_source` / `external_ref` unique constraint.

Case API also exposes the explicit command `POST /api/v1/cases/{id}/workflow/sync`. It loads the case's pinned process and active User Tasks from Workflow Service, including immediate reusable children, then records generic runtime state and status history:

- active Approval Task (or legacy untyped User Task): business `PENDING_APPROVAL`, workflow `RUNNING`, current step from the task name
- active general User Task: business `IN_PROGRESS` (or explicitly modelled `PENDING_CLIENT_RESPONSE`), workflow `RUNNING`; general actions do not contribute to approval counts
- running process with no approval: workflow `RUNNING`; conventional `approved=true/false` may project `APPROVED`/`REJECTED`
- completed process: workflow `COMPLETED`; business `COMPLETED`, or `REJECTED` when `approved=false`

The Case list/detail UI calls this command on load/refresh and after approval actions. The list synchronizes only the current server-provided page and limits itself to five concurrent Workflow Service refreshes; it never fans out across the full case table. GET remains read-only. A User Task wait is active workflow execution, so the generic projection does not use `SUSPENDED`; that value is reserved for an explicit process suspension. The list offers one-click approval or rejection only when task discovery finds exactly one active task with an exact workflow assignee; several tasks require per-task review in Case detail, and candidate-group tasks require authenticated claim rather than a typed identity. This is not a background listener, so external process changes become visible in the Case UI at the next synchronization. Domain-specific statuses such as pending client response still belong in explicitly modelled **Update case status** activities.

## Case-list pagination

`GET /api/v1/cases/page?page=0&size=25` uses zero-based server-side pagination. `size` defaults to 25 and is limited to 100. Rows use stable newest-first ordering by `created_at DESC, id DESC`, and the response contains `items`, `page`, `size`, `totalElements`, `totalPages`, `first` and `last`. The Case screen offers 25, 50 or 100 rows per page and does not load the remaining records into the browser.

Responsive presentation does not change this contract. The frontend uses the same `items` in a viewport-contained desktop table with always-visible pagination and as labelled cards below 900 px; pagination and visible-page-only synchronization remain server driven.

The earlier `GET /api/v1/cases` array response remains temporarily available for already-loaded frontend bundles and existing Phase 1 callers. New UI code must use `/cases/page`; do not add new consumers of the unbounded compatibility endpoint. Keeping the two response shapes on distinct URLs prevents rolling frontend/backend deployment from changing an existing endpoint's JSON type.

## Independent deployment

Case API and Workflow Service each have a standalone POM, entry point, Dockerfile, build context, image, configuration and version. The root POM is only a convenience aggregator.

```powershell
docker compose build case-api
docker compose up -d case-api

docker compose build workflow-service
docker compose up -d workflow-service
```

Building either command does not parse, compile or copy the other service. Local Compose shares PostgreSQL infrastructure but preserves `case_application`, `application` and `flowable` ownership boundaries.

## Current limitations

- `X-Actor` is audit context, not authentication; administrative configuration is not role-enforced yet.
- Case list is server-paged but does not yet provide search or filters.
- Status history is persisted but has no dedicated read endpoint/UI.
- Generic workflow status is synchronized on Case UI load/refresh rather than by a background event listener.
- No cancellation, restart or operator reconciliation API is implemented.
- No RabbitMQ, outbox or asynchronous status delivery exists in Phase 1.


## Case current-task assignees (2026-10-01)

Case detail now displays editable assignees for active general User Tasks and
disabled workflow-selected approvers for Approval Tasks, including legacy untyped
tasks. Assignment is per running task, including reusable children, through
Workflow Service PUT /api/v1/tasks/{id}/assignee; the server checks the exact
runtime completion action, uses Flowable APIs and records TASK_ASSIGNED in the
command transaction. Published BPMN and Case API persistence remain unchanged.
Phase 1/2 remain current; authenticated domain authorization and a user directory
remain future work. See [tracking](tasks/2026-10-01-case-task-assignees.md).


## Cases list assignment follow-up (2026-10-01)

The Workbench Cases list also displays Assignee using the same
current-task control as Case detail. General work can be assigned/reassigned;
approval/legacy approvers are disabled. Each parallel active task has a separate
field; rows without current tasks leave the Assignee cell blank. The existing Workflow
Service endpoint and audit behavior are reused without backend/schema changes.
Only visible-page cases are synchronized and their active parent/immediate-child
tasks loaded, in batches of at most five. The mobile labelled-card view includes
the same controls. Phase 1/2 and the deferred directory/authorization boundaries
remain unchanged.

Validation: 107 UI tests passed and the Case module production build passed.
Changed UI files: CasesPage.tsx/tests, CaseTaskAssignee.tsx and styles.css in the
Workbench checkout. Existing assignment protection remains service-side.


## Assignee dropdown refinement (2026-10-01)

The Cases list header is Assignee and no-task rows leave the cell blank.
The Case list/detail assignment control omits Selected by the workflow and uses
a dropdown for general tasks, with six local test identities from Workbench
frontend/workflow-platform/src/case/testAssignees.ts. They are Alice Tan,
Bob Lim, Charlie Wong, Dana Lee, Evelyn Goh and Frank Chen, with corresponding
alice/bob/charlie/dana/evelyn/frank@example.test IDs. Existing task assignees not
in the fixture list remain visible and selected. Approval and legacy assignees
are disabled. Blank selections cannot be saved.

This is an assignment-test catalogue, not Entra accounts, simulated sign-in,
a user-directory integration or authenticated task authorization. Workflow
Service's existing general-only assignment command/audit is reused, with no
backend or database changes. Current Phase 1/2 boundaries remain unchanged.


## Readable case task labels (2026-10-01)

Workbench Case timeline now resolves general and approval task names from the exact runtime BPMN of each process represented in the loaded timeline, including child executions and older pages. Missing names use User task/Workflow step rather than activity IDs. Workflow headings omit internal keys; known local test assignees display names without changing persisted identities. Case task cards omit process IDs. Technical execution identifiers remain available in the collapsed execution-history Technical details. Tenant-qualified Entra identities resolve current directory names; other external identities retain their existing labels. This is a Workbench UI change only; service contracts, stored audit, authorization and Phase 1/2 remain unchanged. Tracking: docs/tasks/2026-10-01-readable-case-task-labels.md.


## Case detail section order (2026-10-01)

User-requested order is case summary, Case data, then main workflow diagram, followed by existing work/approval and timeline sections. This supersedes earlier guidance that the diagram must be immediately below the summary. Workbench CaseDetailPage and existing order assertions were updated; no service or contract changes.


## Cases search (2026-10-01)

GET /api/v1/cases/page accepts optional search (maximum 200 characters). Case API trims the term and applies a parameterized case-insensitive literal substring filter to case number, request type name/code, stored status and creator. Search count and rows use identical joins/filter with existing stable ordering, maximum page size 100 and zero-based pagination. Blank search preserves the existing contract; the legacy array endpoint is unchanged. Workbench Search/Clear reset to page zero while retaining page size and refreshing only visible cases in batches of five. No migration or Workflow/Notification Service change. Search does not query payload, workflow names or assignees. Source files: CaseController.java, CaseService.java, CaseServicePaginationTest.java. Current Phase 1/2 remains unchanged.

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.

Workflow UI layout (2026-10-02): Case, Request Type and Calendar lists now retain
bounded internal scrolling on desktop/tablet/phone. Detail forms and histories
scroll inside their mounted workspace, and phone paging controls remain visible.
This changes presentation only; server paging, visible-page refresh and Case API
configuration/approval contracts remain unchanged.

### Case Configuration column alignment (2026-10-02)

Desktop Case Configuration rows use the same available width with a 983 px
minimum derived from the seven column minimums, gaps and padding. Long workflow
keys wrap within their column; they cannot give one row an independent intrinsic
width. The sticky Action heading uses the same offset/margin as body actions.
Narrow workspaces retain labelled cards and scrolling stays inside the table.

### Case detail timeline expansion (2026-10-05)

The owning Workbench Case timeline fills the content width. It previews three
business milestones. Show more events first reveals ten total, then adds ten
per click (3/10/20/30), retaining paging through filtered engine-only events.
Move to top appears only after successful expansion, when the timeline section
exceeds the available scrollport height, and preserves visible
milestones. Failed page loads can be retried without advancing the visible count.


## Entra user selection (2026-10-05)

Phase 1/2 now supports an opt-in Microsoft Graph user-directory provider in
Workflow Service. It shares DMN selection/validation/runtime contact resolution
with Workflow editor Browse users controls for assignees and notification/reminder
emails. Directory IDs include tenant and object GUID; direct email picking saves
a snapshot, while mapped DMN outputs resolve current contacts at execution.
Configure USER_DIRECTORY_PROVIDER=entra and USER_DIRECTORY_ENTRA_TENANT_ID,
USER_DIRECTORY_ENTRA_CLIENT_ID, USER_DIRECTORY_ENTRA_CLIENT_SECRET on Workflow
Service only. Application Graph User.Read.All and admin consent are required.
Credentials/tokens never enter UI/XML. Defaults/local fixtures, exact version pins,
outbox delivery and existing task authorization boundaries remain. See
[setup, usage and troubleshooting](entra-user-directory.md).

## Actionable decision/start failures (2026-10-05)

A Business Rule Task with no matching DMN rule now fails explicitly with HTTP 400
and DECISION_NO_MATCH instead of dereferencing a null result. The safe message
identifies the selected decision name/version, workflow step and any absent mapped
workflow-variable names, and directs the author to check mappings/rules. Submitted
values are excluded. Flowable audit-trail rule matches distinguish no match from a
valid matched rule with blank outputs; those outputs remain nullable. Engine
evaluation failures and multiple results use DECISION_EVALUATION_FAILED and
DECISION_MULTIPLE_RESULTS with the same safe decision/step context. Raw engine
exceptions are never presented as rule explanations.
Wrapped ApiException causes retain their controlled status/code/message; unknown
errors keep generic responses and correlated server logs. Start failures still
roll back engine work and write a durable PROCESS_START incident separately; a
controlled failure's code/reason is retained with the original trace ID.

Case API parses the Workflow Service error envelope into readable lastError text
with the code and validated diagnostic reference. It states that the case remains
pending start and never embeds raw HTTP JSON, HTML, stack traces or transport
exception messages. Unstructured/internal responses use a bounded generic reason.
Timeout/unavailable responses advise reconciliation before retry because an HTTP
outcome can be uncertain. Existing case identifiers, state, retry command, workflow
version pins and Phase 1/2 boundaries remain. No migration or automatic case retry.

## Directory names throughout view pages (2026-10-06)

All Workflow view surfaces now display current names for tenant-qualified Entra
user IDs through the existing authenticated Workflow Service directory API.
This includes Case list/detail assignment options, completed and pending approval
people, case/process timeline sentences, variables and nested data, definition
and configuration audit actors, incident history/resolver labels, published-version
publisher labels, read-only BPMN assignees and literal DMN output cells. Email
Template configuration, versions and history also resolve creator identities
through the injected Workbench client. Ordinary values and process expressions
retain their existing meaning; original IDs remain in storage and hover titles.

Shared Workflow routes scope name caching to the mounted page, deduplicate IDs
and permit at most five concurrent lookups. Email Templates retains an independent
build and its own bounded view cache. Missing directory names display User name
unavailable without blocking inspection. Names are current directory data, not
historical snapshots or task authority. No service/schema, published XML, stored
identity or notification delivery changes. Phase 1/2 remains current. Rebuild the
six shared-source Workflow UI images plus email-template-editor for this change.
## Execution Monitor recovery (2026-10-06)

Case retry is now a supervisor operation requiring Workbench's verified sup role
and server-only recovery credential; X-Actor alone does not authorize it. The
optional failureId query parameter on workflow/retry routes monitor recovery to
Workflow Service's separately authenticated `POST /api/v1/internal/case-workflows/failures/{id}/restart` contract. Case API sends
persisted payload/caseId/caseNumber/requestType and its stored workflow key, then
records the returned exact original version and instance. It does not accept
replacement input or a caller's workflow key. Existing process correlation blocks
new starts, and Workflow Service serializes/reconciles native case references,
including completed executions. Repeat the same failure ID after an ambiguous
recovery response; never blindly create another execution. See execution-recovery.md.

## DLQ recovery and operational status (2026-10-06)

Phase 1/2 now includes a Flowable **DLQ recovery** Workbench module at
`/workflow/dead-letters`, independently built with `UI_MODULE=dead-letters` and
served locally on port 5185. It lists native workflow dead-letter recovery records,
including resolved history, and lets authenticated supervisors retry a selected
job using the existing credential-protected recovery command. RabbitMQ rejected
notification commands and SMTP delivery retries remain separate shared-service concerns.

Process detail and Execution Monitor both return `FAILED` while any incident under
the root, including reusable descendants, is unresolved. The UI labels this **Error**.
`engineStatus` retains the underlying RUNNING/WAITING/SUSPENDED/COMPLETED state.
Case API persists `case_workflow.workflow_status=FAILED` plus the safe `last_error`,
while preserving/recalculating its business status. Cases display the Error overlay
without adding a business ERROR enum or erasing approval state. Successful recovery
recalculates the current business and engine status; another unresolved incident
keeps the Error overlay.

Flyway V10 adds incident `RETRY_QUEUED` and append-only `RETRY_REQUESTED` events.
Queueing never resolves an incident: only native job success does. A later native
failure or dead-letter transition is recorded again, and scanner reconciliation
skips already-recorded current dead letters. Retry controls rely on actual native
job availability and are disabled while queued, resolved or suspended.

CaseWorkflowReconciler performs at most 25 sequential Case synchronizations per
scheduled pass: ten failures from the Workflow Service's paged CASE/FAILED HTTP
contract, five previously stored errors (so successful recovery clears them), and
ten running/suspended/failed cases in a rotating keyset sweep. Each lane advances
independently and duplicate IDs are synchronized only once per pass. Prioritized
failures must match the case's current pinned instance; failed starts remain under
the existing Case start-recovery contract. The delay defaults to 15 seconds
(`case.workflow-sync.delay-ms`); set `case.workflow-sync.enabled=false` to disable
it. Large datasets converge over multiple passes, not within one fixed 15-second
window. Workflow unavailability retains stored state until a later pass. Case
synchronization uses row locking plus the previously read updated_at to avoid
replacing a newer projection. GETs remain read-only. Mounted operational pages
refresh visible status every 15 seconds; detail-page refresh does not reset diagram
zoom, selected child diagrams or expanded/paged timeline history.

## Notification delivery status projection (2026-10-07)

Phase 1/2 now includes downstream notification failures in application execution Error status, even after engine completion. Read docs/notification-outcomes.md and ADR-014 for the bounded status-only Notification API contract, per-command incidents, sticky retry/outage behavior and final-delivery resolution. Additive Workflow Flyway V11 extends only application.notification_outbox. Never restart a workflow to recover a notification; keep SMTP/replay in Notification Service and native incidents independent. Case API retains business outcomes and projects workflow FAILED/last_error through its existing bounded HTTP reconciler. Rebuild Notification Service, Workflow Service, Case API and Workbench cases/executions UIs; preserve populated databases. Existing authoring/versioning/start boundaries remain unchanged.
## Case interaction alerts (2026-10-08)

Case User Tasks now support opt-in durable Workbench inbox alerts. Workflow
Service finds the native CASE root, including reusable children, without Case
API database access. Assigned users receive the alert; when unassigned every
enabled mapped candidate-group member receives one. Opening the alert navigates
to `/workflow/cases/:id`; current task state and business authorization remain
authoritative. Completed/reassigned historical alerts are not actionable grants.
Case API code, schema and rebuild requirements are unchanged for this feature.
See [case notifications](case-interaction-notifications.md) and ADR-015.

Case detail and public workflow sync/retry/status updates load the bound numeric
case ID through `CaseService.getVisible`, applying creator/current-action scope
in the same SQL query as the case read. Invisible cases return 404 CASE_NOT_FOUND
("Case not found"). Visibility does not depend on the raw URI spelling. The access
filter verifies identity/session and supplies the server-derived request scope;
internal/background callers retain the unscoped `get` method.
