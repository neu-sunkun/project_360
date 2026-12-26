# ADR-016: Review published dependency changes in workflow drafts

Status: Accepted, 2026-10-15. Phase 1/2 authoring extension.

## Context

Exact DMN/reusable pins are necessary for deterministic execution, but authors need to discover newer publications. Simultaneous publishers and open unsaved editors make silent draft rewrites and one-new-version-per-event unsafe. There is no established workflow owner/responsibility model.

## Decision

Keep published definitions and executions immutable. Capture DMN/REUSABLE publication work in the successful publication transaction. A worker leases work for120 seconds, scans25 parent IDs per checkpointed batch, and reconciles each parent in its own transaction under a definition row lock. Repeated/overlapping events converge to the highest committed published pins; PostgreSQL enforces one draft. Only direct references to the event's dependency qualify. Stored per-version acknowledgements suppress replayed publications already reviewed by a published parent, without depending on cross-server clock ordering.

Create the next draft when absent. Untouched system-prepared drafts may merge newer version attributes. Opening/saving a draft records an author-editing flag; later events queue review without changing XML or holding a browser-session lock. Store separate dependency review revisions. Apply/keep commands carry current live XML plus draft lockVersion and review revision, and audit safe fingerprints. Publish rejects pending or stale reviews; explicit keep applies only to that draft. A new definition may deliberately choose a previously published historical pin. Normal validation/cycle detection always remains required.

Use existing Workflows Status and list ordering: Needs review, Draft, other. Draft editors check for pending updates every10 seconds while visible, using TanStack Query cancellation/cache; query updates never replace the live modeler. Apply/keep submits unsaved XML and briefly disables editing while that explicit action completes.

Optional watch subscriptions are personal Workbench data, separate from ownership and authorization. Source captures a payload-free-content alert outbox; the existing server-only Workbench publisher channel sends safe workflow/version metadata to a separate internal endpoint. Workbench resolves subscriptions, persists alerts transactionally with durable event receipts, and reuses inbox/SSE. No watcher added after an event receives it retrospectively. Clear all retains receipts; workflow permissions filter inbox reads and subscriptions. No shared Notification Service/email change.

Migrate V13/V14 and Workbench watch tables in separate gated commands, never in serving startup or HTTP handlers. Additive tables/indexes leave rollback releases compatible. Partial index creation takes a schema/write lock and fails safely if legacy duplicate drafts exist; do not delete content automatically.

## Alternatives

Reject browser-session dependency locks because they block urgent independent changes. Reject overwriting author drafts or creating a draft for each event. Reject inferred recipients from creator/last editor or watch subscriptions granting permissions.

## Consequences

Propagation is eventually consistent and batched; the banner is a polling fallback while the personal bell uses existing SSE. Publishing a reusable is the only trigger for its callers. Binding updates still require validation and may expose incompatible mappings. Review alerts can become historical after review; source suppresses queued superseded/resolved alerts where possible.

The initial implementation scans bounded catalogue pages per publication and inspects canonical XML; a reverse dependency index is a future scale optimization. There is no bulk approval, ownership provisioning, automatic publication, runtime migration or compatibility guarantee. Cloud rollout requires the gated migration command/job and the already documented Workbench publisher credential/network path; no cloud rollout is proven by local checks.
