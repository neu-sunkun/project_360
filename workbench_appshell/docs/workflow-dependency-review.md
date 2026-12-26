# Workflow dependency review

2026-10-23: the editor compares its opened draft ID/revision with authorized
dependency-review reads. Another session's save, replacement or publication shows
a Cases-style light-yellow warning and inline Refresh before another write.
The live canvas stays intact and editing/Save/Validate/Publish are disabled.
Refresh explicitly replaces unsaved work with the latest saved draft, or displays
the latest immutable published version if there is no draft. Failed refreshes
retain the canvas and permit retry. Stale/missing-draft write races show the same
notice. Own saves keep zoom/undo; dependency-only reviews keep their existing
Apply/Keep flow. Reuses existing live invalidations and 60s visible recovery;
frontend-only release, no new timer/API/schema/config/platform impact.

2026-10-22: authorized Workflow live invalidations refresh dependency-review
queries; the draft fallback is now 60s instead of 10s. Publication wakes durable
backend work after commit. The live subscription never applies XML to unsaved
author work. Source V21 and the gateway live proxy precede UI activation.

The Workflows list retains Status: Needs review first, ordinary Draft second, then other states. Server ordering retains newest update/stable ID within groups; the client applies stable status priority for old/new response compatibility. Existing type filters and permissions remain.

Source queues review when a referenced DMN/reusable publishes. It creates the next draft if absent and merges versions into untouched prepared drafts. Opening/saving freezes automatic XML changes. The editor loads its claimed draft once and checks pending changes through live invalidation with a60-second visible fallback. Updates arriving during editing change only the banner. Apply updates and mark reviewed and Keep selected versions for this draft submit live unsaved XML with `lockVersion` and `reviewRevision`; conflicts preserve the canvas. Explicit review can reset undo history; ordinary save/validate/polling preserve canvas and zoom.

Publish requires current revisions and no pending review. Normal frontend/application/Flowable validation and cycle checks remain. A DMN change inside a reusable prepares that reusable first; callers update only after it publishes. Published versions and running instances remain pinned. Keeping versions applies only to that draft.

Watch this workflow opts only the current user into future personal bell/inbox alerts and can be toggled off. API derives session identity and checks workflow module access; inbox reads hide workflow-review notifications when access is absent. Subscription grants no ownership/permission. Clear all retains dedup receipts; existing alert links/nav filtering/SSE are reused. No new module, inferred responsibility, email or shared Notification change.

Source contracts: `POST workflow-definitions/{id}/draft/open`, `GET/POST .../{id}/dependency-review`, and publish expected revisions. Watch contract: `GET/PUT /api/notifications/workflow-watches/{UUID}` (`{watching:boolean}`). The injected host client omits `/api` and admits only that exact personal resource outside domain prefixes. Review endpoint unavailability blocks publish; watch errors do not block editing.

TanStack Query5.104.3 is the first query-cache dependency, scoped to the lazy designer route. It supports cached reads, cancellation, focus refresh and hidden-tab polling suspension without new browser storage. Backend migration/rollout precedes frontend. Tests cover status order, unsaved XML, later publications,409 conflicts, self watch/unwatch, allowlist restrictions and existing canvas/zoom/validation regressions. Run SPA typecheck/build, host/component tests and Cases build/check. Backend concurrency/migration/inbox fixtures live in their owning repositories.

Runtime impacts: route-scoped query cache and bounded same-origin polling, additive Source/API tables and gated migrations, existing private publisher channel reused. No new origin, port, secret, queue, PVC or shared Notification deployment. Cloud migration/publisher routing remains an operator gate; local checks are not cloud rollout or real Entra acceptance.
