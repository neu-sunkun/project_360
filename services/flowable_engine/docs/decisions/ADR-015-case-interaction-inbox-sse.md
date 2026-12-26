# ADR-015: Durable case interaction alerts in Workbench

- Date: 2026-10-08
- Status: Accepted

Case User Tasks need personal alerts in the Workbench navbar. Capture native task
creation and assignment in a separate Workflow Service transactional outbox;
resolve assigned users first, otherwise all enabled Entra candidate-group members
in a background worker. Walk native process references for case ownership,
including reusable children. Preserve Case API ownership and use Flowable APIs.

Deliver bounded batches to the existing Workbench inbox using a dedicated
server-only file credential. Commit duplicate receipts with inbox writes, retain
receipts after clearing and retry outages. Expose authenticated, recipient-scoped
SSE snapshots from Workbench. Reconnects recover persisted inbox state without
extending idle sessions; notifications never grant business authorization.

Shared Notification Service and explicit Send notification/reminder email
activities remain unchanged. This is an opt-in Phase 1/2 interaction feature,
not the full repository split or general Phase 3 service security cutover.
The direct internal credential must be protected with TLS/private routing in
production. Gateway per-stream database polling, directory fanout limits and
missing retention cleanup constrain scale; see
[configuration and limitations](../case-interaction-notifications.md).
