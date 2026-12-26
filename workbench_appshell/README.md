# 360 Platform — Workbench frontend

Delegation1.3.3 lets all signed-in module users view colleagues' unavailable
periods in the same exact Entra department. The existing paged table stays
read-only; owner-only changes and reviewer-only evidence checks remain.
Release Workflow Service first, then only mfe-delegation with existing guards.
See [availability policy](docs/availability-delegation.md).

## Master Search and EAM Scanning

The Master Search module has two top-level tabs. **Master Search** retains its
Search/Favourites/History workspace, results and export controls. **EAM Scanning**
looks up an exact account number automatically after a 500ms typing pause, or
immediately with Scan account. A matching assigned dealer code starting with `E`
shows account static data and dealer details; otherwise the page displays
`No EAM found for this Account Number`. Leading zeros, safe error states,
Reset and cancellation of stale requests are supported. Switching tools preserves
the original search setup/results; result and CSV state stay in Master Search.

Implementation: `mfe-mastersearch/src/EamScanning.jsx`, `eam.js`, `eamStyles.js`
and the owning `MasterSearch.jsx`. The API is
`GET /api/master-search/eam?accountNumber=...` in the independent Java repository;
no browser SQL, new data writes or additional frontend dependency is introduced.
Build/deploy API first, then only `mfe-mastersearch` using the existing environment.
Run `npm test` and `npm run build` in the MFE. The optional built-bundle check is
`node --test test/eam.browser.test.js`, with `PLAYWRIGHT_MODULE_PATH` set to an
installed Playwright package and optional `MFE_TEST_BROWSER_PATH` for the browser.

## Workflow, Cases and availability updates

Cases paging now preserves its session-scoped filtered/unfiltered result set.
Later-page live updates show Refresh; Next/Previous retain saved rows/counts.
Refresh keeps filters and returns to page1; applying/clearing filters creates a
fresh set. Initial page1 updates automatically. Session timeout ends snapshot
access; backend cleanup removes temporary rows. Source V10/gateway precede Cases.

Cases paging now preserves its session-scoped filtered/unfiltered result set.
Later-page live updates show Refresh; Next/Previous retain saved rows/counts.
Refresh keeps filters and returns to page1; applying/clearing filters creates a
fresh set. Initial page1 updates automatically. Session timeout ends snapshot
access; backend cleanup removes temporary rows. Source V10/gateway precede Cases.

Cases recovery now uses authorized revision signals and retained read retries.
Healthy protocol-2 connections have no 60-second full-data browser refresh; an
old backend retains compatibility recovery. Stale/Retry feedback, silent-stream
reconnect, current authorization and accepted-decision guards remain explicit.
Cases has no focus-triggered refresh. Hidden tabs retain pending updates for
visibility return; live updates, failed-read retries and manual Retry remain.
Deploy Source Case API with V8 migration gate first, then only mfe-cases; retain
the existing LAN/TLS/overlay configuration. See docs/cases-recovery.md.

Cases live updates now read incoming events immediately through the authenticated
host client, matching the bell's streaming transport. Row refresh no longer waits
for the live connection to end; coalesced pending-update recovery and abort
cleanup remain. The built-artifact check verifies a row change over an open HTTP
stream. Cases-only release; no backend, schema or platform impact.

## Owner-managed availability (1.2.0, 2026-10-22)

Only owners create/edit/cancel their unavailable periods. Department availability
is read-only for all authenticated module users within their current department;
My availability shows each user's own periods. Source enforces every API path, including
audit/export and incoming-cover scope before paging. Attention displays loading,
error, stale and Retry states. A non-dismissible processing modal blocks mouse
and keyboard interaction during saves/cancellation and refresh. Release Source
Workflow Service with its existing gate/overlays, then only mfe-delegation.
No schema or platform impact. Earlier supervisor-management behavior is superseded.

## Responsive Availability and Delegation (1.1.5, 2026-10-22)

Delegation responds to its mounted Workbench panel width through a named container,
including a narrow panel on a wide screen. Date/time fields, cover selectors,
navigation, actions, supervisor search, long names and checkboxes fit without
page overflow. Audit history uses labelled cards below760px while retaining
semantic table/cell roles, caption, filters and server paging; wider tables keep
contained horizontal scrolling. The existing audit detail modal remains intact.
Email Template Configuration retains a visible 1px outer table border and 8px rounded corners at all panel widths. Only the separate heading divider is removed. Keep the table header corners rounded as well; preserve scrolling and mobile cards.
No API, authorization, timing, polling, dependency or platform changes.


Group approval thresholds now show a selected-member limit and inline errors;
approval/rejection values cannot exceed the current group count at Validate/Publish.
Group metadata loads independently of search/paging. Values remain editable for
correction, without automatic changes. Release Workflow Service then frontend only.
No schema/config/platform change or new polling; runtime exclusions remain.

New approval-group choices in Workflow Editor and paused Cases recovery are
active LOCAL groups with enabled members, managed in Access Rights. Saved Entra/legacy group references
stay visible and executable; no published workflow or membership is rewritten.
Release Java gateway then frontend+mfe-cases. No platform impact/schema change.

Workflow/Cases/delegation live updates (2026-10-22) consume authorized SSE
invalidations with 60s fallback/focus refresh. Group selection searches RBAC;
server-side current roles and case scope remain authoritative. Workflow dependency
review preserves unsaved author work; completed group queries stop refreshing.
Production builds/tests passed and the three affected UI images are locally
deployed with their existing LAN/TLS settings. The user-approved gateway rollout
defers only PDPA checking and retains the legacy PIF writer stopped after backup.
Other UI containers were preserved. Source docs/workflow-cases-live-rbac.md records
the full rollout and remaining signed-in browser acceptance.

Cases uses Approvers, Approval in progress and Awaiting approval, with spacing
between group information and progress cards. Case approval controls show only
the current assigned approver's tasks; all viewers retain progress. Ordinary
tasks use Source's optional canApprove, group tasks canVote. Release Workflow
Service first, then mfe-cases; no platform impact or additional polling.

Cases list/detail show one assignment block per voting stage: **Approval group -
group name**, then one Assigned voter label with the current voters aligned
underneath. Separate stages remain separate even when they use the same group.
This display-only change deploys mfe-cases only; no platform impact.

Cases offers supervisor-only **Change approval group** for paused group-voting
tasks. Group name/reason replace the empty assignee control. An on-demand form
resumes only after Source revalidates eligibility; both thresholds stay fixed.
Ordinary approvals and active voters remain read-only. Release Workflow Service
then mfe-cases only; no platform impact. See [group voting](docs/group-voting.md).

Delegation1.1.4 defaults new timed periods to current Singapore time and an end
one minute later. Start-date/time changes reset that default, including midnight
rollover; custom ends and saved period edits remain supported. Deploy the updated
Workflow Service current-minute validation first, then only mfe-delegation.
No platform impact or new polling; the user's exact All day wording remains.

Delegation1.1.3 deploys the user's saved description beside All day, including
“from 12am until the end of each day.” Every selected date includes the whole
day, including the end date. This UI-only release has no platform impact.

Delegation1.1.1 displays audit events only for currently pending active tasks,
including Needs attention; other audit records remain stored. Source enforces
this before pagination/count/export, using current native task state. Existing
filters, Status order and modal remain. Deploy Workflow Service then only
mfe-delegation; no shell, Cases, gateway, schema or platform changes.

Delegation1.1.0 supports minute-precision start/end times in Asia/Singapore with
an All day option for inclusive whole-day periods. Source must apply V19/V20 and
enable timed periods after every serving replica supports them. Exact timestamps
also appear in saved periods and historical audit details; existing audit layout
and Status order remain. Attention refreshes every60 seconds while visible.
The independent module now has ESLint/SonarJS recommended checks and V8 LCOV;
the actual SonarQube server/project/quality gate remain CI configuration.
Release only Workflow Service followed by mfe-delegation for this feature.

Delegation1.0.14 uses Status/All statuses for audit headings/search and follows
the requested priority, with SKIPPED last. Source sorts globally before paging:
newest Singapore day, case rows first, status priority, then time/id descending.
Release Workflow Service then mfe-delegation only; no schema/platform impact.

Delegation 1.0.13 continues Before data and After data directly below Task in the
same detail table, with formatted JSON values and consistent pale label/white
value cells. Readable names/date projection and hidden technical IDs remain.
Deploy mfe-delegation only; no platform impact or API/schema change.

Delegation 1.0.11 displays Before and After as readable label/value tables,
side by side or stacked on narrow screens. Nested cover fields become labelled
rows; names, dates and hidden technical IDs remain unchanged. Deploy only
mfe-delegation. No platform impact or API/schema change.

Delegation 1.0.10 restores responsive Before/After panels beneath the detail
table, translating saved identities to names and dates to readable Singapore
dates while hiding technical references. Audit search removes ID fields and
Outcome is a dropdown of all ten supported values plus All outcomes. Release
mfe-delegation only; no platform impact or API/schema change.

Delegation 1.0.9 displays audit details as a two-column label/value table with
four rows: Original user, Delegate, Period set and Task. Names/date projection,
80% workspace sizing and modal behaviour remain. Release mfe-delegation only;
no platform impact. See docs/availability-delegation.md for the ten audit outcomes.

Delegation 1.0.8 simplifies audit detail to original/delegate names, configured
period dates and task name. Technical IDs and raw Before/After JSON stay in the
backend audit/export, without appearing in the card. Retains responsive 80%
workspace sizing. Release Source Workflow Service then mfe-delegation only;
no schema or platform impact.

Delegation 1.0.7 sizes the audit modal to 80% of the visible workspace width and
height, excluding the sidebar/navbar, and centres it there. Detail columns wrap
to fit the card; shell/viewport changes resize it while open. Release
mfe-delegation only. No platform impact.

Delegation 1.0.6 keeps Case number in the audit table and opens event evidence in
a scrollable modal card. Backdrop clicks do not dismiss it; Close or Escape
returns focus to the details button. Release mfe-delegation only. No platform impact.

Delegation1.0.5 adds a Case number audit column with explicit Workflow test labels.
Source excludes test executions from automatic cover and records deduplicated
skip evidence, including reusable children. Release Source then mfe-delegation
only; no platform, schema, shell or Cases change. See docs/availability-delegation.md.

Base group voting adds a local approval-group selector and approval/rejection
thresholds to the designer, plus stage/member progress and authenticated voter
actions in Cases. Creator exclusion and final aggregation belong to Source
Workflow Service (V17/V18). Release Source first, then frontend and mfe-cases;
no Java API/shared Notification replacement. Escalation/RBAC group management
remain future work. See [group voting](docs/group-voting.md).

Delegation 1.0.4: Confirm cancellation is red; Keep schedule and Save unavailable period are blue, reusing existing primary/secondary styles. Source candidates are name-ordered before paging. No platform impact; release owning Workflow Service and mfe-delegation only.

Delegation 1.0.3 labels period actions Edit (existing blue secondary style) and Cancel (existing red primary style). Release mfe-delegation only; no platform impact.

Delegation 1.0.2 uses a searchable, keyboard-accessible delegate dropdown and the full workspace width with a 24 px shell gutter. Shell 1.0.1 removes its inherited 1440 px cap specifically for /my/availability and its child routes. Install this layout correction with frontend and mfe-delegation; later module-only UI edits can release mfe-delegation. See docs/availability-delegation.md.

Delegation navigation is under Administration (order 49); /my/availability and staff roles remain unchanged. This is registry metadata only, with no platform impact or service replacement.

Availability & Delegation is standalone root `mfe-delegation` at `/my/availability`, with its own lockfile/build/tests/image. Build: `cd mfe-delegation; npm ci; npm test; npm run build; npm run check:artifact`. Subsequent UI deploy: `pwsh -File local-deployment/deploy-local.ps1 -Services mfe-delegation`. First installation needs Java API integration, one shell nginx release and Source backend migration. See [delegation](docs/availability-delegation.md).

## Workflow dependency review (2026-10-15)

Workflows uses its existing Status column to show Needs review, ordinary Draft, then other states, sorted in that order. Draft editors show pending published DMN/reusable versions and explicit apply/keep actions that include unsaved canvas changes. Optional Watch this workflow uses the Java API personal inbox and grants no ownership/permissions. Route-scoped TanStack Query5.104.3 polls visible drafts without replacing the modeler. Source/API migration gates precede frontend rollout. See [feature contract](docs/workflow-dependency-review.md).

## Workflow dependency review (2026-10-15)

Workflows uses its existing Status column to show Needs review, ordinary Draft, then other states, sorted in that order. Draft editors show pending published DMN/reusable versions and explicit apply/keep actions that include unsaved canvas changes. Optional Watch this workflow uses the Java API personal inbox and grants no ownership/permissions. Route-scoped TanStack Query5.104.3 polls visible drafts without replacing the modeler. Source/API migration gates precede frontend rollout. See [feature contract](docs/workflow-dependency-review.md).

## Workflow incident context (2026-10-15)

Workflow workspace sizing now follows repeated viewport shrink/grow, including
docked developer tools. Root styles explicitly survive the production CSS scoping
step, keeping the incident table and pager fitted to available height. This is a
frontend-only release; see docs/workflow-spa-integration.md.

Workflow Incidents separates Case number from workflow/reference, shows readable
event/step labels, and retains technical IDs in details. Review recovery opens
Execution Monitor with the affected case/reference filter already applied; URL
filters survive reload and return navigation and Clear removes them. Release the
additive Workflow Service incident fields before the SPA. Older API responses
remain readable with unavailable context. See docs/workflow-incidents.md.

Test/API starts without a case number now use an exact incident-ID filter, including
failed starts with no process instance. They no longer open all runs of the workflow.

Execution Monitor shows ← Back to Workflow Incidents only when opened with that
page's validated returnTo URL. Reload and execution-history return navigation retain
the current URL. Apply filters removes returnTo while retaining incidentId; Clear
removes both, so either action dismisses the back link. Direct monitor visits and
other entry points show no such link.

This repository owns the React shell and MFEs. Java API source lives at `C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api`; there is no embedded backend build/runtime dependency. The browser still uses the same authenticated `/api` URLs.

## Entra assignee names (2026-10-14)

Workflow Editor displays the selected Entra user's name in editable drafts,
including reusable-workflow assignee overrides. BPMN retains the stable identity.
Browse users replaces the selection; Clear selection enables manual expressions.
Reopening a draft resolves the name through the existing authenticated directory
API, with the saved ID retained if lookup fails. See
[editor behavior and verification](docs/workflow-spa-integration.md#entra-assignee-names-2026-10-14).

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


## Case approval routes (2026-10-13)

Case detail counts approvals on the case's selected workflow route, including
later sequential steps and pinned reusable workflows, while excluding alternative
branches. Parallel approvals still count together. Execution activity/child
history determines routing; unresolved alternative approval paths show Route
pending rather than a combined total. No service/API/schema change is needed.
Build and deploy only Cases; see [Cases behavior](mfe-cases/README.md).

## Workbench Cases navigation (2026-10-12)

The top-level Workbench item opens Cases at `/workflow/cases`. Its stable module
key remains `cases`, matching the independent Cases manifest. The route has one
registration; changing its display label or group must not change its identity.
The registry is owned by the Java API (`src/main/resources/config/modules.json`),
so registry-only changes are an API release; the SPA and Cases artifact do not
need rebuilding.

## Architecture

Client confirmations (PDPA create/edit/delete, Master Search export completion and
PDPA report download) use the same authenticated SSE bell as Cases. The Java API
captures durable notification intents, deduplicates inbox delivery and signals
connected streams after commit. There is no separate 30-second client-notification
poll; export-progress polling and SSE reconnect backoff are different concerns.
Read-on-view, highlights and notification deep links are unchanged. See the API
repository's `docs/client-notifications.md` for its additive migration and retry flow.

```text
Microsoft Entra / local Keycloak
              |
      React Workbench shell
      login, navigation, authenticated API client
              |
   +----------+----------------------+
   |          |                      |
Business      Workflow / Email SPA   Cases MFE
MFEs          local pages            shared frontend tooling
   |          |                      |
   +----------+----------------------+
              |
       HTTP /api + /ui/cases
              |
Independent Java Workbench API :4000
   |                |             |
PostgreSQL         Redis       External Workflow / Case /
gold (read)        sessions    Notification / Flowable / UAM
pdpa (CARS writes)
workbench stores + export queue
centralised_address (read)
   |
CSV worker -> export volume
```

Federation remains the custom manifest/ES-module loader, not the Vite federation plugin. MFEs build/deploy independently inside the shell. Routes, module keys, manifest integrity and mount props are unchanged.

The shell gives each federated module its own DOM host, keyed by its registry
identity. Keep this boundary when changing routing: Cases and Delegation attach
Shadow DOM surfaces that cannot be removed from a reused host element. Reusing
that element for a light-DOM module can hide the next page until a full refresh.

## Project layout

```text
frontend/
  src/                         Shell, auth/session client, navigation, pages
  flowable/                    Workflow and Email SPA source
  flowable-shared-components/  Source compiled into SPA and Cases
mfe-client360/                 Client list/profile/account details
mfe-inhousesystems/            Regulatory Services / PDPA
mfe-mastersearch/              Search, favourites/history, CSV UI
mfe-pif-review/               PIF order review
mfe-reporting/                Synthetic reporting UI
mfe-admin/                    Access Rights / read-only Entra group directory
mfe-cases/                    Independent artifact; frontend lockfile/tooling
deployment/                   UI-only release/Compose/LAN settings
scripts/                      UI test/build/manifest checks
docs/                         Architecture/integration guides
docs/history/                 Historical Node guides, not current commands
docker-compose.yml            Shell/MFE services only
```

The six original business packages and Administration MFE retain their own lockfiles/builds. Cases deliberately shares frontend dependencies/source but produces its own manifest/image. Workflow and Email remain local SPA pages. There is no root npm workspace.

## Current local installation and UI development

Use PowerShell7 for LAN deployment: `pwsh -File local-deployment/deploy-local.ps1 -Services frontend`.
Frontend-only deployment requires the existing Cases UI container to be running
for its manifest check. The helper checks this before building/replacing the UI
and reports the failing URL/status. See docs/deployment.md for scoped release
and dependency troubleshooting.

The local Docker Workbench now uses the Java API on port4000 (verified
2026-10-14), from independent Compose project workbench_gateway_api. Its recovery
guards, Workbench/Cases navigation, server mounts and LAN origins were preserved.
The original Node/PIF containers are stopped and retained for rollback.

The frontend checkout is `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell`
on `feature/workbench_ui_update`. The local UI deployment helper requires this
branch. Browser calls remain relative `/api`; nginx uses `backend:4000`, and
Vite uses `API_PROXY_TARGET` with default `http://localhost:4000`. Both API
implementations can retain this HTTP boundary. No sibling source import or
frontend URL rewrite is needed.

The unused deployment helper in `UI/WorkBenchGateway/workbench_appshell_gateway`
was retired on 2026-10-14. Use this checkout for UI deployment and the independent
Java API checkout for API deployment. `local-deployment/setup-lan.ps1` is retained for
LAN provisioning/certificate renewal; ordinary UI releases reuse existing settings.

Use Node26.13.0 and run these inside `frontend/`:

```powershell
npm ci
npm test
npm run build
npm run build:cases
npm run check:cases
npm run dev
```

The already-running API supplies local development. Do not restart Node/PIF while
Java owns port4000/shared writer volumes. Original remote dev scripts build/serve
preview rather than HMR. Cases commands use frontend dependencies/tooling.

Ports: shell5173; Client3605175; Regulatory Services5176;
MasterSearch5177; Reporting5178; Administration5180; Cases5189; API4000.
Search/Flowable PostgreSQL mappings remain5435/5436.

## Rebuild only the changed UI

After validation, from the frontend repo in PowerShell7:

```powershell
& ./local-deployment/deploy-local.ps1 -Services @('frontend','mfe-cases')
# For an isolated business MFE:
& ./local-deployment/deploy-local.ps1 -Services mfe-mastersearch
```

Run `pwsh -NoProfile -File tests/deployment/test-ui-deployment.ps1` for synthetic
deployment safety checks; it calls no real Docker or HTTP service.

The script builds before replacing only selected UI containers. It preserves the
existing LAN env/TLS/module registry and never recreates or retires APIs or
infrastructure. `local-deployment/compose.local.yml` is an empty UI compatibility
override. API network/credential changes belong to the API repo; use its scoped
scripts/deploy-local.ps1 for later API releases.
Do not use `down -v`, prune or remove-orphans for UI maintenance.

Frontend `VITE_*` settings are build-time values. Shared source changes require
SPA and Cases builds; MFE-only releases do not rebuild the shell/API. See
[deployment instructions](docs/deployment.md) and the
[Java API guide](../../Workbench_API/workbench_gateway_api/README.md) for the
separate API boundary, for the completed local cutover, later API releases and rollback.

## Add a new MFE

1. Use an existing `mfe-*` package as a structural reference, excluding feature code, output and installed dependencies.
2. Give folder/package/Compose service the same `mfe-<feature>` name. Set public key, base route, API prefixes and contract version in `mfe.config.json`.
3. Export symmetric `mount`/`unmount`; use injected `apiClient`, `roles`, `pathname`, `navigate`. Bundle React into one self-contained JS module and scope styles to the root.
4. Add the UI Compose service; generate manifests/hashes through the package build, never manually.
5. In the separate API repo, register the browser-reachable manifest URL, route and roles in `src/main/resources/config/modules.json`, or a deployment-owned registry mount. Release compatible API handlers first if needed.
6. Add public registration to this repo's `tests/deployment/fixtures/mfe-registry-contract.json`: this is test data, **not** runtime configuration/authorization.
7. Run package tests/build/contracts and `node scripts/verify-remotes.mjs`. Optionally supply an exported runtime registry JSON file as its first argument.
8. Publish hashed assets before switching the manifest, retain previous artifacts, and verify through the signed-in shell.

See [federation contract](docs/federated-module-integration.md). Cases has its documented shared-source exception; original business MFEs must not import sibling/host source.

## Features retained

Client360 retains list/reset/category/sort, profiles/accounts, dealer, Controls/segregation and PDPA compliance links. Regulatory Services retains system selection and PDPA CRUD/multiple accounts/history/report preview. MasterSearch retains exact/pattern criteria, ordered columns, hidden account-ID row linkage, top-50/count, personal favourites/history and cancellable asynchronous exports.

PIF Review provides order verification. Reporting remains synthetic. Notifications retain bell/preview, view-cleared unread badge, bounded list/confirmation and authenticated SSE. The shell also hosts Workflow, Email, and Cases.

Client/PDPA queries use PostgreSQL, not runtime Redshift. Gold remains read-only; CARS writes/audit are atomic. Query/import locations are in the Java README; no imports are needed because the code moved.

## Administration / Access Rights

`mfe-admin` provides `/admin/access`, replacing the generic Access Rights placeholder. Its read-only page retrieves all Entra groups through the Java Graph endpoint and offers name/Object-ID search, group-type filters, sorting and pagination. Graph credentials and permissions stay in the API repository; no browser Graph token or secret is required. Five-minute backend caching is identified in the retrieval timestamp.

The existing Entra supervisor/API allowlist checks remain unchanged. This iteration does not assign groups to modules or implement group-based RBAC. **Manage Modules** was removed from the registry; Execution Monitor, Workflow Incidents, Workflow Editor, Decision Tables, Email Templates, Case Configuration and Business Calendars remain their existing local SPA pages.

Click a group name to open `/admin/access/groups/:groupId`. **Users** lists direct members with name, sign-in name, email and Object ID; **Nested Groups** links to child groups, which open the same detail view at the next level. Each list supports search/pagination; users are not flattened across nested memberships. Null profile fields remain visible with a permission notice when appropriate. This is read-only and retains the same supervisor checks.

Manifest `/ui/admin/manifest.json` is served through the shell's nginx/Vite proxy to the independent service on port 5180. After initial registry/proxy registration, rebuild only `mfe-admin` for compatible UI updates. See [Administration package guide](mfe-admin/README.md) and [backend Graph setup](../../Workbench_API/workbench_gateway_api/README.md#microsoft-graph-retrieve-entra-groups).

## Reuse export and notifications

1. Register a Java `ReportDefinition` bean with validated parameters, ordered columns and a cancellable row producer.
2. Declare `/exports` in the MFE API prefixes, then use its injected client:

```js
const {data: job} = await apiClient.post('/exports', {
  reportType: 'your-report-key', parameters: { /* inputs */ }
});
const {data: progress} = await apiClient.get('/exports/' + job.id);
```

3. Show generating/completed/error states, allow `POST /exports/:id/cancel`, and use authenticated `/exports/:id/download` once completed.
4. Java handles the queue, bounded batches, progress, ownership, safe CSV and one-hour expiry. MFEs never submit SQL or implement their own worker.

See [export service guide](../../Workbench_API/workbench_gateway_api/README.md#reuse-asynchronous-csv-export). Master Search and PDPA already use it.

Feature APIs publish confirmations through Java `Notifications` after successful operations; external producers use authenticated publication/intake contracts. The shell owns the bell/SSE. Never expose publisher keys in MFEs. Workbench inbox and the separately owned email/delivery Notification Service remain distinct.

## Authentication and validation

Frontend sign-in remains unchanged. Java verifies Entra v1/v2 signature/issuer/audience/tenant/scope/caller and supplies roles/session headers through existing routes. RBAC is server-side. `ENTRA_DEV_DEFAULT_ROLE=sup` remains development-only; clear it for token roles. Do not enable bypass to fix deployment.

If the shell cannot load its authenticated `/api/me` profile, the recovery screen displays a controlled diagnostic code rather than raw identity/API details. Retry handles transient connectivity failures. **Continue sign-in**, when offered, renews the Workbench sign-in through the existing login screen without Microsoft-wide logout. If `/api/me` never appears in browser Network, token acquisition may have failed before Axios sent the request; use the displayed diagnostic to distinguish missing/expired tokens, silent-sign-in timeouts, Entra configuration errors and backend failures. No frontend fallback assigns privileges. See `frontend/src/auth/workbenchProfile.js`, `entraToken.js` and `frontend/src/hooks/useWorkbenchUser.js`.

```powershell
./scripts/test-all.ps1
# In frontend:
npm test
npm run typecheck
npm run build
npm run build:cases
npm run check:cases
# In an original remote:
npm test
npm run build
npm run test:contract
npm run test:artifact
```

There is no root lint/formatter command. Java tests run separately. Fixtures do not prove real Microsoft MFA/SSO, LAN or EKS acceptance. Existing tracked environment files remain unchanged; exposed credentials require separately scoped rotation/history review before publishing.

The current Java API is running; exact Node rollback image workbench-backend-rollback:before-java-20261014 and its original stopped container are retained. `docs/history/` and older README backups are historical references, not current operating commands.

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
## Access Rights deployment

Access Rights is included in local and dev deployment descriptors as independent
`mfe-admin` (module `access`, `/admin/access`). Local assets use the same-origin
`/ui/admin/manifest.json`; the LAN registry must register it as federated for
`admin` and `superadmin`. Release the Java API asset proxy before the guarded
`local-deployment/deploy-local.ps1 -Services @('mfe-admin')` release. Cloud descriptors
include its static image in the existing frontend init-copy model; they do not
perform a cloud rollout. See [deployment decision](docs/decisions/ADR-005-access-rights-deployment.md).
