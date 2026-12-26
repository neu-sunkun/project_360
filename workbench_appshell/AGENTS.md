# Agent guide — Workbench frontend and MFEs

## Local deployment is part of completion (2026-11-23)

The user reaffirmed that changes must be deployed locally first unless explicitly
specified otherwise. After validation, deploy only affected services, retain their
current authentication/configuration and save rollback images. Coordinate required
owner migrations and API deployment before affected MFEs/shell. Verify the served
application before reporting completion; builds alone are insufficient. Discover
the active runtime from container labels instead of dated runtime notes below.
This does not authorize an EKS deployment, commit or push.

## CDB and local deployment (2026-11-13)

The user explicitly requires local deployments to work regardless of Git branch
name. This supersedes the historical feature/workbench_ui_update-only local
release rule below. deploy-local.ps1 now validates an identifiable unchanged HEAD
before build/replacement; it does not restrict named branches or detached checkouts.
Selected-service, rollback, auth/config/LAN/TLS and infrastructure preservation
still apply. Full upstream checks remain the default. The explicit
AllowExistingDegradedUpstreams mode records the gateway's existing upstream
baseline and rejects any previously-up dependency becoming unavailable; it does
not repair, start or reconfigure independently owned services.

CDB is package-local mfe-cdb (key cdb), with its own contract-v1 manifest at
/ui/cdb/manifest.json locally and /modules/cdb in the cloud init-copy model.
The existing /clients/inhouse-systems/cdb path uses longest-path selection; the
Regulatory Services chooser links there and must never import CDB source. Keep
PDPA/RWS in mfe-inhousesystems. The injected host client calls /cdb/workspace;
workbench_backend forwards verified signed context to sibling cdb_service.
The user has authorized live read integration: filtered/paged CDB records and audit
history are read by cdb_service using its restricted reader and GOLD-first views.
The user now authorizes audited CDB create/edit through the injected host client and gateway. cdb_service alone owns transactional writes; GOLD remains read-only. Retain separate tax risk, joint
account/holder assessment scopes and ID-derived Multiple accounts in every area.

## PIF formatted email previews

PIF Review renders the service's display-only `htmlBody` with package-local DOMPurify, an empty-sandbox
`srcDoc` iframe, no-referrer and a restrictive CSP. Preserve email tables, merged cells and safe original styles;
never insert email markup into the host DOM or enable iframe scripts/same-origin. Remove navigation and external
resources. Missing HTML (including old runs) falls back to escaped plain text. Bedrock receives the subject and
body text, never HTML. Keep the sanitizer bundled in PIF Review.

## Current local API runtime (2026-10-27)

Gateway, Workflow and Case API now run in JWT mode in local kind-workflow-jwt-local.
The existing frontend/LAN URLs and backend:4000 alias are retained by a non-root
TLS-verifying routing bridge. UI images/config/registry were not replaced; Nginx
was reloaded after DNS cutover. The user confirmed Cases loads successfully.
Retained Node backend/PIF and old Java/Source containers stay stopped. Do not start
backend or pif-service when releasing UI modules; they would create duplicate
writers on the existing shared PIF files. Preserve all UI release/branch guards.
Source docs/runbooks/local-workflow-cases-jwt.md owns runtime status/rollback.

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

Availability1.3.1 keeps the new-period form hidden until Add New unavailable period
is selected in My availability. Close editor or successful save/refresh closes it;
failed/uncertain saves retain entered values and the existing processing protection.
Existing row edits and department read-only scope stay unchanged. Release only
mfe-delegation; no API/schema/config/timer/platform change.

Availability1.3.0 displays unavailable periods as a horizontally contained table
with25 server-paged records. My availability sorts Active/Scheduled/Ended/Cancelled;
Department availability automatically reads all other authorized department owners,
ordered by status then alphabetic name, with applied Person name/Period from/Period
to/Status filters. Empty success says No records found; pending/error are distinct.
Dates overlap inclusive Singapore days. Use the dedicated department-periods API;
never fall back to personal/global data on old/unavailable servers. Source batches
cover rules; frontend makes no row directory/metadata calls. Keep owner-only
commands, non-dismissible processing and dirty revisions across background refresh.
Release Source Workflow first with the existing gate/all overlays, then only
mfe-delegation. No schema/dependency/new timer/config/platform changes.

Workflow Editor detects another session's saved/replaced/published draft through
existing dependency-review live invalidation and 60s recovery. Show a Cases-style
light-yellow rounded notice with inline Refresh; preserve the unsaved canvas and
disable editing/Save/Validate/Publish until explicit Refresh. Refresh loads the
latest saved draft or immutable published workflow, replacing local edits only
after successful reads. Action-time stale/missing-draft conflicts use the same
notice. Keep normal own-save zoom/undo and dependency review intact. Frontend-only
release; no API/schema/config/timer/platform changes.

Cases uses the additive Workflow tasks/case-page batch read for visible unfinished
rows. Render case rows and permit paging before tasks finish; disable pending,
stale or submitted approval/assignment controls. Abort superseded task requests
and ignore their results; failed rows retain evidence with Retry without blocking
fresh rows. Preserve session snapshots and filters. Workflow names are keyed by
workflow key within the mounted view, reused across pages, fetched for unseen keys
and reloaded on explicit Refresh/filter changes. A read-only approval assignment
does not load an editable user catalogue. Old Workflow servers fall back to the
existing five-wide reads only on absent-endpoint404/405/501, never401/403/503.
Release Source Workflow Service first with existing migration/overlay guards,
then only mfe-cases; build the SPA for shared-source compatibility. No platform
impact, schema/config/credential/new timer or gateway/Case API/shell replacement.

All Cases prompt notices share a light yellow background, rounded border, 12px
vertical spacing and rounded bordered action buttons, including errors and live
update/recovery messages. Preserve alert roles and existing behavior. Update notices use the exact message
"New case is available. Click Refresh to see latest update", with Refresh as an
inline rounded bordered button. Keep the existing refresh and snapshot behavior.

## Preserve Cases browsing results (2026-10-23)

Use session-bound Case API V10 snapshotToken while paging, including page-size
changes. Once browsing later pages starts, retain old results on Next/Previous/
return-to-first until Refresh. Scoped updates show a message/Refresh without data
fetch. Refresh keeps filters, drops token and resets page1; Search/Clear creates a
current result set and resets page1. Initial page1 remains automatic. No focus
listener or new polling. Current access denial clears records and invalidates old
in-flight reads. Disable approval controls awaiting updates. Snapshot410 offers
explicit Refresh, never silent new results. Backend session scope/expiry/current
authority remain mandatory. Release gateway then gated Source V10 then mfe-cases
only; preserve all overlays/LAN/TLS/rollback. See docs/cases-recovery.md/ADR-024.

## Preserve Cases browsing results (2026-10-23)

Use session-bound Case API V10 snapshotToken while paging, including page-size
changes. Once browsing later pages starts, retain old results on Next/Previous/
return-to-first until Refresh. Scoped updates show a message/Refresh without data
fetch. Refresh keeps filters, drops token and resets page1; Search/Clear creates a
current result set and resets page1. Initial page1 remains automatic. No focus
listener or new polling. Current access denial clears records and invalidates old
in-flight reads. Disable approval controls awaiting updates. Snapshot410 offers
explicit Refresh, never silent new results. Backend session scope/expiry/current
authority remain mandatory. Release gateway then gated Source V10 then mfe-cases
only; preserve all overlays/LAN/TLS/rollback. See docs/cases-recovery.md/ADR-024.

## Cases recovery revisions (2026-10-23)

Cases list/detail use useCaseLiveRefresh with protocol-2 authorized revisions,
retained failed-read retries, stale/Retry feedback and a silent-stream watchdog.
No full-data periodic refresh on a healthy protocol-2 connection. Keep the legacy
60s fallback only until the server advertises revisions, and keep all other module
timers. X-Case-Revision is captured before snapshot data; old/duplicate signals
only cause authoritative reads. Never replay decisions during recovery. Disable
stale/submitted task controls, preserve fresh unrelated rows and clear records on
denied reads/streams. Abort on unmount; keep credentials/session handling in the
host client. Source Case API V8 and its explicit migration gate precede this
mfe-cases-only release. Preserve LAN/TLS/overlays and rollback images. No gateway,
Workflow Service, shell or shared Notification replacement. See docs/cases-recovery.md.

Case-opening actions say View case. Reserve Review approval for BLOCKED voting
groups whose current verified canChangeGroup capability permits approver changes.
Cases must not register a window focus refresh handler. Retain live updates,
failed-read retries, hidden-tab deferral and visibility recovery.

## Immediate Cases live transport (2026-10-22)

hostFetch must request SSE with the injected authenticated Axios client's fetch
adapter and responseType=stream, passing the readable body directly to Response.
Never buffer/stringify event streams. Preserve the gateway path allowlist,
token/session interceptors, abort signals, HTTP status and ordinary JSON behavior.
Keep coalesced authorized refresh and subscription cleanup. Cases uses the
no-focus and protocol-2 recovery rules above; other modules keep their
existing 60s/focus recovery.
The Cases built-artifact check uses a loopback HTTP fixture to prove a visible row
refreshes before stream completion and unmount closes the connection. Release
only mfe-cases for this Cases correction; no backend/schema/config/platform change.

## Owner-managed availability (1.2.0, 2026-10-22)

Source owns authorization: ordinary users see/manage only their own periods;
supervisor/HOD/superadmin may view others only in their current exact nonempty
department and never create/edit/cancel for another owner. Department availability
is read-only, including selecting oneself there; use My availability for writes.
Hide incoming-cover navigation from ordinary users; Source scopes its read API,
audit/export and attention by authorized period owners before count/paging.
Use server metadata, never caller role/department guesses. User search consumes
department-bound nextCursor. Earlier supervisor management is superseded.
Attention shows loading, successful empty, initial failure and failed-refresh
staleness with scoped Retry. Keep existing60s/focus/live invalidation and backend
cover retries. Save/cancel uses a native non-dismissible modal with disabled
workspace plus capture-phase mouse/keyboard/submit guards through command and
refresh. Preserve unsaved values and original edit revision across background
refresh; uncertain results require checking current status before retrying.
No new polling/schema/config/dependency/platform change. Release Source Workflow
Service first with existing gate/all overlays, then only mfe-delegation1.2.0.
Browser/OS force-close cannot be prevented or roll back an accepted server write.

## Responsive Availability and Delegation (1.1.5, 2026-10-22)

Delegation responds to its mounted Workbench panel width through a named container,
including a narrow panel on a wide screen. Date/time fields, cover selectors,
navigation, actions, supervisor search, long names and checkboxes fit without
page overflow. Audit history uses labelled cards below760px while retaining
semantic table/cell roles, caption, filters and server paging; wider tables keep
contained horizontal scrolling. The existing audit detail modal remains intact.
Email Template Configuration retains a visible 1px outer table border and 8px rounded corners at all panel widths. Only the separate heading divider is removed. Keep the table header corners rounded as well; preserve scrolling and mobile cards.
No API, authorization, timing, polling, dependency or platform changes.


## Group threshold member bounds (2026-10-22)

ApprovalGroupField owns the selected-group count and both threshold controls.
Use authenticated metadata-only approval-groups/{id} through TanStack Query,
independent of catalogue paging/search; never persist counts into BPMN or silently
clamp entered values. Set min1/max=min(100,current count), integer step, accessible
inline errors and scoped invalid styling. Read errors stay visible; Source
Validate/Publish rechecks current distinct members and fails closed. Runtime
creator/directory/deadlock/snapshot rules remain independent. No new polling,
dependencies, schema, config or platform change. Release Source Workflow Service
first with its existing gate/overlays, then frontend only; Cases stays compatible.

## LOCAL approval-group choices (2026-10-22)

Workflow Editor and paused Cases group replacement offer active LOCAL-source RBAC
groups only when enabled/non-suspended/non-deleted memberCount>0 (gateway filtering),
managed in Access Rights. Gateway filters before search/paging; do not
filter the loaded page or infer policy from names. Keep saved Entra/legacy values
visible without auto-selection/migration. LOCAL RBAC IDs remain rbac-UUID. Runtime
eligibility and existing role checks remain; no schema/role grants/new polling.
Release gateway first, then frontend+mfe-cases with existing LAN/TLS overlays.
No Workflow Service/Case API/delegation/admin/Notification replacement required.

## Access Rights deployment (2026-10-22)

User explicitly included Access Rights in release scope. Independent mfe-admin
uses module key access at /admin/access, type federated, same-origin manifest
/ui/admin/manifest.json and admin/superadmin roles. The mounted LAN registry can
override the bundled gateway registry: update only access, keeping a rollback copy
and every other entry/settings unchanged. The UI release helper probes both API
and shell asset paths. Existing RBAC API authorization stays authoritative.
Cloud dev descriptors include mfes.access and matching gateway MFE_KEYS; the
EKS images build every package on Node26.13.0 (deployment/docker/build-dist.sh, run before docker build) and retain the existing init-container static-copy model,
not a new pod/service. No new browser origin, credentials, schema or polling.
Local releases replace only Java API and mfe-admin with existing overlays and
gates; PDPA remains explicitly deferred. See docs/decisions/ADR-005-access-rights-deployment.md.

## Workflow/Cases live invalidations and RBAC (2026-10-22)

Workflow authoring/group progress, Cases and delegation use the shared abortable
SSE parser and coalesced authorized refresh. Retain 60s recovery/focus refresh,
stop terminal group refresh, and never overwrite unsaved author work. Query
callbacks/busy state must not recreate the subscription on every loading change.
RBAC group selection searches/paginates stable rbac-UUID IDs; published local IDs
remain compatible. Server owns current-role/department/case scope; do not infer
authority in UI. Backend/gateway integration and V21 precede frontend, mfe-cases
and mfe-delegation release. Existing deployment branch/LAN/guard rules remain.
See Source docs/workflow-cases-live-rbac.md and ADR-021. No unrelated module edits.
Delegation's Docker context is now the repo root with its Dockerfile-specific
allowlist: only its own sources and the shared live/runtime parser files are
included. Its cloud descriptor tracks those shared inputs. Do not copy local
environment files or depend on another UI's runtime/build artifact.

## Approver wording and action visibility (2026-10-21)

Use Approvers for the consolidated assignment label/list; Approval in progress
and Awaiting approval for group progress. Keep spacing scoped to group/progress
selectors. Case detail action forms and list quick actions use canApproveTask:
assigned group tasks require server canVote=true, ordinary tasks canApprove=true.
Missing ordinary capabilities fail closed; no identity/role guessing. Do not
filter progress, assignment displays or underlying decision data. Generic
designer/test panels stay unchanged. No extra requests/polling/dependencies.
Release Source Workflow Service (optional read hint) then mfe-cases only; no
schema/platform/config/gateway/Case API/shared Notification change. SonarJS
recommended rules apply without suppressions; actual server gate is separate.

## Consolidated voting assignment display (2026-10-21)

Cases list/detail use CaseTaskAssignments to group display by groupVoting.stageId,
never by group name/ID alone. Keep original task arrays/IDs for decisions/actions.
Show group name in one bold Approval group heading and current voter names in a
single labelled list with aligned rows. Keep distinct stages and ordinary tasks
separate, reuse mounted directory-name cache and preserve paused-group controls.
No new API/data/polling or permissions. UI-only mfe-cases deployment; no platform
impact or backend/schema/config change.

## Paused approval-group recovery (2026-10-21)

CaseTaskAssignee routes group voting to CaseGroupVotingAssignment. Show saved
group/paused reason instead of an empty individual assignee select. Render edit
only for BLOCKED plus server canChangeGroup=true; missing capabilities keep old
APIs read-only. Load catalog only when opening the editor via scoped TanStack
Query with cancellation/cleanup. Require a reason and submit task/stage/group
IDs to PUT tasks/{id}/approval-group. Source reauthorizes Entra sup and validates
creator/directory/unchanged thresholds, then commits native tasks and audit.
No editing individual voters, active/decided groups or ordinary approvals. Keep
explicit form buttons, no lint suppressions/technical error leakage. Release
Workflow Service then mfe-cases only; no dependency/polling/origin/schema/platform/
gateway/Case API/shared Notification change. See docs/group-voting.md.

Delegation1.1.4 new timed defaults use current Singapore minute and end=start+1
minute. Keep conversions in periodTiming.ts; start-date/time changes update end
date/time together, including midnight/year/leap-day rollover. Preserve saved
times on edit and the exact user-authored All day description; custom end edits
remain allowed. Source must allow/recheck the current minute before UI release.
No schema/platform impact or added polling. Deploy Workflow Service then only
mfe-delegation, with standard lint/type/test/build/artifact checks.

Delegation1.1.3 retains the user's exact saved All day checkbox description,
including “from 12am until the end of each day.” Do not substitute proposed copy
when the user asks to deploy wording already saved in code.
Accessible-name queries must allow that description. Timing semantics and API
contracts are unchanged; release only mfe-delegation, with no platform impact.

Delegation1.1.1 public audit/CSV is pending-task-only, including Needs attention.
Source resolves current active Flowable tasks before count/order/paging; do not
filter only the loaded page or infer liveness from outcome ACTIVE. Keep all
other events in DB and retain readable modal/snapshots, filters and Status order.
Deploy Source Workflow Service then only mfe-delegation; no schema/platform
change. No public all-history toggle or added browser polling.

UI deployment prerequisite correction (2026-10-21, explicitly user-approved):
local-deployment/deploy-local.ps1 no longer requires the retired Workbench Flowable
container. The current Source Workflow Service remains covered by its existing
HTTP health probe, alongside Case API, Notification and the independent Java API.
Keep all other required infrastructure, branch, configuration and LAN/TLS guards.

Delegation1.1.0 keeps all date/time conversion in periodTiming.ts using Singapore
UTC+08 independently of the browser zone. Preserve All day compatibility, exact
end-exclusive windows and midnight end dates when editing. Availability.tsx owns
the form; Source validates authority and times. Time inputs require metadata
periodTimes=true after Source V19/V20 and all serving replicas support them.
Retain60-second visible attention polling, independent module ownership and the
existing audit table/modal layout. Run module lint, TypeScript, test:coverage,
production build and artifact verification. SonarJS recommended rules must pass
without suppression; server SonarQube acceptance requires configured CI evidence.

Delegation1.0.14 labels the audit column, filter, caption and All statuses option
with Status wording; internal JSON/query outcome remains compatible. Dropdown
priority: ACTIVE, NEEDS_ATTENTION, SUCCEEDED, RETURNED, SUPERSEDED, APPROVED,
REJECTED, REVIEWED, CLOSED, SKIPPED. Source sorts before paging by Singapore
calendar day descending, real case-number presence first, then that priority,
with exact time/id descending ties. Never sort only the loaded UI page or infer
case ownership from business-key text. CSV shares this order and Status header.
Keep current six-row modal, JSON projection, filters and server authorization.
Release owning Workflow Service before mfe-delegation only; no platform/schema,
shell/Cases/gateway/Notification change.

Delegation 1.0.13 uses one continuous six-row detail table: Original user,
Delegate, Period set, Task, Before data, After data. JSON rows follow Task in the
same tbody with no separate table/gap. All labels use the same pale background;
all values use white, with transparent JSON pre backgrounds. Keep indented nested JSON
structure/empty arrays and {} instead of flattening fields into separate rows.
Use the existing readable projection, never raw ID-rich snapshots. Text must wrap
inside the modal; preserve the shared row widths/borders, 80% workspace, Close/Escape/focus,
background protection, removed ID search and Outcome dropdown. This supersedes
the earlier separate snapshot tables. No API/schema/storage/platform change;
deploy mfe-delegation only.

Delegation 1.0.11 renders Before/After as semantic label/value tables, replacing
the pretty JSON presentation. Preserve the existing readable snapshot projection
and hidden IDs. Flatten nested cover labels into rows without mutating values;
empty collections show None and empty snapshots have a clear no-details row.
Keep row headers, wrapping, side-by-side/narrow stacked layout, 80% workspace,
modal lifecycle and current filters/dropdown. This supersedes the earlier pretty
snapshot/{} display guidance. Deploy mfe-delegation only; no platform/API/schema
or stored evidence change.

Delegation 1.0.10 restores Before/After as side-by-side pretty snapshot panels
(stacked on narrow cards) below the existing four-row detail table. Render only
known business fields via auditPresentation.ts; map exact identity matches to
saved names, prefer each snapshot's explicit nested cover names, never guess an
unknown assignee or display raw IDs. Preserve each side's own dates, flags and
status; never substitute the current schedule into a historical snapshot. Empty
display projections show {}. Do not mutate/drop stored evidence or change exports.
Audit search exposes name/description, Case number, action, outcome and date
range only; remove owner/delegate/period/task/execution ID fields and query state.
Outcome uses All outcomes plus the full ten supported producer values, not only
values on the loaded page. Keep the list in sync with Source producers. Server
authorization/filtering/paging/export remain unchanged. Preserve 80% workspace,
table names, Close/Escape/focus and no background dismissal. Deploy mfe-delegation
only; no API/schema/platform change. This supersedes earlier no-snapshot guidance.

Delegation 1.0.9 replaces the detail-card grid with a semantic two-column table:
four rows, labelled with th scope=row, values in td. Keep the same four readable
fields and hidden IDs/raw snapshots. Scoped fixed table layout and wrapping must
override the audit-list cell minimum widths/nowrap so narrow modals remain usable.
Preserve 80% workspace frame, Close/Escape/focus and no backdrop dismissal.
This supersedes the previous modal grid requirement. Release mfe-delegation only;
no API/schema/platform change. The ten delegation audit outcomes are documented
in docs/availability-delegation.md; do not confuse them with case approval results.

Delegation 1.0.8 supersedes earlier detail-card contents: display only Original
user and Delegate names, Period set (inclusive Singapore date range) and Task
name. Never render raw identities, technical fields or Before/After JSON in this
card; all raw evidence remains in the API/storage/export. Read optional server
periodFromDate/periodToDate, falling back only to dates in that event's own saved
snapshots, otherwise Period dates unavailable. Do not substitute today's schedule
or identity IDs for missing names. Preserve table case numbers, 80% workspace
sizing, responsive grid, Close/Escape/focus and no background dismissal. Release
Source Workflow Service first for historical date projection, then mfe-delegation
only. No API gateway/shell/Cases/schema/platform/configuration change.

Delegation 1.0.7 fits the top-layer audit dialog to 80% of the visible outer shell
main width/height, centred outside navbar/sidebar. Resolve main from the MFE
shadow host; intersect its rect with the visual viewport to handle short windows,
zoom and the on-screen keyboard. Observe only the external main and viewport,
never measure the dialog to drive its own size. Clean up observers/listeners on
close/unmount. Detail and snapshot grids auto-fit their available card width;
container queries adjust compact spacing. Preserve Close/Escape, backdrop click
behaviour and local blank case-number cells for TEST. No shell release or API,
schema/configuration/platform change; deploy mfe-delegation only.

Delegation 1.0.6 audit evidence uses native modal dialog in the module's shadow
root. Keep Case number in the table only, and omit the evidence business key when
it duplicates that number. Retain distinct raw keys for technical evidence.
Background clicks must not dismiss the card; retain explicit Close, Escape,
native modal focus containment and focus restoration. Responsive evidence cards
scroll independently with Close visible. Release mfe-delegation only; no API,
schema or platform configuration change.

Delegation1.0.5 audit shows optional server caseNumber/executionOrigin in a separate
Case number column. Never infer a case from businessKey format; retain distinct raw
keys in evidence and the business-key filter. TEST shows Workflow test; missing old metadata shows Unavailable.
Source records TASK_COVER_SKIPPED_TEST and excludes native root tests/reusable
children before Graph checks; existing automatic pending test cover returns only
when recorded assignment still matches. Release Source then mfe-delegation only.
No shell/Cases/API/shared Notification/schema/platform change.

## Base group voting (2026-10-19)

Designer Approval mode GROUP_VOTING persists local group ID and positive integer
approval/rejection thresholds in canonical app attributes. Source compiles native
parallel multi-instance tasks and owns creator exclusion, snapshots, authorization
and outcomes. Group membership is operator-configured selected Entra users while
RBAC is pending, never a role grant. Do not expose editable assignee/claim/cover or
parent assignee overrides for group votes. Cases weights totals by thresholds,
uses durable stage snapshots, and enables actions only with optional server
groupVoting.canVote; server commands reauthorize. A partial rejection is not a
final rejection. Read contracts tolerate old APIs. Query clients are scoped to
their mounted component, abort on cleanup and poll only relevant voting cases.
Release Source with gated V17/V18 first, then frontend + mfe-cases using existing
DEV helper/LAN configuration. No API/shared Notification deployment. No escalation,
reminders or blocked-stage recovery in this base. See docs/group-voting.md.

Delegation 1.0.4 uses Keep schedule to dismiss cancellation, blue secondary for keeping/saving and red primary for confirming cancellation. User ordering belongs to the Source directory query before paging; do not fetch all results or sort a page independently. Release Source ordering first and mfe-delegation UI independently; no platform impact.

Delegation period row actions use Edit with the blue secondary class and Cancel with the red primary class. Reuse the existing shared module color rules; retain explicit button types and cancellation confirmation.

Delegation 1.0.2: retain the on-demand dropdown's debounced server search, cursor paging, explicit stable-identity selection, keyboard support and outside-click/unmount cleanup. Do not preload all directory users or restore the card grid. Module fills its host width with no extra side padding. Shell 1.0.1 removes its 1440 px cap only for /my/availability and child routes, retaining a single 24 px shell gutter. The width correction needs frontend + mfe-delegation release; subsequent module-only edits deploy mfe-delegation alone. No platform impact or API change.

Delegation navigation is under Administration (order 49); /my/availability and staff roles remain unchanged. This is registry metadata only, with no platform impact or service replacement.

## Independent delegation (2026-10-16)

Root mfe-delegation mounts /my/availability (contract 1, key delegation). Keep own lock/build, Shadow DOM and request/cache cleanup. Do not import Cases or bundle into frontend. Source owns policy/audit/V15/V16; Java API owns verified headers, private intake, asset proxy and registry. Initial selection is Singapore + exact department + shared Entra group. First installation needs shell nginx/registry integration; later UI releases deploy only mfe-delegation. Preserve live LAN registry/TLS, never overwrite other registrations. See docs/availability-delegation.md.

## Workflow dependency review (2026-10-15)

- Keep Needs review in the existing workflow Status column; sort before Draft, then other states. Optional-compatible `needsReview` is a projection, not a new lifecycle enum/module.
- Opening a draft claims author editing through a short Source transaction. Route-scoped TanStack Query5.104.3 handles review/watch cache, cancellation, focus refresh and10-second visible-tab draft polling. Drop query clients on route/account unmount. Never import polled XML into the canvas. Apply/keep submits live XML with draft/review revisions, makes the editor briefly inert and preserves canvas on conflict; normal save/validate retains zoom/undo.
- Personal watching uses only `/notifications/workflow-watches/{UUID}` through the host authenticated client. Never widen that allowlist to internal publishers/general notification resources. API derives identity and checks current workflow access; watch grants no ownership/authority. No browser credentials/recipient IDs.
- Deploy independent Java API watch schema and Source V13/V14 first, SPA last. Shared source requires Cases build/check compatibility, not Cases replacement for authoring additions. Preserve other pending changes and LAN/TLS. See docs/workflow-dependency-review.md.

## Workflow dependency review (2026-10-15)

- Keep Needs review in the existing workflow Status column; sort before Draft, then other states. Optional-compatible `needsReview` is a projection, not a new lifecycle enum/module.
- Opening a draft claims author editing through a short Source transaction. Route-scoped TanStack Query5.104.3 handles review/watch cache, cancellation, focus refresh and10-second visible-tab draft polling. Drop query clients on route/account unmount. Never import polled XML into the canvas. Apply/keep submits live XML with draft/review revisions, makes the editor briefly inert and preserves canvas on conflict; normal save/validate retains zoom/undo.
- Personal watching uses only `/notifications/workflow-watches/{UUID}` through the host authenticated client. Never widen that allowlist to internal publishers/general notification resources. API derives identity and checks current workflow access; watch grants no ownership/authority. No browser credentials/recipient IDs.
- Deploy independent Java API watch schema and Source V13/V14 first, SPA last. Shared source requires Cases build/check compatibility, not Cases replacement for authoring additions. Preserve other pending changes and LAN/TLS. See docs/workflow-dependency-review.md.

## Validated local changes deploy by default (2026-10-15)

The user requests local Docker deployment after authorized application changes
pass relevant tests/builds, without a separate deploy request. Explicit read-only,
analysis-only or no-deploy instructions take precedence. This is agent-driven
deployment after validation, not continuous file watching or a Git push trigger.
Use local-deployment/deploy-local.ps1 with only affected UI services, save a rollback
image, and verify health/deep links/assets. Preserve current local/LAN/TLS/registry,
API containers, data volumes and independently owned services. Coordinate an
owning-service release first when a UI change needs its new contract. Follow
branch/configuration guards and report blockers instead of bypassing them.
No commit/push or unrelated service deployment is implied by this default.

## Incident case/event context and monitor links (2026-10-15)

Show Back to Workflow Incidents in Execution Monitor only for a validated
returnTo targeting /workflow/dead-letters, supplied by the incident entry link.
Do not infer entry context from incidentId/businessKey or browser history.
The link text includes the leading ←. Reload and process-history return retain
the current URL. Apply filters drops the returnTo marker but keeps incidentId;
Clear removes all query parameters. Both actions dismiss the incident back link.
Direct/other monitor entry points must not show it. Keep targets internal.

Workflow Incidents shows a separate Case number column from the optional
caseNumber response; never infer case ownership from businessKey formatting.
Use optional activityName/activityType for readable step/event labels and keep
activityId in details. Missing old-API context has explicit display fallbacks.
Recovery links carry caseNumber as businessKey plus CASE origin; non-case records
use incidentId to target the exact failed start/root/recovered execution even
without any business/process reference. Never fall back to workflowKey alone.
Retain incidentId on Apply/refresh/reload/return and remove on Clear; display the
incident scope so users understand the narrowed list. Execution Monitor applies validated URL filters on
its first server-paged request; retain them for reload/return and remove on Clear.
No navigation action retries work, no new browser lookup fan-out is needed, and
existing role/recovery checks and service ownership remain. Workflow Service then
SPA release; Cases only needs shared-type compatibility verification.

## Ownership and structure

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
No browser-supplied recovery key is trusted. UI releases use only frontend and
mfe-cases with local-deployment/deploy-local.ps1; shared error presentation compiles
into both artifacts. Server recovery guards and credential mounts are API-owned.
The saved cleanup is now ported and tested in Java. Its independent API
deployment owns those guards and mounts; UI-only releases must not change them.
Older Notification DLQ descriptions below are historical and superseded.


## Case approval route totals (2026-10-13)

Use exact runtime BPMN plus invocation-scoped completed/active activity and child
evidence to exclude unselected exclusive and conditional activity branches.
Preserve every recorded outgoing flow when multiple conditional routes ran.
Count later sequential tasks,
shared steps after merges and all parallel approval branches. Load executed
children's diagrams separately; future calls retain their exact version pins.
Never sum alternative approval paths or use current variables/default-flow
configuration to reconstruct historical routing. Unresolved alternatives or
approval loops show Route pending; terminal cases keep Pending zero and an
undetermined required total is Unavailable. Use existing authenticated diagram
APIs only. This calculation is consumed by Cases; deploy mfe-cases only and
verify SPA compilation for shared-source compatibility.

## Workbench Cases registration (2026-10-12)

Cases appears as the top-level Workbench item (WB, order 1, empty group), with
stable key `cases`, route `/workflow/cases` and `/ui/cases/manifest.json`. Keep
one registration for this route and retain the key when changing navigation
labels/groups: the loader verifies it against the manifest, and the host uses it
for Cases query/hash forwarding and full-height sizing. Registry-only releases belong to the independent API. UI deployment preserves
the existing LAN registry; refresh it explicitly only after reviewing API registry parity.

## Linked-only module navigation (2026-10-12)

- UI repository only. Independent `workbench_gateway_api` owns native Java API/SQL/token verification/sessions/export worker/notifications/database tooling. No embedded backend dependency; inspect contracts, but do not change another repository without task authorization.
- Shell owns login, persistent layout, React Router and authenticated Axios. Remote props are `{apiClient, roles, pathname, navigate}`; paths omit the client's `/api` base. No central state library.
- Custom manifest/ES-module federation, not Vite federation plugin. Preserve v1 identity/lifecycle/SHA-384, legacy manifest compatibility and self-contained bundles; Blob imports cannot resolve relative chunks.
- Original packages: `mfe-client360`, `mfe-inhousesystems`, `mfe-mastersearch`, `mfe-reporting`. Folder/package/Compose service agree, public keys/routes are distinct. Each owns its lockfile/build.
- `mfe-inhousesystems` displays Regulatory Services; retain identity/routes. Workflow/Email remain local SPA under `frontend/flowable`, with shared source in `frontend/flowable-shared-components`.
- Cases remains an independent MFE/root/Shadow DOM in `mfe-cases`, using frontend dependencies/shared source/tsconfig and root Docker context: the explicit exception to original package-local-source rules.
- Runtime navigation is `/api/modules` from Java registry or mount. `tests/deployment/fixtures/mfe-registry-contract.json` is UI test data, not authorization.
- `mfe-admin` is package-local contract-v1 key `access`, route `/admin/access`, port5180, same-origin `/ui/admin/manifest.json`. It reads `/entra/groups` and UUID-based group membership subroutes; Graph credentials and authorization remain Java-owned. Group details separate direct users from clickable nested groups; do not flatten membership or hide limited-profile IDs. Do not absorb or alter the seven Workflow/Email Administration SPA pages. No group/member/permission writes exist yet.
- Update 2026-10-21: Access Rights now opens a `/rbac` dashboard with Users/Groups/Roles/Memberships/Assignments/Audit tabs. Local policy writes use the independent Java API with mandatory Audit Notes, atomic bulk user/group selections and version checks; Entra memberships stay read-only. Preserve the superadmin-only live directory and its nested-group detail routes. Management capabilities come from the backend; UI role checks do not grant authority. No daily sync scheduler is included. Update 2026-10-21: Workbench application roles now resolve from PostgreSQL for every interactive API request; sup/default/token roles no longer grant access. The shell, Admin directory and PIF/Execution controls use superadmin. External domain ownership remains separate.

## Preserve behaviour and boundaries

- DirectoryUserField displays names for fixed Entra identities in editable
  Workflow assignees and reusable overrides, while storing only the original ID.
  Never save a display name as an assignee. Keep selected names read-only;
  Browse users replaces them and Clear selection restores expression entry/focus.
  Reuse the mounted-view authenticated name cache and retain saved IDs on lookup
  failure. Emails, local IDs, expressions and immutable viewers retain their behavior.
- No browser SQL/secrets/DB connections or host context/router/sibling imports in business MFEs. Prefix checks are not authorization.
- Bundle React/ReactDOM; scope CSS/root animations, use `var(--wb-*)`, clean styles/HTTP on unmount. Aborting HTTP does not cancel accepted server writes/jobs.
- Preserve longest-path ModulePage/role gating. Hide `showInNavigation:false` from sidebar/Recent only; keep full authorised routes/useModules data.
- Master Search retains hidden `__accountId`, column order, top-50/count, personal presets/history, export cancellation and stale-progress clearing.
- PDPA retains family/applicant/revision/scope/confirmation and CARS-only UI flows. Java owns writes/audit rules; do not bypass validation.
- Segregation uses account number, not client ID. Distinguish unavailable optional lookup from no mapping. Preserve Singapore/GMT+8 dates and UTC instant semantics.
- Cases dates are inclusive Singapore-day server filters, not filtering loaded rows. Keep filters through paging/refresh; Search/Clear/page-size reset page zero.
- Cases errors are polite/action/state-based, never raw lastError/exceptions or false support claims. No retry/recovery shortcuts; supervisors use Execution Monitor. Uncertain writes ask users to check status first.
- Workflow Incidents retains `/workflow/dead-letters`, all paged incidents including resolved/no-process records and occurrence history/native recovery guards. The retired notification child route redirects to that page.
- Workflow/Case/Email clients send no actor/internal key. Java supplies verified `entra-<tid>-<oid>`; preserve directory fallback/task authorization/external ownership.
- SSE uses existing bearer/session, aborts on account change/unmount and never touches idle time. Clear retains server Case receipts. Bell highlights stay until close.
- PIF email simulated/file store single-writer, Reporting synthetic, other regulatory systems skeletons. Do not claim production durability/integrations.
- Preserve nginx deep-link fallback, `/api`/`/ui/cases` ordering, fixed asset allowlist/content-types/cache. `VITE_*` is build-time.

## Commands and tests

Node26.13.0; no root npm workspace. Install with `npm ci` in each relevant package.

```powershell
# frontend:
npm test
npm run typecheck
npm run build
npm run build:cases
npm run check:cases
npm run dev
# an original remote:
npm test
npm run build
npm run test:contract
npm run test:artifact
npm run dev
# root:
./scripts/test-all.ps1
pwsh -NoProfile -File tests/deployment/test-ui-deployment.ps1
node scripts/verify-remotes.mjs
docker compose config --quiet
docker compose up -d --build --no-deps mfe-mastersearch
```

Remote dev builds/serves preview, not HMR. Shell tests include Node host and Vitest Workflow/Email/Cases. Tests belong to owning packages; retain gitignore exceptions. No root lint/format convention; avoid unrelated reformatting.

## Deployment and completion guardrails

- Workflow workspace root CSS must include workflow-platform-root on the same
  element so flowableStyles does not scope it as a descendant. Keep the local
  root flex-growing and height100% from its host; never let --workspace-height
  determine the height of the element that measures itself. Test repeated
  shrink/grow with the real CSS transform, not only unprocessed development CSS.

- Deployment probes report stage/URL/status, retry at most three times and never
  print response bodies. Check API health/readiness and the Cases manifest through
  the API before building/replacing an unselected Cases dependency. When Cases is
  selected, verify its manifest after replacement instead. Do not auto-start or
  redeploy unselected services; report missing dependencies before side effects.

- UI Compose builds UI only; Java owns API/infrastructure/server mounts. Keep stable `backend:4000` alias/direct Vite localhost4000. No sibling build context/imports.
- UI deploy script requires `feature/workbench_ui_update` through its `$requiredBranch` setting and preserves infrastructure/external stacks. Reject other branches, detached HEAD and failed Git lookup before Docker calls; recheck after build before replacement. Read docs/deployment.md. No down-v/prune/orphans/realm reset.
- The unused `UI/WorkBenchGateway/workbench_appshell_gateway/deployment/deploy-local.ps1` was removed on 2026-10-14 after verified archival and active Docker-reference checks. Retained legacy source/pending work is not a local deployment target. Use the DEV UI/API helpers. Keep setup-lan.ps1 for explicit LAN provisioning/renewal; do not delete or regenerate live LAN/TLS material during cleanup.
- This checkout is `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on `feature/workbench_ui_update`; Java source is `C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api`. Inspect actual Compose labels: the local API now runs Java in workbench_gateway_api; Node/PIF are retained stopped for rollback. The separate LAN setup helper still requires `dev`; normal UI deployment reuses existing LAN settings.
- LAN requires PowerShell7/explicit registry, ignored TLS/settings and separate API CORS/registry deployment. UI deploy must reuse existing lan.env/TLS/registry without running setup-lan or changing an API-owned registry. Legacy lan.env without LAN_MODULES_SOURCE remains supported. Real redirects/trust/firewall acceptance remain external.
- Never log/commit JWTs, mounts, records, CSV/PIF or env. Existing tracked env/history risks need separate remediation. Build generated dist/hashes/manifests; do not hand-edit them.
- Keep scope/user work; prefer existing helpers, justify dependencies, update lockfiles/tests/docs.
- Completion: relevant tests/build/typecheck/artifacts; shared source requires SPA+Cases. Validate Compose/PowerShell, git diff --check/status, no secrets/generated accidents, API/session/roles/account linkage. State untested real SSO/environments.
- References: README, architecture/federation/Workflow guides, Case notification/incidents/ADRs, ModulePage, remoteLoader, auth/apiClient and feature entry/contracts/tests. docs/history is not an operating guide.

## Local Java cutover and commit preparation (2026-10-14)

The user subsequently authorized gateway parity work and Docker cutover. Legacy
Node conflicts are resolved by accepting the upstream frontend-only deletion;
saved modifications/untracked recovery files are archived in ignored .local and
both stashes remain. Frontend dev is current with origin/dev (73eddbf), including
its two new pipeline files. No Node runtime/source is restored in the UI repo.

Java now runs from DEV/Workbench_API/workbench_gateway_api, Compose project
workbench_gateway_api, on backend:4000. Its supervisor SMTP-recovery guard uses
the new server header with legacy key-file fallback, preserves Flowable recovery,
current Workbench/Cases registry and server mounts. API deploy reads existing
frontend local.env/lan.env without rewriting them. UI deploy still selects UI
only and never retires APIs or regenerates the running LAN registry/TLS.

Original Node/PIF containers are stopped for rollback; never start them alongside
Java on the same PIF/export volumes. Exact rollback image is
workbench-backend-rollback:before-java-20261014. Source Phase1/2, separate domain
services, databases, external networks and UI container identities remain unchanged.
The local client gold/pdpa/centralised_address databases are absent: this baseline
is retained, not imported or reset. Real interactive Entra/EKS checks are separate.
Stage only portable implementation/tests/docs; exclude .local, private env/TLS,
generated artifacts and archived Node files. Do not commit/push without request.

## Default authenticated page (2026-10-14)

Authenticated / opens /workflow/cases via a replace redirect in the shared
WorkbenchRoutes, for Entra/Keycloak and local development. Preserve direct links,
query/hash and registry-based authorization; do not force every login to overwrite
its original destination or change provider redirect registrations. Cover root
landing, case/non-case deep links and Back behavior in router regression tests.
This is SPA-only: release frontend, retaining API/Cases/LAN/TLS configuration.

## Contextual Process Execution return navigation (2026-10-14)

Process Execution shows one Back link for the originating module: Workflow
Incidents, Execution Monitor or Workflow Editor. Process links carry a validated
application returnTo URL, preserving query/hash through reload/new tabs; child
executions keep the same module destination. A directly opened/legacy execution
URL defaults to Execution Monitor. The separate View workflow for this execution
action still opens the exact pinned version. No backend/API/history/authorization
change or browser-history guessing is needed. Only the Workbench SPA is rebuilt;
Cases/shared tooling and all independently owned services remain unchanged.
