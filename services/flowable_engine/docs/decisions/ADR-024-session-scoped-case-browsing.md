# ADR-024: Session-scoped stable Case browsing

Status: implemented; validation/release evidence is in HANDOFF.md.
Date: 2026-10-23. Phase1/2 maintenance extension.

## Context and choice

Live refresh can shift rows/counts while a user browses later pages. The user
requires an update message and Refresh button, preserving filtered or unfiltered
results across Next/Previous until Refresh. Refresh keeps filters and returns to
page1; applying/clearing filters must create a current result set. Initial page1
continues automatic updates. Returning to page1 after browsing must not silently
replace the preserved set. A browser-only gate cannot freeze live server paging.

The user explicitly selected database storage after discussing memory/Redis cost.
This uses existing database capacity and works across replicas/restarts, with
extra temporary writes/storage. It does not assume storage is free or Redis is
cheaper. Process memory requires replica affinity and loses snapshots on restart;
Redis adds cache memory and integration requirements. No Redis cache is added.

## Decision

Add Case V10 case_browse_snapshot/row as private temporary projections. Optional
GET /api/v1/cases/page?stable=true captures one authorized INSERT..SELECT ordered
by created_at DESC,id DESC, returning snapshotToken/snapshotRevision with existing
paging fields. Subsequent page/size reads reuse the opaque UUID token and saved
order, membership, count and Case/workflow display fields. Filter key binds search
and Singapore created-date range. Payload JSON and task decision authority are
not copied. Current task capabilities still come from authorized Workflow reads.
Snapshot mode does not run browser workflow sync over the preserved Case rows;
existing durable backend reconciliation owns current status changes.

The Case API independently verifies actor/current scope, and verifies the forwarded
gateway session via the existing private key-authenticated RBAC lookup action
case-session. Gateway reads persisted session owner/provider, idle/absolute expiry
and revocation without authenticate/save/activity touch. Browser-supplied session
IDs or snapshot tokens confer no authority. Tokens bind actor, exact login-session
UUID and filters; new logins cannot reuse them. Current creator/action scope is
reapplied before EVERY snapshot count/page, so access removal can shrink saved
results immediately; security takes precedence over visual consistency.

Up to six snapshots per actor and50,000 projected rows per snapshot; excessive
queries fail explicitly and request narrower filters rather than truncating.
Same-actor creation uses a transaction advisory lock; READ_COMMITTED observes the
previous creator's commits after that lock, enforcing the quota across replicas.
Projection capture is a single MVCC statement, not a long-lived transaction across
browser navigation. No DB lock is held while the user browses or during session
HTTP checks. Snapshot revision is sampled before projection; newer changes cause
a conservative invalidation, never a false claim of current data.

Snapshots cannot be used after idle/absolute expiry, logout or revocation. Existing
CaseRecoveryWorker startup/wake/60s lane removes expired projections and checks
up to25 due distinct sessions (no more often than60s per session); bounded cleanup
removes invalid sessions' projections. The existing hourly cleanup remains too.
Cleanup does not touch idle time. On gateway failure retain cache until verification
or fallback expiry, never assume a session is valid. Physical deletion is eventual
in bounded batches; read access ends immediately when session validation fails.
Fallback expiry is the earlier of session absolute expiry and8h; six-snapshot
quota may also retire an old tab's cache.410 asks for explicit Refresh and never
silently creates another result set while paging.

DEV Cases list holds its token in component memory only. Later pages retain
pending revision signals without data fetch or visibility/reconnect replacement;
show an accessible New case data is available / Refresh message. Refresh clears
the browsing token, resets page0 and loads a new snapshot under the same filters.
Search/Clear creates a new snapshot and resets page0; changing page size reuses
the saved set. While pending updates exist, stale approval buttons are disabled.
Denied streams clear records and invalidate in-flight responses immediately.
Case details retain their existing automatic recovery behavior. No focus listener
or healthy protocol2 full-data poll is introduced. Existing failures/manual Retry,
legacy-server fallback and all backend timers remain. New stable browsing needs
the compatible snapshot-capable Case API; legacy clients retain the old API shape.

## Rollout and runtime impact

Gateway session read operation first, then Case API build/owned-schema backup/V10
tools.MigrateApplication gate, then DEV mfe-cases guarded helper. Retain all saved
overlays, keys/Graph/LAN/TLS, existing migration/common/PIF guards and rollback
images. No Workflow Service, shell or shared Notification/inbox replacement.
Serving Flyway stays disabled. V10 is additive; no original case/history rewrites.

Platform impact: two temporary Case tables/indexes and bounded cleanup on an
existing worker, plus read-only session lookup over existing service network/
credential trust. No new host/port/secret/config/dependency/timer/executor/Redis
capacity requirement. Capture adds database I/O/storage and short transactions;
only new tables/indexes are created by migration. Snapshot rows are deleted with
their cache header, never original Case/history. Capacity/load must be monitored
for production concurrency; local tests are not an EKS/load acceptance claim.
