# ADR-012: Explicit authenticated execution recovery

## 2026-10-15 read-only context clarification

Incident DTOs may derive caseNumber from explicit root CASE origin and derive
activityName/type from the exact published BPMN, retaining raw technical IDs.
No additional ledger, case-table access, payload storage or recovery permission
is introduced. Workbench passes case/reference filters to Execution Monitor;
opening the filtered monitor never queues recovery.

Reference-less test/API starts retain their incident UUID as the exact monitor
filter (incidentId). Existing incident root/recovery linkage selects runtime or
recovered executions. Do not substitute a workflow-wide search or create another
execution registry. Validate the UUID and scope counts and rows on the server.

## 2026-10-13 scope correction

The user requires native Flowable recovery only. Workbench removes the RabbitMQ
Notification DLQ application and redirects its old child route to Workflow
Incidents. Native Flowable authorization, job retry and history stay unchanged.
Notification status remains a separate service-owned diagnostic and cannot
restart a workflow. Earlier Notification DLQ UI instructions below are historical.

Status: Accepted. Date: 2026-10-06. Phase 1/2 extension requested by the user.

## Decision

Project unresolved PROCESS_START incidents alongside native root execution
history rather than creating a duplicate execution registry. Keep failure reasons
safe and submitted variables outside incident/audit data. Recover through an
explicit authenticated Workbench supervisor operation with dedicated internal
credentials; X-Actor and client-supplied roles alone cannot authorize it.

A rolled-back start creates a new instance on the original published version.
Test/API input is re-entered; Case API retains ownership of case data/correlation
and calls its dedicated authenticated recovery contract. Case-reference and
incident locks plus native historic reference checks prevent duplicate recovery.
Replay of an already recovered failure returns its recorded recovery instance.

Resume a dead-letter job in the existing instance using ManagementService. Record
queueing separately and resolve only on native success. Failed user commands must
be reviewed/retried through their existing task action; never fabricate completion
input or blindly reset an active workflow. Published models and running version
pins remain immutable. No cancellation, deletion, migration, automatic version
selection or notification-worker change is introduced.

## Consequences

Flyway V9 stores safe origin and recovery linkage plus a case-reference mutex.
Docker requires two privately generated key files and a supervisor role; secrets
are mounted server-side only. Remaining general domain authorization stays future
work. Existing ambiguous start outcomes still need reconciliation. See
[execution recovery](../execution-recovery.md) for commands and behavior.

## Amendment: DLQ list and shared operational status (2026-10-06)

The dedicated module scope in this amendment is superseded by the 2026-10-07 correction below; native recovery and status rules remain.

Add a dedicated, paged Flowable DLQ module using incident event membership and
native job availability. V10 stores RETRY_QUEUED and RETRY_REQUESTED within the
resume transaction; later native success resolves, later native failure remains
visible. Keep unresolved failures authoritative for root and detail operational
status, preserving engineStatus separately. Case API obtains this HTTP snapshot
and persists FAILED/last_error while retaining its own business-status projection.
A bounded scheduled sweep provides eventual convergence without a browser; it
performs no recovery and has no cross-schema access. Existing supervisor credential
and original-instance/version rules remain. RabbitMQ DLQ and SMTP retries are not
part of this module. Live pages poll only their current status/page and preserve
historical disclosure/diagram state.

## Notification DLQ correction (2026-10-07)

The user refined the DLQ module to show only actual RabbitMQ notification dead letters. `/workflow/dead-letters` is now **Notification DLQ**, still independently served on port 5185, and calls the shared Notification API `/api/v1/dead-letters/page` plus selected-record `/replay`. The shared Notification Service was explicitly included in this task. It durably saves actual queue entries before ACK and keeps retry/intake history; RabbitMQ depth can become zero while database records remain. Queued retry and accepted intake never imply email sent; the module shows delivery status separately. Arbitrary workflow errors, native Flowable dead-letter jobs and SMTP failures without broker dead-letter capture do not create records.

Flowable recovery moves to Execution Monitor with **Retry workflow step**, using the existing protected native recovery dialog/command. Case/Execution Error projections and automatic Case reconciliation remain in place. Notification replay alone does not resolve native workflow incidents or change case business outcomes. The subsequent notification-outcome projection resolves only its own notification incident after confirmed delivery settlement (see Source docs/notification-outcomes.md). Source's Flowable dead-letter-jobs API is retained for compatibility and operational diagnostics, not used by the Notification DLQ page.

The Workbench gateway requires verified `sup`, discards browser-supplied `X-Notification-DLQ-Key`, and adds a server-only file credential to Notification replay paths. Initialize `shared-services/notification/.local/dlq-replay.key` with that repository's `deployment/initialize-dlq-replay.ps1` before both Compose stacks start. Missing keys fail closed. Notification V2 is additive and no databases are reset. See `shared-services/notification/docs/dead-letters.md` and ADR-001 for schema, API, states and recovery semantics.

## RabbitMQ DLQ timestamp (2026-10-07)

The list now shows **RabbitMQ DLQ time** (`brokerDeadLetteredAt`) from the first `x-death` entry matching the configured notification send queue, as the only timestamp shown in the main table. **Last captured** (`lastSeenAt`) remains stored for capture history and API compatibility. RabbitMQ orders its death groups by recency, and AMQP 0.9.1 `time` is the first dead-letter time for that queue/reason group; it must not be described as an unconditional latest failure timestamp. See [RabbitMQ 4.1 documentation](https://www.rabbitmq.com/docs/4.1/dlx#dead-lettered-effects-on-messages). The displayed broker time is updated when a new occurrence is captured; retries use the existing exact-command path and do not invent timestamps.

Additive Notification Flyway **V3** stores nullable `broker_dead_lettered_at` on the current record and each captured append-only event. Metadata/detail/history APIs serialize UTC instants and the UI formats them in the viewer's local timezone. Missing/malformed/unrelated headers show **Unavailable**, without substituting the application capture date. Earlier V2 captures discarded their broker headers, so their original timestamps cannot be reconstructed from stored command bodies; they remain NULL. No synthetic backfill, replay or new failure is triggered by this change. Paging, sort order, status and authorization remain unchanged.

## Notification delivery status projection (2026-10-07)

Phase 1/2 now includes downstream notification failures in application execution Error status, even after engine completion. Read docs/notification-outcomes.md and ADR-014 for the bounded status-only Notification API contract, per-command incidents, sticky retry/outage behavior and final-delivery resolution. Additive Workflow Flyway V11 extends only application.notification_outbox. Never restart a workflow to recover a notification; keep SMTP/replay in Notification Service and native incidents independent. Case API retains business outcomes and projects workflow FAILED/last_error through its existing bounded HTTP reconciler. Rebuild Notification Service, Workflow Service, Case API and Workbench cases/executions UIs; preserve populated databases. Existing authoring/versioning/start boundaries remain unchanged.
## Global incident module amendment (2026-10-12)

User requested all recorded incidents rather than a Flowable/RabbitMQ DLQ-only
list. Current DEV Workbench's `/workflow/dead-letters` therefore reads the existing
global incident/event APIs with all categories/statuses included by default.
Retain incident projection/history as the source so rolled-back starts, task
commands and resolved records are available alongside native job failures.
Recovery links delegate to existing task execution/Execution Monitor and owning
Notification recovery, retained at `/workflow/dead-letters/notifications`.
No new recovery mutation, data store, service ownership or migration is introduced.
Historical broker-only page decisions below are superseded for navigation only.
