# Workflow Designer

Approval tasks can select Group voting with a local operator-managed group and
approval/rejection thresholds. The original case creator is excluded. Settings
compile to native parallel multi-instance tasks at publication; published pins
remain immutable. Voting reminders/delegation/escalation are not supported in
this base release. See [configuration and limits](group-voting.md).

The existing workflow Status column displays Needs review for pending dependency changes, Draft for ordinary drafts, then other lifecycle states, sorted in that order. Affected draft editors show the named DMN/reusable versions and apply/keep actions; background checks never reimport the live canvas. Optional Watch this workflow controls personal Workbench inbox alerts and grants no ownership or access. See [dependency review](workflow-dependency-review.md).

## Entra assignee names in drafts (2026-10-14)

The current DEV Workbench editor shows a selected Entra user's name rather than
its identity ID in draft assignee fields and reusable assignee overrides. BPMN
continues to store the ID. Browse users replaces the selection; Clear selection
enables expression entry. Reopened drafts resolve names through the existing
directory API, with saved-ID fallback. Source Phase 1/2 services and DMN version
binding are unchanged; release the Workbench SPA for this presentation change.

## Purpose

`C:\Projects\WorkflowSystem\UI\workbench_appshell_360_client_shell\frontend\workflow-platform` supplies the independently mounted Workflow UI apps. It lets case users create/list cases through Case API, administrators configure request types/numbering/workflow routes, and workflow authors create executable BPMN/DMN without editing XML or entering Java/Spring implementation names.

## Visual system

The application shell follows the visual language of the supplied TODP prototype: a compact deep-navy navigation rail, a white workspace header, red primary actions, restrained neutral surfaces, semantic status colors, Inter typography and six-pixel corner radii. The shared readable type scale uses 16 px body text, 14 px controls and table content, a 12 px minimum for supporting labels, 18 px section headings and 28 px page titles. The reference is a design source only; unsupported prototype modules, sample data and controls are not copied into the workflow product.

The shared shell covers case operations/configuration, workflow and decision lists, BPMN/DMN designers and runtime pages. Navigation can be collapsed with an accessible labelled control, active destinations have a text-and-color state rather than relying on color alone, controls retain visible focus outlines, and the shell compacts at narrower desktop widths without removing authoring capabilities.

## Authoring lifecycle

1. Create a `MAIN` or `REUSABLE` definition. The backend returns a valid blank BPMN document.
2. Drag supported elements from the application palette and connect them on the canvas.
3. Configure the selected element in the property panel.
4. Save the draft. The optimistic-lock value prevents silent concurrent overwrites.
5. Validate. Both client checks and backend/Flowable model validation are shown.
6. Publish. The version becomes immutable and deploys to Flowable.
7. When no draft exists, open the latest published version read-only. Select any BPMN node to inspect its saved name, ID and supported configuration in the read-only **Details** panel. Select **Edit workflow** to create and open the next draft in one action.

Decision definitions use the same draft/validate/publish/version lifecycle. The Decisions navigation starts each definition with a valid blank table, opens it directly in dmn-js, displays published versions read-only, and creates the next versioned draft through **Edit decision**.

Definitions that have never been published can be deleted from their list page. Published workflow and decision definitions cannot be deleted because runtime history or immutable version pins may depend on them.

Published `MAIN` workflows expose **Test run vN** in the designer. Supply an optional business key and a JSON object of process variables; the platform starts that exact published version and opens its runtime diagram. The runtime page provides **Back to <workflow> workflow** and **All workflows** links, then lists active user tasks in that process and its immediate reusable child processes. For an unassigned/candidate-group task, enter a test user and select **Claim task**. Add an optional comment, then select **Approve** or **Reject**; the page refreshes as Flowable continues the process. A `REUSABLE` workflow is intentionally not directly test-started and must execute through a parent Call Activity.

The approval test console completes a task with these conventional process variables:

- `approved`: boolean approval result
- `approvalComment`: the comment entered by the tester
- `approvedBy`: the task assignee

This is a Phase 1 execution aid, not a production inbox or authorization system. A production approval action must derive the actor from authenticated identity and enforce task/candidate permissions server-side rather than trusting a typed user name.

Task assignment does not itself deliver a notification. Exact-user assignment can use `${approverUser}` and group routing can use `${approverGroup}`, but notification delivery needs an authenticated user directory/contact mapping and an explicit channel such as email, Teams or an in-application inbox. Phase 2 RabbitMQ/outbox/worker infrastructure can deliver notification jobs reliably, but RabbitMQ does not send the notification by itself and a channel adapter remains required.

## Supported palette

- Start and End events
- User Task
- Internal Activity (service task backed by the application catalogue)
- Business Rule Task (published DMN Decision Table)
- Receive Task
- Reusable Flow (native BPMN Call Activity)
- Exclusive and Parallel gateways
- Timer and Message intermediate catch events

Other bpmn-js elements are not offered because the platform does not yet guarantee their execution semantics.

## Properties

Common properties include BPMN ID and display name. User Tasks expose assignee, candidate group, form key, due date and priority. Assignee and candidate group accept fixed identities or process-variable expressions such as `${approverUser}` and `${approverGroup}`. Candidate group plus claim is preferred for a work queue; direct assignee is appropriate when a decision identifies exactly one user. Internal Activities expose a catalogue action. **Update case status** additionally exposes a controlled business-status selector and optional current-step label and uses the `caseId` supplied by Case API. Business Rule Tasks select a published decision and exact version and edit explicit decision input/output mappings. Reusable Flows select a published `REUSABLE` workflow version and edit explicit source/target input and output mappings. Sequence flows from gateways can contain condition expressions.

## Case screens

The case creation screen sends only request type and JSON payload to Case API; there is intentionally no workflow selector or case-number input. The list explicitly synchronizes active workflow state, presents business status first, shows the snapshotted workflow association, and offers **Review approval** when the case is waiting at a User Task.

The Case list preserves its five-column desktop table at normal widths. The row area scrolls within the available desktop viewport, keeping both the sticky column header and pagination controls visible. Below 900 px, the same rows render as labelled cards; below 600 px, Create Case, row actions and pagination stack and use touch-sized controls. This route uses opt-in `.responsive-page` and `.responsive-data-list` primitives so future routes can migrate independently without changing the current desktop behavior of designers and configuration pages.

The Case list and detail route display current business/workflow status plus resolved approval tasks from the parent or immediate reusable children. When exactly one active task has an exact workflow assignee, its list row shows the approver and one-click **Approve** (blue) and **Reject** (red) actions. Case detail shows every active task with assignee/candidate groups and provides Reject/Approve for exact-assignee tasks. Case screens never ask the user to type an approver identity. An unassigned candidate-group task remains read-only until authenticated group membership and claim are implemented. After a decision, the page synchronizes Case API status and refreshes the active tasks. An approval wait is displayed as business `PENDING_APPROVAL` with workflow `RUNNING`. Direct **Open workflow** links are temporarily hidden on both Case views; the runtime route itself remains available elsewhere.

One User Task creates one approval decision. Candidate group means any one eligible member may claim and complete it; it does not require every group member to vote. If every approver must decide, model separate User Tasks. With the current shared `approved` result, use sequential tasks and place an Exclusive Gateway after each: approved continues to the next approver, rejected ends the flow. A fixed three-person flow can obtain `approver1`, `approver2` and `approver3` from DMN and use `${approver1}`, `${approver2}` and `${approver3}` as the three task assignees. Dynamic multi-instance approval and safe distinct-result aggregation for parallel tasks are not currently exposed. When several tasks are active, the list deliberately shows **Review N approvals** instead of a bulk approve button.

The configuration screen uses a validated published-`MAIN` dropdown, five-character uppercase prefix input, effective dates and an illustrative preview that never allocates a counter. Adding a numbering version preserves prior rows and existing case numbers.

Draft metadata is stored in the BPMN `app` namespace. The Workflow Service resolves it to supported Flowable attributes/extensions only when publishing.

The published BPMN viewer uses bpmn-js `NavigatedViewer`, not the Modeler. It supports pan, zoom, fit and element selection. The details panel renders inputs read-only, disables selectors and omits mapping add/remove controls, so inspection cannot mutate the immutable published XML. This applies consistently to published `MAIN` and `REUSABLE` workflows.

## Frontend verification

```powershell
Set-Location C:\Projects\WorkflowSystem\UI\workbench_appshell_360_client_shell\frontend\workflow-platform
npm ci
npm test
npm run build
```

The browser smoke path is: create definition, draw and connect Start/End, save, validate, publish, reopen the immutable version, select Edit to open the next draft, and confirm the diagram remains intact. A published MAIN workflow can also be test-started from this page with representative JSON variables.

## General User Tasks and recurring reminders

The User task palette entry creates general work, with Complete work, Submit information, Review or Acknowledge in Properties; approval is exclusive to the separate Approval task entry. Existing untyped published tasks retain approval semantics. An author may explicitly change Task purpose to General user work in a new draft without recreating the task. New tasks appended using the canvas context controls default to Complete work. Runtime and Case task actions follow the exact runtime configuration, and general tasks are excluded from approval totals.

Reminder Properties support One reminder or Recurring reminders with deadline. Configure initial Business days, local time and calendar, repeat interval, maximum count, and Reject at the next interval or Send a final reminder then reject. Final mode adds a business-day grace period and optional separate immutable template version. Calendar versions are pinned for the full series; completing the task cancels all timers. See [usage and verification tracking](tasks/2026-10-01-task-actions-recurring-reminders.md). The bundled BPMN font is registered with document.fonts for icons in mounted Shadow DOM designers.


## Workflow creation keys and type selector (2026-10-01)

Workflow creation no longer asks authors for a Key. Workbench submits name,
workflow type and description; Workflow Service generates a stable key when key
is omitted. The name is Unicode-normalized, accents removed, ASCII words joined
with underscores and lowercased. Empty/non-Latin-only names use workflow; a
leading digit receives workflow_. The base is capped at 87 characters and
followed by the definition UUID without hyphens, keeping the complete key at
most 120 characters and satisfying BPMN's letter-first key rule. Same-name
workflows get independent keys without a check-then-allocate name counter.
Existing keys and metadata renames never change identity. Explicit valid keys
remain supported for existing API clients/fixtures; invalid explicit keys retain
request validation. Copy keeps its existing independent key policy.

The Workflow type choices now use scoped, compact selectable cards with the
radio beside its label, a shared radio name, visible focus, and a grid that
stacks when the workspace is narrow. Their CSS overrides the generic label/input
rules that had separated labels from full-width radio inputs. NewWorkflowPage
uses responsive-page and new-workflow-page; other form layouts are unchanged.
Current Phase 1/2 boundaries and version immutability remain unchanged.

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.

### Designer validation after saving (2026-10-02)

A successful BPMN or DMN draft save clears validation results from the previous
diagram snapshot. Failed saves retain those results and show the save error.
Validate reruns checks and displays the current results; saving alone does not
mean the draft is valid or publishable. Validation/publication rules are unchanged.

### Workflow history table and incremental audit (2026-10-02)

Workflow versions now appear newest first in a semantic table with a fixed 220 px
scrolling viewport (capped at 50dvh), sticky headings and exact immutable-viewer
links. The Decision versions table retains its 320 px viewport and shares table
styling. Both audit timelines start with three records. Show more
reveals at most ten additional records per click until the oldest event. Server
paging is unchanged (25 records per request); cached records are reused and
Move to top retains the displayed history and paging cursor. Failed loads preserve the current visible
count and can be retried. Controls are disabled while fetching.

### Audit footer controls (2026-10-02)

The audit footer follows the last visible record on every expansion. Show more
adds ten additional records; the final batch contains only remaining real records
when fewer than ten remain. The initial preview stays at three. Move to top stays hidden until Show more successfully reveals additional records. It is a
link in that footer: it scrolls and focuses the Definition audit heading inside the
mounted workspace without changing the URL, visible records or paging cursor.
The former Show latest 3 collapse control is removed. Applies to both workflow
and decision definition audits.

### Workflows list fits the workspace (2026-10-02)

The Workflows list uses the measured Workbench workspace height. Its heading,
Create workflow action and type filters stay visible; only the list scrolls.
Desktop rows retain sticky column headings, while narrow workspaces retain
labelled record cards inside the same scrolling area. The list is keyboard
focusable with a visible focus indicator. Other routes and API behavior are unchanged.

### Responsive Workflow and Email workspaces (2026-10-02)

All seven mounted apps bound their outer surface to the measured workspace
height. Workflow/Decision, Case, Execution, Case Configuration, Calendar and Email
lists scroll internally, with sticky desktop column headings and labelled mobile
cards. List headings/actions and pagination remain outside the scrolling records.
Narrow execution filters have their own bounded area; phone pagination stays in
one column without wrapping controls outside the viewport.

Forms, histories and detail pages scroll inside the workspace. BPMN palettes,
properties and DMN tables adapt within the available space; long runtime IDs and
template keys wrap. Email configuration/preview columns stack, versions scroll
within a bounded region, and the mobile editor keeps its save actions reachable.
Scrollable lists and editor/detail content are keyboard focusable. Workspace
width breakpoints remain container queries rather than whole-window queries.
REST paging, workflow semantics and immutable published versions are unchanged.

### Process timeline workspace layout (2026-10-05)

The mounted Process Execution tabs stick flush to the workspace top and cover
its horizontal gutters. Runtime navigation owns the initial top spacing so
scrolling events cannot appear above the sticky tabs. The execution timeline
uses the full content width rather than a 1080 px cap. Latest-three expansion,
technical details and server paging retain their existing behavior.

### Incremental Process timeline events (2026-10-05)

Process Execution starts with three timeline events. Show more events first
reveals up to ten total events (seven additional), then up to ten more per click.
It fetches the next server page only when cached events cannot fill that batch;
a failed load preserves the visible count for retry. After successful expansion,
Move to top appears after expansion only when the timeline section exceeds the
available scrollport height; it follows the last visible event and scrolls/focuses the timeline
without collapsing events or changing the URL. It stays hidden in the initial
preview and remains available after reaching the oldest event. The former Show
all/latest-three and separate Load older events controls are replaced.


## Entra user selection (2026-10-05)

Phase 1/2 now supports an opt-in Microsoft Graph user-directory provider in
Workflow Service. It shares DMN selection/validation/runtime contact resolution
with Workflow editor Browse users controls for assignees and notification/reminder
emails. Directory IDs include tenant and object GUID; direct email picking saves
a snapshot, while mapped DMN outputs resolve current contacts at execution.
Configure USER_DIRECTORY_PROVIDER=entra and USER_DIRECTORY_ENTRA_TENANT_ID,
USER_DIRECTORY_ENTRA_CLIENT_ID, USER_DIRECTORY_ENTRA_CLIENT_SECRET on Workflow
Service only. Application Graph User.Read.All and admin consent are required.
Credentials/tokens never enter UI/XML. Defaults/local fixtures, exact version pins,
outbox delivery and existing task authorization boundaries remain. See
[setup, usage and troubleshooting](entra-user-directory.md).

## Automatic directory name search (2026-10-05)

The shared DMN, BPMN assignee and notification/reminder user picker now searches
as the author types, after a 300 ms pause. Search/Enter and pagination run
immediately. Changed text resets the page and continuation; stale responses are
ignored and selecting a user remains explicit. Workflow Service Entra search uses
Graph $search for candidates, then requires the typed phrase in its displayed
order: sin hao and tan sin match Tan Sin Hao, while hao sin does not. Case and
repeated whitespace are ignored. Mail/sign-in name retain prefix matching. Active-user
filtering, bounded server paging, escaped clauses, strict cursor query validation,
stable selected IDs, contact resolution and existing authorization remain.
Local fixture substring behavior is unchanged. Configuration is unchanged; rebuild
Workflow Service and all six shared Workflow UI images for this source update.
See docs/entra-user-directory.md for setup and Graph word-search limitations.

## Workflow draft save preserves canvas (2026-10-05)

The BPMN designer keeps its live modeler when Save draft or the save performed
by Validate succeeds. The opening XML is loaded only when a draft is opened or
created; returned draft metadata still updates the optimistic lock/version.
Saving therefore preserves the current zoom, pan, selection and undo history.
Initial opening and the explicit Fit control retain fit-to-viewport behavior.
Implementation is in Workbench frontend/workflow-platform/src/pages/DesignerPage.tsx.
Current Phase 1/2, XML persistence and published immutability remain unchanged.

## Actionable decision/start failures (2026-10-05)

A Business Rule Task with no matching DMN rule now fails explicitly with HTTP 400
and DECISION_NO_MATCH instead of dereferencing a null result. The safe message
identifies the selected decision name/version, workflow step and any absent mapped
workflow-variable names, and directs the author to check mappings/rules. Submitted
values are excluded. Flowable audit-trail rule matches distinguish no match from a
valid matched rule with blank outputs; those outputs remain nullable. Engine
evaluation failures and multiple results use DECISION_EVALUATION_FAILED and
DECISION_MULTIPLE_RESULTS with the same safe decision/step context. Raw engine
exceptions are never presented as rule explanations.
Wrapped ApiException causes retain their controlled status/code/message; unknown
errors keep generic responses and correlated server logs. Start failures still
roll back engine work and write a durable PROCESS_START incident separately; a
controlled failure's code/reason is retained with the original trace ID.

Case API parses the Workflow Service error envelope into readable lastError text
with the code and validated diagnostic reference. It states that the case remains
pending start and never embeds raw HTTP JSON, HTML, stack traces or transport
exception messages. Unstructured/internal responses use a bounded generic reason.
Timeout/unavailable responses advise reconciliation before retry because an HTTP
outcome can be uncertain. Existing case identifiers, state, retry command, workflow
version pins and Phase 1/2 boundaries remain. No migration or automatic case retry.

## Execution user names and diagram navigation (2026-10-06)

The Workbench-owned Process Execution UI resolves Entra IDs to current directory
names in process-variable tables, task assignees and timeline identity labels.
The shared field/value renderer also handles nested/array identity values. It
uses the existing authenticated Workflow Service directory API with per-view
request deduplication and a five-call concurrency limit; unavailable names do
not block execution/history rendering. Stored IDs remain unchanged and available
in title attributes. Display names are current directory data, not historical
identity snapshots; this lookup never changes approval authority or attribution.

Process Execution now enables read-only diagram navigation with Zoom in, Zoom
out and Fit controls. Pan/drag is enabled only while zoom differs from the fitted
scale; Fit locks it again. Ordinary wheel input at Fit scrolls the page, while
deliberate Ctrl/pinch zoom remains available. RuntimeViewer's default stays fixed
for Case detail and keeps accessible executed-child selection/highlights. No
BPMN/DMN, backend, database or published definition changes. Phase 1/2 and service
boundaries remain unchanged. Rebuild the six Workbench shared-source UI images.

## Directory names throughout view pages (2026-10-06)

All Workflow view surfaces now display current names for tenant-qualified Entra
user IDs through the existing authenticated Workflow Service directory API.
This includes Case list/detail assignment options, completed and pending approval
people, case/process timeline sentences, variables and nested data, definition
and configuration audit actors, incident history/resolver labels, published-version
publisher labels, read-only BPMN assignees and literal DMN output cells. Email
Template configuration, versions and history also resolve creator identities
through the injected Workbench client. Ordinary values and process expressions
retain their existing meaning; original IDs remain in storage and hover titles.

Shared Workflow routes scope name caching to the mounted page, deduplicate IDs
and permit at most five concurrent lookups. Email Templates retains an independent
build and its own bounded view cache. Missing directory names display User name
unavailable without blocking inspection. Names are current directory data, not
historical snapshots or task authority. No service/schema, published XML, stored
identity or notification delivery changes. Phase 1/2 remains current. Rebuild the
six shared-source Workflow UI images plus email-template-editor for this change.
## Reusable element overrides and seconds testing (2026-10-06)

A selected Reusable Flow has **Overrides for this use** for child element names and supported properties, plus a read-only **View workflow with overrides** preview. Enter a fixed value or `${parentVariable}`; remove an entry to keep the default. Runtime Case/Process **View workflow for this case/execution** links show the exact version with that child invocation's resolved configuration. This projection never edits the reusable template. See reusable-workflows.md for fields and boundaries.

On Reminder notification, check **Testing mode** to show **Delay in seconds** beside Business days. Initial seconds wins when nonblank and valid; otherwise normal calendar/day/local-time settings apply. For a recurring test also enter **Repeat interval in seconds**, and **Final grace in seconds** for final-then-reject. Each delay is a positive integer and the complete series must fit within 86400 seconds. Seconds count elapsed time from task entry, ignoring holidays and local send time. Both fields populated creates one schedule, never two. Unchecking testing retains entered seconds but uses days. Zero, negatives and partial recurring seconds schedules fail validation.

Workflow Service must have `REMINDER_TEST_SECONDS_ENABLED=true` for test settings. Local Docker Compose enables it by default; an explicit Source `.env` value overrides this. Application defaults disable it. Keep it disabled outside testing. Changing `.env.example` alone does not change an existing installation. Rebuild Workflow Service and the six shared-source Workbench UI apps for the feature. Native durable timers, cancellation, notification outbox and normal calendar pinning remain intact.
