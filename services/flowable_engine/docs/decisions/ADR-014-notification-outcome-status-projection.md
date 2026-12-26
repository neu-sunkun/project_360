# ADR-014: Project notification delivery errors into execution status

## 2026-10-13 DLQ application retirement

Notification Service replaces new application DLQ capture with payload-free,
validated producer-owned intake outcomes (additive V5). The bounded HTTP response
and Workflow Service projection remain. Historical failure records/migrations are
retained read-only, and matching successful intake plus final delivery can settle
their projected incident. Recovery guidance uses NOTIFICATION_DELIVERY; no UI
broker replay or email preview remains. Old stored NOTIFICATION_DLQ values remain
compatible and show service-owned diagnostic guidance. Broker safety topology,
email delivery and native Flowable recovery stay unchanged. See Notification ADR-002.

- Date: 2026-10-07
- Status: Accepted

## Decision

Use a bounded status-only HTTP read from Notification Service to project downstream email failures into existing Workflow execution incidents. Track published commands on Workflow's own transactional outbox with additive V11. Preserve Flowable engine history and keep Case API's existing HTTP status projection. Each notification has its own incident and only confirmed settlement resolves it. Queueing and accepted intake remain intermediate states.

Notification Service retains broker, replay, SMTP, template and delivery ownership. Workflow polls outcomes and never retries email from reconciliation or workflow restart. Native Flowable recovery and the Notification DLQ module retain separate responsibilities. SMTP errors appear in workflow status without fabricating broker DLQ records. Error executions are excluded from the application's Completed filter.

## Consequences

Application Error may overlay an engine-completed execution. Status is eventually consistent across two bounded polling loops; outages preserve errors. Explicit policy suppression is a settled outcome, distinct from sent email. Monitoring of each successful command stops; no duplicate execution registry, cross-service SQL or engine table access is introduced. Published workflows need no migration.

See [notification outcomes](../notification-outcomes.md) for contract, storage, configuration and verification. This amends ADR-012's notification boundary: replay itself cannot resolve incidents, but final notification settlement can resolve its own notification incident.

Recipient recovery is now available in Notification DLQ for commands already captured from RabbitMQ. Its selected FAILED-delivery retry and retained error follow this decision's final-settlement rule; details/history and Notification V4 stay in Notification Service. No Source contract/schema changes are required. See Notification ADR-001 and docs/dead-letters.md.
