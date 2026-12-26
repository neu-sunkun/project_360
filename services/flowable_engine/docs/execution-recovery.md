# Failed executions and recovery

## Case and event context (2026-10-15)

DEV Workbench Workflow Incidents has a separate Case number column. Workflow
Service returns caseNumber only for explicitly case-owned root executions or
recorded CASE start failures, including child incidents through their root.
Unlinked/legacy records show a dash rather than an inferred case number.

The incident stores activityId. The exact published BPMN retains the event/step
name and type and, for boundary events, the attached task. Read-only DTO enrichment
returns activityName/activityType, for example Reminder attached to Approval is
shown as Reminder — Approval. Raw IDs remain in details. Missing models/names
use a readable type/unavailable label; never use the latest version as a fallback.
These labels locate the failed step; they do not establish its underlying cause.

Review recovery in Execution Monitor links carry the case business key and CASE
origin. Non-case incidents use incidentId even without business/process references;
the server matches that failed-start row or its recorded root/recovery process
exactly. Unknown/malformed IDs fail without broadening the query. The monitor applies the
filters on its first paged request, retains them in the URL for reload/return,
and Clear removes them. No recovery command runs on navigation. Release Workflow
Service then the SPA; no schema, gateway, Case API, Notification or Cases release
is required for this display change. Existing recovery credentials remain required.

## RabbitMQ DLQ application feature retired (2026-10-13)

The user requires Flowable job recovery only. DEV Workbench removes the RabbitMQ
Notification DLQ UI and redirects its old child route to Workflow Incidents.
Workflow Service's native recovery and existing execution/notification outcome
projection remain unchanged; this Source checkout needs no code/schema rebuild.
Shared Notification removes capture/replay application code, preserves archived
V2-V4 data and adds payload-free V5 intake outcomes to retain failure visibility.
Its broker safety queues and normal email delivery remain. SMTP retry retains its
separate authenticated service boundary. Personal case alerts/inbox/SSE and Phase
1/2 ownership remain unchanged. Earlier RabbitMQ DLQ UI instructions are historical
and superseded by this scope; see Notification ADR-002 and DEV workflow-incidents.md.


Phase 1/2 extension, 2026-10-06. The Execution Monitor includes rolled-back start
failures and root executions with unresolved command/job incidents. A failed start
has no process ID; the monitor shows its workflow, version, business reference,
safe reason and attempted time. Existing successful execution paging, filters and
child navigation remain. `FAILED` is an operational failure label; a process can
still be waiting at its task and is not terminated by this label.

## Operator actions

- **Start failure (test/API):** select Restart, supply the corrected starting JSON
  and confirm. This creates a new root using the failure's exact published MAIN
  version and native origin/reference. There is no automatic version switch.
- **Start failure (case):** Restart calls Case API with the failure ID. Case API
  supplies its persisted payload plus caseId/caseNumber/requestType and updates
  its workflow association with the returned process/version. No caller can
  replace case data through this monitor.
- **Dead-letter job:** Resume failed step moves the native Flowable job back to
  the executable queue with three retries. Existing process variables, approvals,
  timers and case correlation remain. Queueing does not resolve the incident;
  JOB_EXECUTION_SUCCESS resolves it in the successful engine transaction.
- **Failed task action or job already retrying:** Open execution to retry opens
  the existing task console/history. Do not automatically repeat an approval or
  claim, or create another root while the original is running.

Starting variables are deliberately absent from audit/incident storage. Test/API
operators enter them again. Old start incidents have unknown origin; the operator
must confirm test/API or enter the owning internal case ID, whose stored workflow
key and case number must match the incident. A changed BPMN/DMN definition requires
a separately published version and an intentional new run; recovery does not
migrate the failed attempt or change its pinned dependencies.
Confirmed legacy test/API failures restart with API origin because their original
origin was not recorded; no origin is inferred from the business key.

Repeated recovery of the same resolved start returns its existing recovered
instance. Incident row locking serializes duplicate clicks. A separate
application-owned case-reference lock plus native historical reference lookup
blocks competing case recoveries when any execution already exists, including a
completed one. Ambiguous starts still require reconciliation. Recovery does not
delete cases, engine history or append-only failure events.

## Local Docker setup

Run once from Source before starting either Compose stack:

```powershell
.\deployment\initialize-execution-recovery.ps1
```

This generates two random credentials in ignored `.local/execution-recovery/`
files, preserves existing files and never prints values. Source mounts both
files read-only into Workflow Service and Case API. Workbench mounts only
gateway.key into its backend. Start Source before Workbench as usual. New clones
must initialize these files; Compose refuses missing file mounts rather than
creating directories in their place. No Entra app secret or browser environment
value is used for this feature.

Authenticated users need Workbench's existing `sup` role. The gateway verifies
identity/session and role, strips browser recovery credentials and attaches its
server credential only to the allow-listed restart/case-retry requests. Workflow
Service validates that credential and forwarded role; case recovery uses a
separate credential possessed by Case API. X-Actor remains attribution only.
Both services fail closed when credential files are absent/invalid.

For other deployments, mount privately provisioned files and set
EXECUTION_RECOVERY_GATEWAY_KEY_FILE on Workflow Service, Case API and Workbench
backend, and EXECUTION_RECOVERY_CASE_KEY_FILE on the two Java services. Use the
trusted internal service network/TLS boundary; do not expose credentials to
Vite/client configuration. This adds scoped operational authorization, not the
remaining general Phase 3 domain authorization features.

## Contracts and persistence

- GET /api/v1/process-instances supports status=FAILED and additive nullable
  processInstanceId, failureId, failureMessage and recoveryAction fields.
- POST /api/v1/process-instances/failures/{failureId}/restart accepts variables
  and confirmLegacyTestApi; requires gateway credential plus verified sup role.
- POST /api/v1/internal/case-workflows/failures/{failureId}/restart is the Case API
  internal command requiring its service credential and matching case identity.
- POST /api/v1/cases/{caseId}/workflow/retry?failureId={failureId} is the browser
  case-recovery command; it requires the authenticated supervisor boundary.
- Flyway V9 adds only safe origin/reference/recovery-link metadata and a case
  recovery mutex table in application. It stores no request payload and does not
  read or modify ACT_* or case_application tables from Workflow Service.

Successful start recovery records PROCESS_RESTARTED and resolves the incident in
the Flowable start transaction. Failed recovery commands roll back and append a
safe RECURRED event through a separate transaction after the lock is released.
Job recovery records JOB_RETRY_REQUESTED with QUEUED outcome, distinct from later
successful execution. Histories and original failure evidence remain readable.

## DLQ recovery and operational status (2026-10-06)

The Workbench `/workflow/dead-letters` module now lists shared Notification Service broker-DLQ captures (the 2026-10-07 correction supersedes its initial Flowable job scope). Native Flowable dead-letter retry is available from Execution Monitor; the compatibility workflow API remains. See the Notification DLQ correction below. Case/Execution status projection described here remains implemented.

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

CaseWorkflowReconciler performs a sequential keyset sweep of at most 25 associated
cases per scheduled pass, every 15 seconds by default (`case.workflow-sync.delay-ms`).
Set `case.workflow-sync.enabled=false` to disable it. Large datasets converge over
multiple passes, not within one fixed 15-second window. Workflow unavailability
retains the last stored state and is retried on a later sweep. Concurrent Case
synchronization uses row locking plus the previously read updated_at to avoid
replacing a newer projection. GETs remain read-only. Mounted operational pages
refresh visible status every 15 seconds; detail-page refresh does not reset diagram
zoom, selected child diagrams or expanded/paged timeline history.

## Notification DLQ correction (2026-10-07)

The user refined the DLQ module to show only actual RabbitMQ notification dead letters. `/workflow/dead-letters` is now **Notification DLQ**, still independently served on port 5185, and calls the shared Notification API `/api/v1/dead-letters/page` plus selected-record `/replay`. The shared Notification Service was explicitly included in this task. It durably saves actual queue entries before ACK and keeps retry/intake history; RabbitMQ depth can become zero while database records remain. Queued retry and accepted intake never imply email sent; the module shows delivery status separately. Arbitrary workflow errors, native Flowable dead-letter jobs and SMTP failures without broker dead-letter capture do not create records.

Flowable recovery moves to Execution Monitor with **Retry workflow step**, using the existing protected native recovery dialog/command. Case/Execution Error projections and automatic Case reconciliation remain in place. Notification replay alone does not resolve native workflow incidents or change case business outcomes. The subsequent notification-outcome projection resolves only its own notification incident after confirmed delivery settlement (see Source docs/notification-outcomes.md). Source's Flowable dead-letter-jobs API is retained for compatibility and operational diagnostics, not used by the Notification DLQ page.

The Workbench gateway requires verified `sup`, discards browser-supplied `X-Notification-DLQ-Key`, and adds a server-only file credential to Notification replay paths. Initialize `services/notification_email_service/.local/dlq-replay.key` with that repository's `deployment/initialize-dlq-replay.ps1` before both Compose stacks start. Missing keys fail closed. Notification V2 is additive and no databases are reset. See `services/notification_email_service/docs/dead-letters.md` and ADR-001 for schema, API, states and recovery semantics.

## Notification delivery status projection (2026-10-07)

Phase 1/2 now includes downstream notification failures in application execution Error status, even after engine completion. Read docs/notification-outcomes.md and ADR-014 for the bounded status-only Notification API contract, per-command incidents, sticky retry/outage behavior and final-delivery resolution. Additive Workflow Flyway V11 extends only application.notification_outbox. Never restart a workflow to recover a notification; keep SMTP/replay in Notification Service and native incidents independent. Case API retains business outcomes and projects workflow FAILED/last_error through its existing bounded HTTP reconciler. Rebuild Notification Service, Workflow Service, Case API and Workbench cases/executions UIs; preserve populated databases. Existing authoring/versioning/start boundaries remain unchanged.
## All recorded incidents (2026-10-12)

The current DEV Workbench's supervisor **Workflow Incidents** page at
`/workflow/dead-letters` uses the existing global incident API, with no implicit
status/category filter. It includes failed starts, claims/completions, async jobs,
dead-letter jobs, projected notification failures and resolved history. Filters,
server paging and per-incident recorded events are read-only. Recovery links lead
to existing task execution or Execution Monitor, which retain native availability
and supervisor checks. Queued/resolved incidents are never blindly retried.
The prior RabbitMQ Notification DLQ page remains available under
`/workflow/dead-letters/notifications` and retains its own service/credentials.
No Source service/schema or Notification Service rebuild is needed. This
supersedes only current module navigation in the historical corrections below.
