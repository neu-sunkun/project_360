# ADR-022: Durable Case recovery and scoped revision signals

Status: implemented; validation and local release evidence belong in HANDOFF.md.

## Context

Isolated 2026-10-23 tests reproduced failed browser reads waiting for periodic
refresh, successful backend reconciliation without a new notification, and
heartbeats continuing while a change was missed. Publisher confirmation alone
does not establish consumer processing or a refreshed browser. Phase 1/2 remains.

## Decision

Case API V8 adds payload-free case_live_work and case_live_revision. The durable
consumer commits a UUID-deduplicated work item before ACK. A bounded worker uses
the existing idempotent HTTP projection outside database transactions. Token
leases, bounded backoff, startup/post-commit wakeups and 60-second backend recovery
remain. Completed receipts have bounded 24-hour retention; pending work is kept.
Notification retries never execute approvals, assignments or workflow starts.

Every CaseService status/history transaction increments its case revision and
leaves a durable notification intent until notified_revision catches up. Worker
completion records task-only changes atomically with processed state. Existing
case evidence, published workflows and active voting snapshots are unchanged.

REST snapshots expose X-Case-Revision sampled before data reads. It hashes verified
actor/superadmin scope and current authorized case IDs/revisions, filtering by
creator/current-action scope first. It is neither a global counter nor a permission.
Case SSE protocol 2 carries these scoped revisions on initial connect, recovery
and the existing 15-second heartbeat. A server-only sum of monotonically increasing
per-case revisions detects changes without the out-of-order-commit problem of a
global sequence maximum. It is never exposed. A changed watermark/RBAC context
revalidates responsibility; unchanged heartbeats verify identity without task
membership/full case reads. Every replica checks the shared Case metadata.

The Cases-only client coalesces signals, retains failed reads and retries with
bounded backoff, detects a silent stream after 45 seconds, and aborts on unmount.
Matching revisions cause no full-data fetch. Signals arriving during reads remain
pending; duplicate/old signals only cause an authoritative read, never a decision.
Stale/Retry feedback remains visible until recovery. Accepted decisions cannot be
resubmitted from stale controls. A stale row does not disable unrelated fresh rows.

Healthy protocol-2 Cases no longer perform a 60-second full-data browser refresh.
Unversioned servers retain the compatibility fallback during rolling deployment.
Workflow/Delegation refresh and all backend recovery timers remain unchanged.
Completed Case details may retain a lightweight live subscription without polling.

## Rollout and limits

Run Case API tools.MigrateApplication before replacing the serving image. Serving
Flyway is disabled. A separate dev Helm pre-install/pre-upgrade Job uses labels
that cannot match the application's Service selector. V8 adds new tables/indexes
without rewriting cases or previous migrations; rollback images remain compatible.

Release only Source Case API then DEV mfe-cases, retaining all overlays, trust
mounts, Graph/LAN/TLS settings and rollback images. No Workflow Service, gateway or
shared Notification image/source replacement. Platform impact: additive Case
schema, one bounded in-process worker per replica and an ephemeral migration Job
using existing DB/Secret/network/resource settings. No new host, port, cloud service,
credential, permission or browser origin is needed.

Revision heartbeats are lightweight server-side metadata checks. They provide
eventual refresh after recovery, not instant delivery during an outage. Permanent
invalid associations, revoked access and unavailable dependencies remain explicit
failures. Signed-in browser and cloud acceptance require their own evidence.
