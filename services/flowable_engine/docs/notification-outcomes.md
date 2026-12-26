# Notification failures in workflow status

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


Workflow Service continues to queue explicit email commands through its transactional outbox. Flowable may finish before asynchronous intake or SMTP delivery finishes. Application execution status now remains `FAILED` (shown as **Error**) whenever a linked notification has an unresolved delivery failure, even if `engineStatus` is `COMPLETED`. No engine state is rewritten and no process is restarted.

## Outcome contract and persistence

The independently owned Notification Service exposes read-only `POST /api/v1/notifications/outcomes` with `{ "notificationIds": ["workflow:<outbox UUID>"] }`, at most 100 IDs. Each result contains `notificationId`, `status`, `failed`, `settled`, `recoveryAction`, and a hashed `observation`. It returns no email addresses, template data, bodies or raw SMTP errors. Unknown IDs return an unsettled `PENDING` result and are never treated as successful delivery. The existing Notification network/gateway access boundary applies; this endpoint does not authorize replay.

An actual captured RabbitMQ DLQ command is an error. A primary SMTP delivery error is also an error, including during automatic backoff or a manual retry. Accepted DLQ intake remains an error until all primary deliveries reach `SENT` or the existing explicit policy result `SUPPRESSED`. Suppression means delivery was deliberately skipped under Notification Service policy, not that email was sent. Copy-recipient behavior remains owned by Notification Service. SMTP failures do not create records in the Notification DLQ list.

Additive Workflow Flyway V11 stores `delivery_status`, `delivery_checked_at`, `delivery_incident_id` and `delivery_recovery_action` on `application.notification_outbox`. A fair bounded pass checks up to 100 `PUBLISHED` commands every 15 seconds using the existing `NOTIFICATION_SERVICE_URL`; terminal success stops monitoring that command. `NOTIFICATION_OUTCOMES_ENABLED` defaults to true and `NOTIFICATION_OUTCOMES_DELAY_MS` defaults to 15000. HTTP uses 3-second connect and 5-second read timeouts on a dedicated scheduler. API outages and incomplete results retain previous errors. Outbox broker publication failure is outside this downstream outcome contract.

Failures use existing `application.execution_incident` and append-only `execution_incident_event`, one incident per outbox UUID with category `NOTIFICATION`. Stable hashed observations avoid repeated events for unchanged status. Flowable APIs correlate reusable children to their root. Only that notification's incident resolves on confirmed settlement; other email or native workflow incidents remain unresolved. Incident messages are safe application wording without private delivery data.

## Case and recovery behavior

Execution Monitor and Process Execution show Error while any failure remains. Error executions are excluded from the Completed filter, with paging/counts derived through Flowable APIs and application incidents. `engineStatus` preserves the actual engine lifecycle.

Case API's existing bounded HTTP reconciliation projects workflow `FAILED` and `last_error`, including cases whose engine has already completed. The underlying business outcome remains accurate; the Case list/detail display Error above that outcome, with **Needs attention** as the completed execution's current step. Confirmed delivery clears its incident and Case reconciliation restores the actual workflow state. Under normal local load, allow roughly two 15-second polling intervals for both services to converge.

`NOTIFICATION_DLQ` recovery links to Notification DLQ. `NOTIFICATION_DELIVERY` directs investigation to Notification Service deliveries. The UI and server refuse to restart a workflow for a notification incident. Replay and SMTP retry remain explicit Notification Service operations; polling performs neither. Queued retry, broker confirmation and accepted intake alone never clear Error. Native job recovery remains separate.

## Validation

`NotificationOutcomeAcceptanceTest` covers late failure after engine completion, sticky retry/outage/unknown state, successful resolution, independent email incidents, Completed paging, prevention of workflow restart and preservation of unrelated engine incidents. Notification integration tests cover real RabbitMQ capture/replay and SMTP failure/retry/settlement plus bounded, private status reads. Case projection and execution UI regression tests cover presentation and recovery actions.

Deploy Notification Service first, then Workflow Service/Case API, then the Workbench cases and executions UI images. Preserve databases and volumes. This is within the existing Phase 1/2 notification integration; it introduces no workflow delivery wait activity or engine migration.

### Verification and local rollout

Notification outcome integration is implemented and locally deployed. Workflow's focused verification passed 23 tests (notification outcomes, execution recovery/history and outbox), Case API verify passed all 32 tests, Notification verify passed all 44 tests with real PostgreSQL/RabbitMQ and a recording mail sender, and the affected UI suites/TypeScript checks passed. All five affected images built; local Notification, Workflow, Case, cases-ui and executions-ui containers were replaced without restarting infrastructure or clearing data.

Read-only live verification on EM-202609-0000004: Notification outcome DLQ/failed=true/settled=false; Process status FAILED with engineStatus COMPLETED and recoveryAction NOTIFICATION_DLQ; Case workflow FAILED and current step Needs attention; FAILED list count 1 and COMPLETED count 0 for that case. V11 applied successfully; its outbox row remains PUBLISHED with delivery_status DLQ and a NOTIFICATION/OPEN incident. No email was replayed or sent for verification. Recovery-to-completed is covered by isolated tests, not a business-email replay.

The required graphify update was attempted both in the sandbox and with elevation; the elevated native process exited with Windows access-violation code -1073741819 and no diagnostics. Graph refresh remains unverified; no LLM extraction/API cost was incurred. The application change is verified independently of the graph. A signed-in browser visual test was not available; browser appearance is not claimed.
## DLQ recipient recovery integration (2026-10-07)

Phase 1/2 now exposes protected selected-recipient recovery in the independently owned Notification DLQ module. Accepted intake stays in Needs attention until all primary deliveries are SENT or policy SUPPRESSED. The module adds paged delivery details and newest-100 capture/replay/intake/manual-retry history. SMTP retry requeues only a selected FAILED delivery, preserves its previous error until success and never restarts the workflow or republishes its command. Existing notification-outcome reconciliation clears only that notification incident after final settlement; other incidents and case business outcomes remain intact.

Implementation and additive V4 belong to services/notification_email_service; UI/gateway changes belong to WorkBenchGateway. Rebuild Notification, Workbench backend and dead-letters-ui only. No Source code/schema or Case/Execution UI rebuild is needed for these three controls. See services/notification_email_service/docs/dead-letters.md for scoped API, canonical command matching, supervisor credential protection and retry history. Source continues using only the bounded status-only outcome API.