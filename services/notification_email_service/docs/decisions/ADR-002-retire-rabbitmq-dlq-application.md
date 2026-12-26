# ADR-002: Retire RabbitMQ DLQ application recovery

Date: 2026-10-13. Status: accepted at the user's explicit request.

## Context

The user needs Flowable dead-letter job recovery, not a RabbitMQ DLQ application.
Broker capture/replay/preview dependencies also supply Workflow's email failure
projection, so deleting all dependencies without a replacement would hide errors.

## Decision

Remove DLQ capture, metadata/history/preview and replay application code. Keep the
existing broker safety topology and producer-identity compatibility. Preserve
applied V1-V4 migrations and archived records. Add V5 for payload-free validated
intake outcomes, behind repository classes, and preserve bounded delivery status
reads including historical failure visibility and matching successful settlement.
Keep generic SMTP retries protected by an internal credential and supervisor role.
Workbench removes the DLQ UI and redirects its old bookmark to Workflow Incidents.
Native Flowable recovery, email authoring/delivery and personal inbox/SSE retain
their owners. No new standalone in-app service is implemented by this cleanup.

## Alternatives and consequences

Keeping the unused admin feature was rejected. Deleting broker queues/history or
disabling outcome reporting would lose safety/evidence and was rejected. Archived
tables remain intentionally for rollback/audit; new capture is stopped. Operations
investigates email intake/delivery in Notification Service, and Flowable recovery
never replays an email. Migration is additive, separately gated before rollout.
No new traffic, dependency, ingress or permission scope is introduced.
