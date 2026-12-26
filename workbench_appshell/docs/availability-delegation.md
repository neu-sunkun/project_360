# Availability and delegation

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

1.3.1: My availability initially shows Add New unavailable period instead of the
creation form. Selecting it opens the existing form; Close editor or a successful
save and list refresh closes it. Failed/uncertain saves keep the form and values.
Existing row editing and processing protections remain. Deploy mfe-delegation
only; no API/schema/configuration/new timer or platform change.

## Paged period tables (1.3.0, 2026-10-23)

Unavailable periods use a table with25 server-paged rows, including on narrow
panels through contained horizontal scrolling. My availability orders Active,
Scheduled, Ended, Cancelled. Department availability automatically displays all
other currently authorized department owners with the same status order, then
alphabetic person name. It stays read-only. Successful empty results say
`No records found`; loading and failures never masquerade as an empty result.

Department Person name, Period from, Period to and Status filters apply on Search
and reset page1. Paging retains them; Clear restores the complete authorized view.
Dates include overlapping unavailable intervals on both selected Singapore dates.
One page request returns at most25 periods with batched cover data; no row-by-row
metadata/directory requests. Source performs current department authorization,
count/filter/order/paging and a single cover batch in a short read-only snapshot.
Own writes keep their existing checks, processing modal and captured edit revision.
Failed refresh retains evidence with Retry and blocks stale write controls.

Deploy Source Workflow Service first with the existing migration gate/all five
overlays, then only mfe-delegation1.3.0. New department endpoint failures stay
visible without a personal/global fallback. No schema/dependency/configuration,
new browser timer or platform change; preserve LAN/TLS and rollback images.

## Owner-managed periods and processing feedback (1.2.0, 2026-10-22)

This supersedes earlier cross-user supervisor management. Every user manages
their own periods in My availability. Supervisor/HOD/superadmin can use Department
availability to search and view owners only in their current exact nonempty Entra
department; no create/edit/cancel controls appear there. Ordinary users see only
their own unavailable periods, including direct API/audit/export/covering reads.
Source performs authorization and filters before count/paging, with Graph cursor
binding to department/search. Metadata's existing supervisor boolean now means
permission to use department read review. Existing payloads remain compatible.

Attention distinguishes checking, successful empty, first failure and stale retained
results after a failed refresh. Retry reruns that selected owner's attention query.
Existing60s visible/focus/live refresh and backend processing retries remain.

Save and Confirm cancellation activate a native modal with Saving/Cancelling text.
It has no close action; Escape, backdrop/shell clicks, keyboard activation and repeat
submission are blocked. Disabled fields and captured input remain through the
command and awaited refresh. Errors restore the form with values retained; lost
responses ask users to refresh/check before retry. Browser/OS force-close cannot
be prevented or cancel accepted server writes. Dirty edits keep their original
revision across background refresh instead of silently overwriting newer data.

Run module lint, test:coverage, production typecheck/build and check:artifact.
Native browser modality requires browser acceptance in addition to JSDOM checks.
Deploy Source Workflow Service with all existing overlays/no-op migration gate,
then only mfe-delegation1.2.0 through local-deployment/deploy-local.ps1. No schema,
dependency/configuration/polling or platform change.

## Responsive Availability and Delegation (1.1.5, 2026-10-22)

Delegation responds to its mounted Workbench panel width through a named container,
including a narrow panel on a wide screen. Date/time fields, cover selectors,
navigation, actions, supervisor search, long names and checkboxes fit without
page overflow. Audit history uses labelled cards below760px while retaining
semantic table/cell roles, caption, filters and server paging; wider tables keep
contained horizontal scrolling. The existing audit detail modal remains intact.
Email Template Configuration removes only the heading divider above the table.
No API, authorization, timing, polling, dependency or platform changes.


2026-10-22: the module consumes scoped live invalidations with its existing 60s
attention/focus fallback. Server metadata describes the department-only superadmin
exception; all other directory/group/availability rules remain enforced by
Workflow. New timed defaults consistently use end=start+one minute, including the
initial form. Backend V21/current RBAC activation must precede release.

## Current start and one-minute end (1.1.4)

Clear All day on a new period to use current Singapore time. The end defaults
to one minute later. Changing the start date/time resets the end to one minute
later, including the following date for23:59. You can then change the end time.
Saved periods keep their times when opened for editing. Source permits the
current minute; if it has passed before saving, select a current/future start.
Deploy updated Workflow Service before mfe-delegation1.1.4. No platform impact.

Version1.1.3 preserves the user's explanation beside All day: “Tick this if you
are unavailable for the whole day on every selected date, including the end
date(from 12am until the end of each day).”
The existing Singapore timezone note and whole-day timing semantics remain.

## Pending-task audit (1.1.1)

Audit history and filtered CSV show events for currently pending active tasks,
including cover that Needs attention. Completed/cancelled/suspended/missing task
and configuration-only events remain stored but are omitted from the page/export.
The server uses current native task state, applies membership before count/order/
paging, and retains all original records/snapshots. Multiple genuine events for
one pending task remain visible. Existing name/Status/date filters, modal and
personal/supervisor authorization stay intact. No all-history toggle is exposed.
Deploy Source Workflow Service first, then mfe-delegation1.1.1; no schema/platform
change or replacement of Cases/shell/gateway/shared Notification is needed.

## Date and time windows (1.1.0)

Choose All day for inclusive Singapore dates, or clear it to set start/end times
to the minute. The start is inclusive; authority ends exactly at the end time.
Midnight end dates remain the following day when editing. All input, saved period
and historical audit times use Asia/Singapore independently of the device zone.
Source V19/V20 preserves existing whole-day windows and immutable audit evidence.
The module shows time controls only when Source metadata enables periodTimes.

Period/assignment changes wake background work immediately. A60-second local
fallback handles due starts/ends, retries and missed wakeups; unchanged covers
do not generate recurring work or Graph validation. Task actions still perform
full authorization and exact-time checks. Attention refreshes every60 seconds
while visible. Release Source Workflow Service then mfe-delegation1.1.0 only.

Run npm run lint, TypeScript, npm run test:coverage, production build and artifact
checks in mfe-delegation. sonar-project.properties supplies source/test/LCOV paths;
CI must supply its existing SonarQube project and connection. Local SonarJS success
does not prove a server quality gate. See Source ADR-020 for backend tradeoffs.

## Status wording and audit order (2026-10-20)

Version1.0.14 renames the audit column/filter/caption to Status and All statuses.
Dropdown priority is Active -> Needs attention -> Succeeded -> Returned ->
Superseded -> Approved -> Rejected -> Reviewed -> Closed -> Skipped. All ten
options remain available. API/filter outcome stays unchanged for compatibility;
CSV labels that column Status.

Rows are ordered globally on the server before pagination: newest Singapore
calendar day first, rows with a real case number first within that day, then
the status priority above. Exact time/id descending resolve ties. No alphabetical
case-number grouping or browser sorting of only the loaded page. Personal and
supervisor access, filter/count/export matching and current modal stay intact.
Release Source Workflow Service then mfe-delegation only; no schema/platform
change. User confirmed calendar-day grouping and SKIPPED after CLOSED.

## JSON snapshot values in table rows (2026-10-20)

Version 1.0.13 appends snapshots directly after Task in the same detail table:
Before data | formatted JSON, followed by After data | formatted JSON, with no
separate table or gap. All six rows share pale label cells and white value cells;
JSON backgrounds are transparent. Values use two-space indentation and wrap in
their cells. Nested covers stay JSON
objects/arrays; empty collections show [] and empty projections show {}. Saved
readable names, each snapshot's dates and hidden technical IDs are preserved.
The 80% workspace modal, Close/Escape/focus, background-click protection and
current search/Outcome dropdown remain. Deploy only mfe-delegation; no API,
schema, stored evidence or platform change.

## Before/After tables (2026-10-20)

Version 1.0.11 changes Before and After from pretty JSON panels into two-column
label/value tables, matching the detail table above. They remain side by side
on wide cards and stack in narrow space. Each table uses semantic row headers
and wrapping. Nested cover fields use labelled paths (for example Cover / Delegate
or Covers 1 / Delegate). Empty cover collections show None; empty snapshots show
No recorded details to display. Readable names, each snapshot's own date range,
hidden technical IDs, Outcome dropdown and simplified search remain unchanged.
Only mfe-delegation deploys; no API/schema/storage/platform change.

## Before/After and simpler audit search (2026-10-20)

Version 1.0.10 restores Before and After beneath the four-row detail table, using
the earlier side-by-side shaded pretty-value panels and stacking them on narrow
cards. Snapshot labels/values are readable: assignees become saved names, dates
are formatted as Singapore calendar days, and statuses/flags use readable text.
Nested cover snapshots retain their own delegate/group names and each side's
date range. Unknown assignees show Name unavailable; empty or technical-only
projections show {}. Group/rule/period/task/execution IDs and other raw references
stay hidden, with no mutation of retained audit evidence or exports.

Search now offers Person name or event description, Case number, Event action,
Outcome and audit date range. Original/delegate user ID, period ID, task ID and
execution ID filters are removed from the UI and submitted query state. Outcome
is a dropdown with All outcomes and the ten supported options listed below,
regardless of which values appear on the current page. Selecting a value applies
its existing server outcome code when Apply audit filters is pressed; All outcomes
removes that filter. Personal/supervisor authorization, server paging and filtered
CSV export are unchanged. The 80% workspace frame and modal focus/background
protection remain. Deploy mfe-delegation only; no API/schema/platform change.

## Detail table and audit outcomes (2026-10-20)

Version 1.0.9 displays Original user, Delegate, Period set and Task as four rows
in a two-column label/value table, using names and inclusive Singapore dates.
Labels are semantic row headers; long text wraps and compact spacing adapts to
narrow modal width. Retains the 80% workspace frame, Close/Escape/focus and no
background dismissal. Only mfe-delegation deploys; no API/schema/platform change.

The current Source delegation audit producers emit ten outcomes. These describe
audit events, not ten possible case approval decisions:

| Outcome | Meaning |
| --- | --- |
| SUCCEEDED | A configuration or period-state change was recorded successfully. |
| ACTIVE | Automatic cover was applied to the delegate. |
| NEEDS_ATTENTION | Cover is blocked or a delegate availability conflict needs review. |
| SKIPPED | Automatic delegation was skipped for a workflow test. |
| RETURNED | An unfinished task returned to its original user after cover ended/cancelled. |
| SUPERSEDED | An explicit assignment replaced cover and was retained. |
| CLOSED | The task is no longer active; this does not imply an automatic decision. |
| APPROVED | The delegate approved the task. |
| REJECTED | The delegate rejected the task. |
| REVIEWED | The delegate completed a review without an approval/rejection boolean. |

## Name-based audit details (2026-10-20)

Version 1.0.8 shows just four detail cards: Original user, Delegate, Period set,
and Task. Users and task use their saved readable names. The period shows inclusive
Singapore From/To dates. Raw Before/After JSON and all technical references are
hidden from the detail view; they remain intact in the stored audit and export.
Table context and filters remain available, including the Case number column.

Source adds optional historical periodFromDate/periodToDate to the existing audit
response, resolving the schedule snapshot at/before each event rather than the
current edited period. Older responses fall back to date fields in their own
snapshots, otherwise Period dates unavailable; names never fall back to IDs.
No extra browser lookup. Release Workflow Service then mfe-delegation only.
The 80% workspace frame, responsive columns, Close/Escape/focus and background
click protection remain. No schema or platform change.

## Responsive audit modal (2026-10-20)

Version 1.0.7 uses 80% of the visible content workspace's width and height,
centred beside the sidebar and below the navbar. It follows sidebar expansion,
window resizing, zoom and visual-viewport changes while open. The shell's main
rectangle is clipped to the visible viewport, so its legacy minimum height does
not push the card off-screen in short windows. No hard-coded navigation dimensions.

Detail cards automatically fit as many columns as their available width allows,
reducing to one column in narrow space. Before/After snapshots also wrap according
to card width. The heading/Close button stay visible while the body scrolls;
long references wrap within cards. Background clicks keep the modal open, and
Close/Escape restore trigger focus. Existing local blank TEST case-number cells
are preserved. Deploy mfe-delegation only; no shell/API/schema/platform changes.

## Audit event detail card (2026-10-20)

Module 1.0.6 keeps Case number in the audit table and replaces expanding Evidence
with a View event details button. This opens a labelled modal card with event
context, technical references and Before/After snapshots. Case number is absent
from the card; a business key equal to that number is also omitted. Distinct raw
business keys remain available for non-case technical context.

Clicking behind the card or on its empty space leaves it open. Close or Escape
dismisses it and returns focus to its originating button. Native showModal makes
the background inert and keeps keyboard focus inside. The heading/Close button
remain visible while evidence scrolls, and cards stack on narrow screens.
Deploy mfe-delegation only; no API/schema/configuration/platform change. Tests
model dialog open/close in JSDOM; native focus trapping and layout still require
signed-in browser acceptance.

## Test exclusion and Case number audit column (2026-10-20)

Module1.0.5 shows a separate Case number column using optional server caseNumber
and executionOrigin. Explicit TEST origin displays Workflow test; API displays
Not a case; old/missing metadata displays Unavailable, and configuration events
show Not applicable. Raw business keys remain in evidence and existing filters,
without inferring case identity from their format. New metadata is optional for
independent rollout/rollback. CSV includes origin and case number as well.

Source excludes native root tests, including reusable children, before Graph
eligibility checks. The audit records TASK_COVER_SKIPPED_TEST / SKIPPED with reason
TEST_EXECUTION once per task/period. Old pending automatic test cover is returned
only if the recorded delegate still holds the task; explicit reassignment and
immutable history remain. No new failure alert is sent for an intentional skip.
Release owning Workflow Service before mfe-delegation only; no shell/Cases/Java
API/shared Notification rebuild, schema or platform configuration is required.

Version 1.0.4 renames Keep period to Keep schedule. Confirm cancellation uses existing red primary, while Keep schedule and Save unavailable period use existing blue secondary. Source orders delegate candidates by Entra display name before paging; supervisor search was already name-ordered. No platform impact, new API fields or configuration. Install the owning Workflow Service ordering update and mfe-delegation only; no shell release is required.

Version 1.0.3 shortens period actions to Edit and Cancel. Edit reuses the module's existing blue rule through secondary; Cancel uses the existing red primary class. Confirmation/behavior stays unchanged. Release mfe-delegation only; no platform impact.

Version 1.0.2 retains the on-demand searchable dropdown. Search runs after a 300 ms pause, retaining the existing server-side eligibility and cursor paging. The dropdown supports arrow keys/Enter, Escape, outside-click dismissal, visible selection, loading/errors and no-result feedback; typing a name never assigns a delegate. Group and delegate fields share a row on desktop. The page fills the workspace with a single 24 px shell gutter. Shell 1.0.1 removes the inherited 1440 px cap specifically for /my/availability and its child routes; the module adds no percentage margins or duplicate side padding. This corrects the outer whitespace that the earlier module-only 90% rule could not remove. No platform impact: existing route, APIs, authentication and registry are unchanged. Install this layout correction with frontend and mfe-delegation; later module-only UI changes retain independent deployment.

Delegation navigation is under Administration (order 49); /my/availability and staff roles remain unchanged. This is registry metadata only, with no platform impact or service replacement.

Root `mfe-delegation` is a standalone contract-1 module, key `delegation`, mounted at `/my/availability` through the Workbench host. Its own lockfile, React runtime, QueryClient, Shadow DOM styles and image isolate its build/release from Cases and the shell. It uses the host's authenticated API client and disposes requests, observers and cache on unmount. No browser identity/token store or direct Graph credential is introduced.

The page offers independent unavailable dates, optional one primary delegate per selected Entra group, incoming cover, attention messages, supervisor management with mandatory intervention reason, and a searchable/exportable evidence timeline. Dates are inclusive Asia/Singapore days. Delegate selection requires enabled internal Singapore accounts, exact department and selected shared transitive group; all readable owner groups are available. A missing department/group lookup does not prevent recording absence without cover. No task-count/RBAC responsibility gating is used.

Source Workflow Service owns enforcement, existing/future assigned Approval/Review transfers, activation/expiry/cancellation, conflicts and append-only evidence. Unassigned queues are not auto-claimed; ambiguous nominees pause until cover is corrected. A delegate becoming unavailable blocks further actions; completed decisions remain. A supervisor updates/cancels saved cover rather than arbitrarily reassigning a managed task. Read Source `docs/availability-delegation.md` and ADR-017 for backend limits and contracts.

Audit shows actual actor, original user and nominee names/IDs, action/outcome, dates, period/rule/group scope, task/root/child execution, recorded business key, trace/reason and before/after evidence. Search person/event text and structured IDs/dates; export uses identical server permissions and filters (5,000-row maximum). Personal audit includes owner/delegate/actor events; supervisors may search globally. Personal inbox alerts use the Java API's private intake with receipts retained after Clear all. Shared Notification/email is unchanged.

## Build and release

```powershell
cd mfe-delegation
npm ci
npm test
npm run build
npm run check:artifact
```

The artifact check imports the real built remote in a DOM, checks SHA384 integrity, mounts via contract 1 and verifies request scope/unmount cleanup. Runtime manifest is `/ui/delegation/manifest.json`, no-store; hashed JS/CSS are immutable. New service listens on internal 8080 with read-only root, writable temporary directory and manifest health check. It has no new host port.

First installation requires Java API `/ui/delegation/**` asset forwarding, a module registry registration (including the existing mounted LAN registry), private alert intake, one shell nginx release to forward `/ui/delegation/`, and Source's gated V15/V16 migration plus feature enablement. Build affected images before replacement, retain rollback tags, preserve all LAN TLS/env/key paths and use existing deployment guards. Do not recreate infrastructure or Cases.

Subsequent UI changes deploy independently:

```powershell
pwsh -File local-deployment/deploy-local.ps1 -Services mfe-delegation
```

Backend policy changes still release Workflow Service; gateway contract changes release Java API. Independence applies to module builds/releases, not a promise of zero API integration. No cloud deployment is performed by this implementation. Cloud installation needs its own static Deployment/Service, module registration and gateway-to-MFE network routing, plus the backend migration/private-key/publisher configuration described in Source docs. Existing same-origin host API routing and shell SPA deep-link fallback remain in use. No new CORS origin, public secret, browser storage or CDN is required.
