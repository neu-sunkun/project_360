# Workflow notification messaging

2026-10-23: Case V9 creator-result outbox uses existing private gateway HTTP trust
and shared personal inbox batch receipts. Ordered leased retry handles lost HTTP
acknowledgements and Clear-all deduplication through the existing Case recovery
lane. No new Rabbit topology, email command, shared service or timer. See ADR-023.

2026-10-23: Case V9 creator-result outbox uses existing private gateway HTTP trust
and shared personal inbox batch receipts. Ordered leased retry handles lost HTTP
acknowledgements and Clear-all deduplication through the existing Case recovery
lane. No new Rabbit topology, email command, shared service or timer. See ADR-023.

2026-10-23: Case API V8 durably records validated UUID event receipts before ACK.
A bounded leased worker retries the existing idempotent projection; status/history
and task-event completion transactions retain revision notification intents.
Broker recovery resynchronizes connected viewers, while scoped protocol-2 revision
heartbeats repair lost fanout independently on each replica. Browser read failures
remain pending until successful authorized retrieval. No notification replay can
approve or assign a task. All backend recovery timers remain; healthy protocol-2
Cases removes only full-data browser polling. See ADR-022 and case-api.md.

2026-10-22: a separate in-app broker now carries confirmed `workbench-inbox`
case/delegation/workflow alerts and `workflow-changes` invalidations. V21 captures
changes transactionally; per-replica live queues and durable case projection feed
authorized SSE. After-commit wakeups accelerate both existing email and in-app
outboxes, with 60s recovery. Email `notification.send.v1`, shared Notification
application code, delivery status and Flowable timers retain their boundaries.
See [topology, permissions and rollout](workflow-cases-live-rbac.md).

Workflow Service owns explicit SEND_NOTIFICATION and business-calendar reminder
intent, the transactional application.notification_outbox, and confirmed publication.
Publish persistent notification.send.v1 messages to exchange notification, with
mandatory routing, correlation.source=workflow, AMQP user_id=workflow-service and
idempotency workflow:<outbox UUID>. See contracts/messaging for producer schemas.

The separately deployed shared Notification Service owns templates, recipient groups,
queues, retries, DLQ, delivery records and SMTP. Reminder recurrence remains native
Flowable timer state, never a repeating broker delivery or Notification Service job.
Outbox PUBLISHED means broker acceptance, not email delivery. See
[timer and task-action tracking](tasks/2026-10-01-task-actions-recurring-reminders.md).

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.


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
## Test-second reminders (2026-10-06)

Explicitly enabled seconds testing changes only when Workflow Service's native boundary timer fires. It uses the same pending-task check, cancellation and transactional notification.send.v1 outbox as business-day reminders. TEST_SECONDS scheduling audit records elapsed seconds/dueAt rather than a calendar version. Recurring regular/final/deadline timers use one task-entry instant and retain existing whole-root deadline rejection. Template delivery and broker/SMTP ownership remain with the shared service. See workflow-designer.md and ADR-011.

## Notification DLQ correction (2026-10-07)

The user refined the DLQ module to show only actual RabbitMQ notification dead letters. `/workflow/dead-letters` is now **Notification DLQ**, still independently served on port 5185, and calls the shared Notification API `/api/v1/dead-letters/page` plus selected-record `/replay`. The shared Notification Service was explicitly included in this task. It durably saves actual queue entries before ACK and keeps retry/intake history; RabbitMQ depth can become zero while database records remain. Queued retry and accepted intake never imply email sent; the module shows delivery status separately. Arbitrary workflow errors, native Flowable dead-letter jobs and SMTP failures without broker dead-letter capture do not create records.

Flowable recovery moves to Execution Monitor with **Retry workflow step**, using the existing protected native recovery dialog/command. Case/Execution Error projections and automatic Case reconciliation remain in place. Notification replay alone does not resolve native workflow incidents or change case business outcomes. The subsequent notification-outcome projection resolves only its own notification incident after confirmed delivery settlement (see Source docs/notification-outcomes.md). Source's Flowable dead-letter-jobs API is retained for compatibility and operational diagnostics, not used by the Notification DLQ page.

The Workbench gateway requires verified `sup`, discards browser-supplied `X-Notification-DLQ-Key`, and adds a server-only file credential to Notification replay paths. Initialize `services/notification_email_service/.local/dlq-replay.key` with that repository's `deployment/initialize-dlq-replay.ps1` before both Compose stacks start. Missing keys fail closed. Notification V2 is additive and no databases are reset. See `services/notification_email_service/docs/dead-letters.md` and ADR-001 for schema, API, states and recovery semantics.

## RabbitMQ DLQ timestamp (2026-10-07)

The list now shows **RabbitMQ DLQ time** (`brokerDeadLetteredAt`) from the first `x-death` entry matching the configured notification send queue, as the only timestamp shown in the main table. **Last captured** (`lastSeenAt`) remains stored for capture history and API compatibility. RabbitMQ orders its death groups by recency, and AMQP 0.9.1 `time` is the first dead-letter time for that queue/reason group; it must not be described as an unconditional latest failure timestamp. See [RabbitMQ 4.1 documentation](https://www.rabbitmq.com/docs/4.1/dlx#dead-lettered-effects-on-messages). The displayed broker time is updated when a new occurrence is captured; retries use the existing exact-command path and do not invent timestamps.

Additive Notification Flyway **V3** stores nullable `broker_dead_lettered_at` on the current record and each captured append-only event. Metadata/detail/history APIs serialize UTC instants and the UI formats them in the viewer's local timezone. Missing/malformed/unrelated headers show **Unavailable**, without substituting the application capture date. Earlier V2 captures discarded their broker headers, so their original timestamps cannot be reconstructed from stored command bodies; they remain NULL. No synthetic backfill, replay or new failure is triggered by this change. Paging, sort order, status and authorization remain unchanged.

## DLQ email-details boundary (2026-10-07)

The Workbench Notification DLQ adds a View email dialog through Notification Service `GET /api/v1/dead-letters/{id}/email`. Subject/content are read from exact matching accepted delivery rows, or clearly labelled as a current-template preview when intake never succeeded. Missing templates prevent rendered previews, but known Workflow legacy inline subject/body can be shown as clearly labelled captured text. Workflow Service and Case API do not read Notification tables or acquire email rendering/storage. The main list shows only broker DLQ time; last capture time remains persisted. This remains Phase 1/2; no Source service or schema change is needed.

## Notification delivery status projection (2026-10-07)

Phase 1/2 now includes downstream notification failures in application execution Error status, even after engine completion. Read docs/notification-outcomes.md and ADR-014 for the bounded status-only Notification API contract, per-command incidents, sticky retry/outage behavior and final-delivery resolution. Additive Workflow Flyway V11 extends only application.notification_outbox. Never restart a workflow to recover a notification; keep SMTP/replay in Notification Service and native incidents independent. Case API retains business outcomes and projects workflow FAILED/last_error through its existing bounded HTTP reconciler. Rebuild Notification Service, Workflow Service, Case API and Workbench cases/executions UIs; preserve populated databases. Existing authoring/versioning/start boundaries remain unchanged.
## DLQ recipient recovery integration (2026-10-07)

Phase 1/2 now exposes protected selected-recipient recovery in the independently owned Notification DLQ module. Accepted intake stays in Needs attention until all primary deliveries are SENT or policy SUPPRESSED. The module adds paged delivery details and newest-100 capture/replay/intake/manual-retry history. SMTP retry requeues only a selected FAILED delivery, preserves its previous error until success and never restarts the workflow or republishes its command. Existing notification-outcome reconciliation clears only that notification incident after final settlement; other incidents and case business outcomes remain intact.

Implementation and additive V4 belong to services/notification_email_service; UI/gateway changes belong to WorkBenchGateway. Rebuild Notification, Workbench backend and dead-letters-ui only. No Source code/schema or Case/Execution UI rebuild is needed for these three controls. See services/notification_email_service/docs/dead-letters.md for scoped API, canonical command matching, supervisor credential protection and retry history. Source continues using only the bounded status-only outcome API.
