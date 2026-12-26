# Cases recovery and revision signals

Case page loading (2026-10-23): the list renders and navigation becomes available
after the Case page read, independently of task permissions and workflow names.
One bounded Workflow GET tasks/case-page request loads current task summaries for
all visible unfinished cases, including nested reusable tasks, without diagrams.
Pending/stale/submitted approval and assignment controls stay disabled; failed
trees show Retry while unrelated fresh rows remain usable. Late responses cannot
replace a newer page, and obsolete batches are aborted. Retry of failed task reads
keeps the current snapshot; Refresh retains filters and resets page1 as before.
Workflow-name lookup is keyed per workflow within the mounted view. Known names
are reused across pages, unseen keys trigger lookup and Refresh reloads names.
Read-only approval assignments avoid editable directory-catalogue fetches.
Older Workflow servers use the existing five-wide lookup only when the additive
endpoint is absent (404/405/501). Authorization/transient failures never trigger
that fan-out. Workflow Service precedes this mfe-cases-only deployment; no new
schema, platform resources, host, credential, config or timer is required.

All Cases prompt notices, including errors and live recovery messages, share a
light yellow background, rounded border and 12px vertical spacing from surrounding
content. Their action buttons have rounded borders and inline spacing. Existing
alert roles, wording and behavior remain intact.

The saved-results update notice says
"New case is available. Click Refresh to see latest update". Refresh is an inline
button with rounded borders; its existing filter-preserving action is unchanged.

Stable browsing (2026-10-23): backend V10 database snapshots bind actor, exact
Workbench session and applied filters. Initial page1 updates automatically. After
moving to later pages, updates display the saved-results notice and Refresh button,
without fetching/replacing rows. Next/Previous/page-size changes reuse the same
snapshot, including returning to first. Refresh keeps filters, resets page1 and
creates a fresh snapshot. Search/Clear also creates a new filtered/unfiltered set
and resets page1. Approval controls are disabled when saved results await updates.
Snapshot-mode rows skip browser workflow sync; backend reconciliation still runs.
Details keep automatic updates. A410 expired result offers explicit Refresh.
Access denial clears records/in-flight reads. Session timeout/logout/revocation
immediately prevents reuse; bounded existing-worker cleanup removes saved cache.
No client storage/token persistence/focus update or new polling. See Source ADR-024.

Stable browsing (2026-10-23): backend V10 database snapshots bind actor, exact
Workbench session and applied filters. Initial page1 updates automatically. After
moving to later pages, updates display New case data is available / Refresh,
without fetching/replacing rows. Next/Previous/page-size changes reuse the same
snapshot, including returning to first. Refresh keeps filters, resets page1 and
creates a fresh snapshot. Search/Clear also creates a new filtered/unfiltered set
and resets page1. Approval controls are disabled when saved results await updates.
Snapshot-mode rows skip browser workflow sync; backend reconciliation still runs.
Details keep automatic updates. A410 expired result offers explicit Refresh.
Access denial clears records/in-flight reads. Session timeout/logout/revocation
immediately prevents reuse; bounded existing-worker cleanup removes saved cache.
No client storage/token persistence/focus update or new polling. See Source ADR-024.

Phase 1/2 maintenance, 2026-10-23. Source Case API V8 owns durable event handoff,
leased retries and per-case notification revisions. Its broker ACK follows a
committed work item. Case status/history and recovery notification intent share
the successful transaction. Notification retry never approves or assigns tasks.

Case list/detail snapshots receive optional X-Case-Revision through the existing
authenticated host client. The opaque token covers current authorized scope,
not a global counter. Case SSE protocol 2 carries the current revision on initial
connection, recovery and the existing heartbeat. Revoked identity closes the
stream and the UI clears case records; every subsequent read remains authorized.

useCaseLiveRefresh replaces only Cases' shared periodic hook. Matching revisions
cause no full-data read. New/missed revisions and reconnect schedule coalesced
reads. There is no window focus refresh handler. Updates still arrive while
unfocused. Hidden tabs defer pending data reads until visible. A failed read stays
pending and retries with exponential backoff capped at 30 seconds. A silent stream
is aborted after 45 seconds without frames and reconnects with bounded backoff.
Retries and compatibility timers are cleaned on unmount; no recovery action writes
a decision. GET/idempotent sync reads have bounded request lifetimes.

The unconditional 60-second full-data timer is removed for protocol-2 connections.
An older server retains that fallback until it advertises revisions, supporting
independent rollback and rolling releases. Workflow, Delegation, backend recovery
and the separate personal inbox/bell are unchanged. A Case detail can retain a
lightweight subscription after completion without periodic full-data reads.

Transient errors retain displayed information with stale/Retry feedback. Warnings
are not erased simply because another refresh starts. Stale or already-submitted
approval controls cannot resubmit an accepted decision. A bad row does not disable
unrelated rows whose task capabilities were freshly verified. A successful command
followed by refresh failure is treated as a saved decision with pending display
recovery. Permanent invalid associations still need correction and are not hidden.

Case-opening actions use View case for every case status and ordinary/multiple
approval state. Review approval is reserved for a blocked voting group when the
current viewer's verified canChangeGroup capability permits approver correction.

Release Source Case API after its explicit V8 migration gate, then only DEV
mfe-cases through local-deployment/deploy-local.ps1. Preserve existing overlays, trust,
LAN/TLS settings and rollback images; do not replace shell/Workflow/gateway/shared
Notification images. No new host, browser origin, credential or dependency.

Validation includes useCaseLiveRefresh.test.tsx, the Cases page/detail and shared
transport/host suites, and the production bundle loopback HTTP/SSE check. Backend
rollback, restart, lease, deduplication, scope and broker tests are in Source.
Signed-in browser acceptance remains distinct from these fixture checks.
