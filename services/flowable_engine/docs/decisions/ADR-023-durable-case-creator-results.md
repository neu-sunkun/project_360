# ADR-023: Durable Case creator result notifications

Status: implemented; validation and release evidence are in HANDOFF.md.
Date: 2026-10-23. Phase 1/2 maintenance extension.

## Context

Task-created/assigned alerts target current assignees/candidate groups. Revision
signals refresh Case data but create no personal inbox alert for its creator.
The user requested durable, deduplicated creator alerts for final updates.

## Decision

Case API V9 adds case_creator_result_outbox. Before recording status history,
capture each distinct change to APPROVED, REJECTED, COMPLETED or CANCELLED under
the Case row lock. Snapshot original persisted created_by, case number, status and
stable event UUID in the same transaction as status/history. Rollback removes
both. Repeated identical statuses and individual votes create no extra alert.
Approved and Completed are distinct business updates, not claims that every
workflow step has finished. A later corrected result may notify again, including
returning to a prior result after an intervening status. Intermediate states and
transient execution FAILED/SUSPENDED are not final alerts. No historical backfill.

Reuse CaseRecoveryWorker's startup/post-commit/60s recovery lane, bounded to ten
results per dispatch. Token-owned 90s leases and capped retry backoff survive
outages and restarts. HTTP runs outside DB transactions. Per-case event_order
prevents later results overtaking earlier retries; SKIP LOCKED allows independent
cases/replicas to progress. Preserve pending/delivered event identities; transient
case_live_work cleanup never deletes result intent. Never repeat workflow commands.

CaseResultPublisher uses the required Workbench Gateway URL (`WORKBENCH_RBAC_URL`)
and the existing execution gateway key mount in shared-key mode. Gateway outages
leave results pending for retry. New gateway POST /api/notifications/internal/case-results requires that
private key via X-Workflow-Service-Key. This producer operation extends existing
service trust separately from RBAC reads; user/actor/role headers grant no access.
Validate event UUID, positive Case ID, allowed status, bounded case number and
canonical creator. Entra tenant must match; supported Keycloak IDs remain exact.
Legacy/default/unmapped identities fail closed and remain pending for correction.

Gateway constructs fixed safe text and /workflow/cases/{id}, then uses existing
Notifications.cases and unchanged shared-inbox batch/receipt persistence. Callers
cannot supply arbitrary text, URLs or recipient batches. Source=cases,
eventType=case-result, receipt key=case-result:<UUID>. HTTP200/201 follows durable
acceptance; a lost acknowledgement retries the same UUID. Receipts survive Clear
all. Existing personal feed/SSE updates the bell. Links still enforce current Case
authorization. No email, Graph lookup, shared Notification change or browser timer.

## Rollout, runtime impact and limits

Release gateway first using its existing approved scoped helper/guards/overlays,
then Case API with schema backup and explicit tools.MigrateApplication V9 gate.
Serving Flyway stays disabled. Keep all five Source overlays, trust, Graph/LAN/TLS
settings and rollback images. No Workflow Service, UI or shared inbox/Notification
replacement. Old images ignore V9; an old gateway leaves new Case work pending.

Platform impact: one additive Case table/indexes, bounded work on an existing
worker, and one private HTTP operation over existing Case-to-gateway and gateway-
to-inbox network/trust resources. No new host, port, credential, permission,
dependency, timer or executor. Migration creates only new objects; no historical
scan/backfill/index build or rewrite. Capture holds the existing Case lock for
short database operations only; no network/directory work occurs under that lock.
Retention follows Case history and durable receipt identities remain available.

Delivery is eventual during outages, with harmless duplicate transport. Unsupported
creator identities, invalid legacy workflow associations and unavailable upstreams
remain explicit limitations. Signed-in browser and cloud acceptance need evidence.
