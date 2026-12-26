## Colleague availability for all users (1.3.3, 2026-10-26)

Every authenticated Delegation user sees Department availability, regardless of
metadata.supervisor. It reads only the existing department-periods endpoint and
keeps server filters/25-row paging/own-row exclusion and no fallback. Source
independently derives the current exact nonempty Entra department before SQL
count/paging. Missing department or access errors stay visible with Retry, never
empty/global results. The table is read-only; no colleague create/edit/cancel.
Covering others and cross-owner evidence routes retain reviewer checks. My
availability, dirty revisions, processing protection and existing refresh/live
behavior remain. Release Workflow Service first with existing no-op gate/all
saved overlays, then only mfe-delegation1.3.3 via the existing UI helper/guards.
No schema/dependency/config/timer/host/credential/platform changes. See Source ADR-017.

## Stable Cases browsing (2026-10-23)

Case list uses backend session-scoped snapshotToken for stable rows/order/count
across paging, with current access revalidation. Later-page scoped revision signals
produce an accessible message/Refresh and retain data until explicit refresh.
Refresh keeps filters and resets page1; Search/Clear replaces the snapshot. Once
browsing starts, returning to first page retains the saved set too. Initial page1
keeps automatic updates. Details stay automatic; no focus listener. See Source
ADR-024 and cases-recovery.md. Temporary database storage/cleanup belongs to Case API.

## Stable Cases browsing (2026-10-23)

Case list uses backend session-scoped snapshotToken for stable rows/order/count
across paging, with current access revalidation. Later-page scoped revision signals
produce an accessible message/Refresh and retain data until explicit refresh.
Refresh keeps filters and resets page1; Search/Clear replaces the snapshot. Once
browsing starts, returning to first page retains the saved set too. Initial page1
keeps automatic updates. Details stay automatic; no focus listener. See Source
ADR-024 and cases-recovery.md. Temporary database storage/cleanup belongs to Case API.

## Cases recovery revisions (2026-10-23)

Cases uses useCaseLiveRefresh rather than the shared periodic refresh hook.
X-Case-Revision precedes snapshot reads; SSE protocol-2 revision signals detect
missed invalidations without unconditional full-data reads. Failed reads retain
intent and retry with bounded backoff; a 45-second frame watchdog reconnects a
silent stream. Old backends retain 60s compatibility. Other module/backend timers
are unchanged. Source Case API V8 migration precedes this independent Cases-only
release. See cases-recovery.md and Source ADR-022.

Cases has no window focus refresh handler. Visible unfocused pages still process
live updates, while hidden pages retain pending work for visibility return.

## Immediate Cases invalidations (2026-10-22)

The shared hostFetch bridge selects Axios fetch/stream only for event-stream
requests and returns the readable body without JSON conversion. The injected host
client still supplies token/session interceptors and cancellation. Cases receives
invalidations while HTTP remains open and coalesces normal authorized reads;
bell snapshots remain independent. JSON commands/reads remain unchanged. Current
Cases recovery follows the revision/no-focus rules above. No new endpoint,
polling, dependency, backend or platform requirement.

## Owner-managed availability (2026-10-22)

Source Workflow Service enforces owner-only period mutations and department-only
read review for supervisor/HOD/superadmin, including metadata, attention, incoming
cover, audit/export and live feed revalidation. Ordinary users see only their own
period records. Department search/paging stays server-owned. DEV delegation1.2.0
offers read-only Department availability, clear attention query error/stale states,
and a top-layer processing dialog during writes/refresh. Native modality makes the
Workbench document inert; captured input also blocks repeated submit and keyboard
activation. This requires no shell integration, new dependency, API origin, schema
or platform change. Original dirty edit revisions survive background refresh;
existing runtime cover/decision policies remain unchanged. Earlier supervisor
period-management semantics are superseded.

## Assigned approver presentation (2026-10-21)

## Responsive Availability and Delegation (1.1.5, 2026-10-22)

Delegation responds to its mounted Workbench panel width through a named container,
including a narrow panel on a wide screen. Date/time fields, cover selectors,
navigation, actions, supervisor search, long names and checkboxes fit without
page overflow. Audit history uses labelled cards below760px while retaining
semantic table/cell roles, caption, filters and server paging; wider tables keep
contained horizontal scrolling. The existing audit detail modal remains intact.
Email Template Configuration retains a visible 1px outer table border and 8px rounded corners at all panel widths. Only the separate heading divider is removed. Keep the table header corners rounded as well; preserve scrolling and mobile cards.
No API, authorization, timing, polling, dependency or platform changes.


Cases filters action forms/quick actions with current-viewer server hints,
canVote for groups and optional canApprove for ordinary tasks. Other viewers
retain full progress and assignment displays. No browser identity inference,
new fetch or polling. Group label is Approvers; progress uses Approval in
progress/Awaiting approval and scoped spacing. Source then Cases release only.

## Voting assignment presentation (2026-10-21)

CaseTaskAssignments consolidates current voter task presentation by exact stage
ID on Cases list/detail; same group across different invocations stays separate.
CaseGroupVotingAssignment shows group name in its heading and one labelled list
of assigned voter names, using the existing scoped directory resolver. Individual
task arrays/commands and paused recovery stay unchanged. No additional data fetch,
polling, API contract or platform change. Release mfe-cases only.

## Paused group correction (2026-10-21)

Cases uses optional Source groupId/groupName/canChangeGroup metadata for a
dedicated group display and supervisor-only paused-group editor. A scoped query
client loads choices on demand and sends stage/group IDs plus reason. Missing
capabilities stay read-only. Source owns original-creator/directory checks,
unchanged thresholds and atomic native voter/audit recovery. Active memberships,
individual/ordinary assignees and other cases remain fixed. No new dependency,
polling/origin or platform configuration. Release Source then Cases only.

## Current timed defaults (2026-10-21)

Delegation1.1.4 uses periodTiming.ts to seed current Singapore minute on a new
timed form and recalculate end=start+1 minute after start edits, including date
rollover. Saved edits retain their initial range; users can customize the end.
Source current-minute validation precedes the UI release. No API shape, polling,
schema or platform changes; preserve the user's All day text.

## All day description (2026-10-21)

Delegation1.1.3 deploys the user-authored whole-day time explanation as label text.
Timing/API boundaries and
runtime behavior are unchanged. No platform impact; deploy mfe-delegation only.

## Pending-task audit (2026-10-21)

Delegation1.1.1 explains Source's pending-only audit projection. Task liveness is
resolved through native public engine APIs before count/order/paging/export;
Needs attention stays visible for a pending task. Other evidence remains in DB.
There is no client page filter, full-history switch or additional polling.
Existing API response shape, personal scope, Status order and modal remain.
No platform impact; deploy Workflow Service then mfe-delegation only.

## Timed delegation periods (2026-10-21)

The UI deployment helper checks the current Source Workflow Service over HTTP;
it no longer requires the stopped legacy Workbench Flowable container. This
one-line correction was explicitly user-approved; all other guards remain.

Independent Delegation1.1.0 adds Availability.tsx and periodTiming.ts. Singapore
dates and minute inputs map to absolute timestamps independently of browser zone;
All day preserves old inclusive-day intent. Source owns validation, exact action
expiry and event-driven transfers with a60-second recovery fallback. Module
attention polling is60 seconds and pauses in hidden tabs. The additive contract
requires Source V19/V20 and metadata periodTimes; no gateway/shell or shared
Notification change. Dev-only SonarJS analysis and LCOV support CI quality checks.

## Delegation Status order (2026-10-20)

Module1.0.14 consumes Source's globally ordered audit page without client sorting.
Source applies Singapore day descending, native case-number presence, status
priority, then exact time/id descending before paging. UI headings/filter/caption
and CSV use Status; the wire outcome property/parameter remains compatible.
Dropdown matches priority with SKIPPED last. No platform impact; deploy Workflow
Service first then mfe-delegation only.

## Delegation JSON value rows (2026-10-20)

Module 1.0.13 continues Before data and After data immediately after Task in the
same detail table. Their value cells contain indented JSON from the existing
readable snapshot projection, with the same pale labels/white values as all rows.
Nested objects and arrays remain intact; technical IDs remain hidden. The
obsolete flattened-row renderer/helper is removed. API/storage/auth/filter and
modal lifecycle boundaries remain unchanged. Deploy mfe-delegation only; no
platform impact.

## Delegation snapshot tables (2026-10-20)

Module 1.0.11 renders the existing readable snapshot projections as accessible
Before/After label/value tables. Nested cover collections flatten into labelled
rows; no raw JSON or technical IDs are rendered. The projection and saved data,
API/query contracts, filters and modal lifecycle stay intact. Existing responsive
columns stack the tables on narrow cards. Deploy mfe-delegation only; no platform
impact.

## Readable delegation snapshots and filters (2026-10-20)

Module 1.0.10 projects existing beforeValues/afterValues into readable snapshot
panels below the detail table. Presentation uses explicit business-field mapping,
stable-ID/name matches and each side's saved dates; it hides technical references
without mutating API/cache/storage or making extra directory calls. Unknown
identities show Name unavailable. Audit UI drops ID filter state/controls and
offers all ten supported outcomes in a select. Existing authorized API queries,
server paging/export and modal sizing/lifecycle remain. No platform impact;
release mfe-delegation only.

## Delegation detail table (2026-10-20)

Module 1.0.9 replaces only the detail grid with an accessible four-row label/value
table using row headers. Scoped width/wrapping supports narrow cards while the
existing 80% workspace measurement, historical date projection, readable values
and modal lifecycle remain. No API/storage/platform changes; release only
mfe-delegation. Audit outcome values remain Source-owned.

## Readable delegation detail (2026-10-20)

Module 1.0.8 presents only original/delegate names, configured date range and task
name. Source owns optional historical periodFromDate/periodToDate projection,
derived from the period's saved lifecycle snapshot at/before each event. The UI
tolerates old responses via its own snapshot dates or an unavailable label; no
extra lookup or current-schedule substitution. Raw IDs/JSON remain stored and
exportable but are absent from the card. Responsive/modal behaviour remains.
Release Source Workflow Service then mfe-delegation only; no platform impact.

## Responsive delegation audit card (2026-10-20)

Module 1.0.7 resolves the existing shell main through its Shadow DOM host. The
native top-layer dialog occupies 80% of that visible workspace's width/height
and is centred within it, outside navbar/sidebar. A ResizeObserver on the external
main and viewport resize/scroll listeners update it without measuring its own
size; all observers/listeners stop on close. CSS auto-fit grids use actual card
width and container queries set narrow spacing. Shell/API contracts remain
unchanged; only mfe-delegation deploys. No platform impact.

## Delegation audit evidence card (2026-10-20)

Module 1.0.6 uses the browser's modal dialog top layer for audit evidence, keeping
it outside table layout and making the background inert. Backdrop clicks do not
dismiss it; Close and Escape restore trigger focus. Case number remains in the
table; evidence omits its duplicate business key but retains distinct raw keys.
No API contract, schema or platform changes; deploy mfe-delegation only.

## Test delegation and audit context (2026-10-20)

Delegation audit1.0.5 adds Case number and native execution origin as optional
Source projections; business keys are not assumed to be case numbers. Source
excludes test executions from automatic cover and retains skip evidence. This
release affects Workflow Service and mfe-delegation only, with no platform/schema
change. See [delegation](availability-delegation.md).

## Base group voting boundary (2026-10-19)

Source owns native multi-instance execution, V17/V18 snapshots/votes, original-case
creator lookup and validated voter authorization. Workbench designer defines
local group/thresholds; Cases displays aggregate/member progress and optional
canVote action availability. Local membership grants no roles. Source migration
gate and release precede frontend+Cases. No Java API or Notification source
replacement; RBAC/escalation remain deferred. See [group voting](group-voting.md).

## Independent delegation boundary (2026-10-16)

Delegation 1.0.2 keeps the same API boundary: its searchable dropdown uses existing scoped candidates API with cursor paging. Shell 1.0.1 opts /my/availability and child routes out of its legacy 1440 px content cap, using full width and one 24 px gutter; the MFE fills this host surface. The initial width correction requires frontend plus mfe-delegation release. Subsequent module-only edits remain independently deployable. No Cases/API rebuild or new runtime configuration is required.

Root mfe-delegation serves contract-1 hashed assets via /ui/delegation and mounts /my/availability. Own runtime/cache/styles dispose on unmount. Host client carries authentication; Source owns policy/audit/assignments, Java API owns verified forwarding and private inbox intake. First installation integrates shell nginx/registry; subsequent delegation UI releases do not rebuild Cases or shell. See availability-delegation.md.

## Current frontend/API boundary (2026-10-14)

Workflow dependency review (2026-10-15) uses Source publication/review APIs and Java Workbench personal subscriptions/inbox. Existing Status ordering and the draft banner expose it without a new module. Route-scoped TanStack Query caches pending review/watch state and polls visible drafts; it never replaces live BPMN. Apply/keep carries unsaved XML plus both revisions. See [feature contract](workflow-dependency-review.md).

Workflow dependency review (2026-10-15) uses Source publication/review APIs and Java Workbench personal subscriptions/inbox. Existing Status ordering and the draft banner expose it without a new module. Route-scoped TanStack Query caches pending review/watch state and polls visible drafts; it never replaces live BPMN. Apply/keep carries unsaved XML plus both revisions. See [feature contract](workflow-dependency-review.md).

Java source lives in the independent `C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api`
repository. UI Compose owns shell/MFEs only; API owns server networks, credentials,
registry, stores and sessions. Browser `/api` and `/ui/cases` paths and the
`backend:4000` alias stay stable. The local Docker API now runs Java; recovery and available-API parity passed,
and the original Node/PIF writers are stopped for rollback. UI-only maintenance preserves
existing LAN/TLS/registry files and never recreates an API. This reconciliation
changes no domain service, schema, Source Phase1/2 behavior or running container.

# Workbench frontend composition

Incident-to-monitor navigation carries an internal validated returnTo query value.
The monitor shows ← Back to Workflow Incidents only for that destination. Reload
and process return retain the current URL. Apply filters removes returnTo while
retaining incidentId; Clear removes all query parameters. Both dismiss the back link.
Direct visits, incidentId alone and other origins do not imply an incident back
link. This SPA-only navigation change uses existing routes and no API/session state.

Workflow incident case/event context is an additive read DTO from Workflow
Service, with no new browser API calls or notification ownership change. The
SPA separates caseNumber and displays activityName/type; raw IDs remain in the
details dialog. Execution Monitor stores applied filters in its existing route's
query string, so incident recovery links can narrow the first server-paged read
to the affected case/reference and retain that scope through reload/return.

For non-case incidents, the monitor carries incidentId to the owning Workflow
Service. The service scopes failed starts or root/recovered executions before
count/paging; the browser does not load/filter the full execution list or fabricate
case numbers. A visible scope notice and Clear retain normal navigation semantics.

Fixed Entra assignee fields use the shared mounted-view directory-name resolver
in both editable workflow drafts and immutable viewers. Picker names are shown
immediately; reopening resolves the stored identity through the existing gateway
API. Presentation never changes the BPMN ID or assignment authority. Reusable
assignee overrides share the same field; recipient email snapshots remain emails.

## RabbitMQ DLQ application feature retired (2026-10-13)

The user now requires Flowable recovery only. Workflow Incidents and the existing
supervisor-protected Retry workflow step remain. The retired
/workflow/dead-letters/notifications route redirects to /workflow/dead-letters;
no Notification DLQ screen, preview, recipient/history dialog or broker replay
client remains. Notification incidents retain safe status guidance and cannot
restart a workflow. Native Flowable APIs, approvals, case totals, email templates,
explicit email/reminders and personal inbox/SSE remain unchanged.

SMTP delivery retry remains separately protected by the Java gateway supervisor
guard and NotificationRecoveryAuthorization. The runtime variable/header are
NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE / X-Notification-Recovery-Key; legacy
key-file environment names and the existing host key file remain compatible.
No browser-supplied recovery key is trusted. UI releases build/test the SPA and
Cases and deploy only frontend/mfe-cases. Server recovery guards and credential
mounts belong to the API. The Java gateway now contains the verified recovery cleanup and uses the
existing server credentials; the old Node/PIF containers are stopped for rollback. No new platform traffic,
port or dependency is introduced by this frontend-only reconciliation.
Older Notification DLQ descriptions below are historical and superseded.


## Case approval route projection (2026-10-13)

Cases derives approval totals from pinned BPMN and existing Workflow Service
execution diagrams, without storing another execution ledger. Invocation-scoped
activity/child/flow history prunes unselected exclusive and conditional routes before expanding
reusable workflows. Shared post-merge and future sequential approvals remain;
parallel routes count together. Unknown alternative approval paths/repeated
approvals do not produce a numeric total. No backend/schema/platform changes;
only the Cases artifact consumes this calculation.

Cases is displayed as the top-level Workbench navigation item while retaining
the `cases` manifest identity and `/workflow/cases` route. One registry entry
owns that path. Display labels/groups do not change remote identity; keeping the
key also preserves Cases query/hash navigation and full-height mounting.

Navigation grouping and sidebar Recent shortcuts exclude entries explicitly
marked showInNavigation: false. The full authorised registry still drives
ModulePage routing, so Process Execution remains accessible from other modules
without a sidebar item. This visibility setting does not grant or revoke roles.

Cases created-date search submits optional createdFrom/createdTo to the owning
Case API, which counts and pages all matching records. The UI interprets dates
as inclusive Singapore days, preserves submitted filters during paging/refresh,
and keeps displayed creation timestamps in the same timezone. This additive API
change requires Case API before Cases deployment, with no gateway route change.

Cases presents state-based, plain-language workflow errors and routes users to
support with their case number. It has no workflow retry/recovery controls or
shortcuts; recovery remains in Execution Monitor. Optional error-message props on
shared task/directory controls apply only when Cases supplies them, retaining
operational defaults elsewhere. Backend diagnostics and APIs remain unchanged.

Current implementation retains the feature/workbench_gateway application base.
Local hosting moved to `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell`
on 2026-10-12. As of 2026-10-14, local UI deployment requires the current
`feature/workbench_ui_update` branch. The separate LAN setup helper still requires
`dev`; UI releases reuse existing LAN settings. Compose still reuses the
`workbench_appshell` project, infrastructure, named volumes and separately owned
service connections.

The unused local deployment helper in the retained UI/WorkBenchGateway checkout
was retired on 2026-10-14. It is not part of current local hosting. Current DEV
UI/API helpers and explicit LAN setup/renewal remain; legacy source and pending
work are preserved independently of the helper removal.

Workbench React SPA owns the persistent layout, Entra/Keycloak login, session handling, effective roles and one authenticated API client. Workflow and Email are local lazy-loaded pages compiled by frontend/package.json. Cases remains a contract-v1 manifest MFE, compiled independently from mfe-cases. The six business MFEs, including the UAM wrapper, remain independent packages.

flowable-shared-components/src is shared source compiled into each consuming artifact. It has no published version or runtime server. Cases has a separate React root, Shadow DOM and mount/unmount lifecycle; it receives plain Workbench capabilities and never imports shell context. Root business MFEs remain package-local.

The role-filtered /api/modules registry controls navigation and route resolution. APIs enforce verified identity and authorization separately. The independent Java gateway proxies the three external Workflow application services without consuming raw request bodies. Client, PDPA, search, export, notification, PIF and Reporting APIs run natively inside the main backend. The gateway serves the public Cases asset proxy at /ui/cases; external Workflow data uses authenticated /api/services/... paths, while PIF and Reporting use /api/pif and /api/reporting/reports. Their old gateway URLs remain compatibility aliases, not separate services.

Workflow Service owns Flowable authoring/execution, Case API owns business cases/configuration/calendars, and the separate Notification Service owns templates/delivery. This frontend integration changes none of their data or deployment ownership. The old local /api/workflow Flowable example is not the imported platform's API.

See [Workflow SPA integration](workflow-spa-integration.md) for folders, routes, exact commands, hosting and verification, and [ADR-001](decisions/ADR-001-workflow-email-spa-and-cases-mfe.md) for the accepted composition decision. Existing PIF/Reporting and business-feature details remain in README.md and the gateway/federated integration guides.

## Local Docker composition

The SPA Workflow surface is a flex-growing root whose height comes from its
parent. Its ResizeObserver publishes --workspace-height for child pages only.
Root selectors explicitly include workflow-platform-root so CSS isolation does
not convert them into descendant selectors. The root height must not be driven
by its own measured variable; otherwise shrinking latches the previous height.

The local release helper probes API health/readiness and, when Cases is not
selected, its API-proxied manifest before any build/replacement. API readiness
covers domain upstreams but not Cases static assets. Selected Cases is verified
after replacement. Bounded HTTP retries retain integration checks and identify
failed endpoints without logging response bodies or starting unselected services.

The frontend image compiles Workbench, Workflow and Email into static SPA assets served by nginx on 5173. Browser routes fall back to that SPA entry; `/api/` and `/ui/cases/` proxy to the gateway before fallback. Cases remains its own nginx asset image on 5189. The gateway joins the existing external Source network, uses internal Workflow/Case DNS and reaches Notification on host port 8082. Recovery keys are read-only server mounts, separate from browser assets.

`local-deployment/deploy-local.ps1` builds/replaces UI containers under the existing Workbench Compose project, preserving infrastructure and named volumes. Workbench database host ports 5436/5435 coexist with Source 5433 and Notification 5434. Reachability probes use the three Spring services' actuator endpoints. Authentication stays enabled with this checkout's Entra configuration; PIF/Reporting APIs use verified user authentication directly, not separate Keycloak M2M clients. The existing pifdata volume is attached to the backend. See [deployment setup/status](../docs/deployment.md).

## Repository test and deployment checks (2026-10-12)

The deployment defaults include UAM assets on 5179, with a selected-service manifest probe; its external backend remains separately owned. The repository test script runs both frontend host and Flowable suites, retains all six business remote checks and the independent Cases build, and uses host port 5435 for opt-in Workbench database tests (`-LocalDatabaseUrl` overrides the test connection).

## Signed-in actor attribution (2026-10-08)

The existing authenticated gateway owns Workflow, Case and Email template audit attribution. It derives `X-Actor` from verified token identity as `entra-<tid>-<oid>`, preserving directory compatibility and separating identity from mutable names. Feature clients send no fixed actors; unsupported identities cannot reach write endpoints. Domain handlers already persist this header, so Java services, Notification Service and database schemas remain unchanged. Existing task-assignee/approval checks and display-name headers are preserved. Directory-backed history renders names when available and the stable ID otherwise; historical records remain intact. See [ADR-002](decisions/ADR-002-verified-workflow-actor.md) and [implementation/acceptance](workflow-spa-integration.md#signed-in-actor-attribution-2026-10-08).

## Durable case inbox and SSE (2026-10-08)

Source Workflow Service adds transactional task intent capture (V12), native CASE
root correlation and background assigned-user/group expansion. Workbench's
credential-protected intake commits personal alerts and dedup receipts together.
Its shared navbar uses the existing bearer/session-aware client for per-user SSE
snapshots; gateway database reconciliation runs every two seconds. Reconnects use
the durable inbox, and session checks do not extend idle activity. Case API,
Cases MFE and shared Notification Service retain ownership. See
[ADR-003](decisions/ADR-003-case-interaction-inbox-sse.md) and
[contracts, configuration and limitations](case-interaction-notifications.md).


## LAN HTTPS access (2026-10-08)

The optional LAN override adds an nginx TLS listener in the existing frontend container on 5443, forwarding to the unchanged 5173 SPA/API listener. A generated mounted module registry makes all MFE manifests same-origin without rebuilding remotes. The LAN SPA build resolves Entra redirects to the browser origin; each exact origin must be registered with Entra. No domain-service, data or notification ownership changes. See [deployment and client prerequisites](../local-deployment/LAN-ACCESS.md) and ADR-004.
## Global workflow incidents (2026-10-12)

The supervisor Workflow Incidents SPA page at `/workflow/dead-letters` uses the
existing Workflow Service global incident API and per-incident event history,
including failed starts without engine instances. Defaults include all statuses
and categories. Recovery remains in existing task execution/Execution Monitor
commands. The retired `/workflow/dead-letters/notifications` child route now
redirects to Workflow Incidents; SMTP retry remains service-owned. The
gateway registry changes its label while retaining key/path/role restrictions.
No domain service rebuild, migration, engine-table query or inbox/SSE change.

## Default authenticated page (2026-10-14)

The shared authenticated router redirects the home entry / to /workflow/cases
with replace semantics, opening Cases inside the existing Workbench layout after
Entra/Keycloak sign-in. Direct module/case URLs and their query/hash remain intact;
Back does not return through a redirect loop. This is a frontend-only change:
provider callback registration, gateway routes/registry and Cases artifact are
unchanged. Build/release frontend only, retaining the existing LAN settings.

## Contextual Process Execution return navigation (2026-10-14)

Process Execution shows one Back link for the originating module: Workflow
Incidents, Execution Monitor or Workflow Editor. Process links carry a validated
application returnTo URL, preserving query/hash through reload/new tabs; child
executions keep the same module destination. A directly opened/legacy execution
URL defaults to Execution Monitor. The separate View workflow for this execution
action still opens the exact pinned version. No backend/API/history/authorization
change or browser-history guessing is needed. Only the Workbench SPA is rebuilt;
Cases/shared tooling and all independently owned services remain unchanged.
## Access Rights delivery (2026-10-22)

The independent Access Rights MFE uses key access and /admin/access. Local shell
and LAN routes load /ui/admin/manifest.json; Java forwards only the public
manifest/hashed JS to existing mfe-admin:80, never user credentials. RBAC data and
commands remain authenticated at the Java API. Dev deployment includes access in
the frontend's existing static-module init-copy volume and gateway registry.
The shared MFE Dockerfile uses Node26.13.0 for every package and uses the current unprivileged static-image
convention. No new cloud service, public origin, data migration or background work.

## LOCAL approval-group catalogue (2026-10-22)

Editor and Cases recovery label their choices as local approval groups managed
in Access Rights. The existing gateway catalogue filters active source=LOCAL
before search/paging. Saved references outside the catalogue remain visible, and
the UI never silently replaces them. Runtime still resolves existing Entra/legacy
groups and validates eligible voters. No schema, new API shape/origin, background
work or application-role grant. No platform impact; gateway and both consuming
UI images are independently released with existing overlays.
## Approval threshold bounds (2026-10-22)

PropertiesPanel passes threshold values into ApprovalGroupField. Its existing
query scope reads authenticated selected-group metadata independent of list pages,
then derives integer bounds and accessible inline errors. Counts stay server data,
never BPMN attributes; values are not clamped. Source Validate/Publish rechecks
membership, while runtime applies creator/directory exclusions and deadlock rules.
No new polling, schema, client auth/storage, external host or platform change.
Workflow Service precedes frontend-only release; other UI artifacts remain compatible.
