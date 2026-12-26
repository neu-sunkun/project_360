# Workflow and Email SPA integration

## Drafts awaiting publication (2026-11-24)

Workflow and Decision catalogue publishers read `GET /api/v1/authoring/{kind}/awaiting-publication`
through the authenticated host client. The result joins the existing authoring feed
invalidation and catalogue refresh cycle. Matching rows show counts alongside their
existing status, sort ahead of other rows and can be filtered by Awaiting publication.
Both groups retain their previous order. Each kind's publisher role gates the read.

The heading's Review drafts count includes every definition for that kind. Its
review route lists the endpoint's items newest first, even when MAIN/REUSABLE
filters hide a workflow in the catalogue. Links open Drafts for publication directly
in the existing editor. A failed refresh retains the last counts and review rows.
The review route shows Retry, as does a catalogue with the Awaiting publication
filter applied and no previous result. Release after the Workflow Service endpoint
is available, following the shared inbox and Gateway releases for publication alerts.

## Live Workflow and Decision catalogues (2026-11-04)

The main lists now refresh on the existing definition-change authoring feed through
Gateway. List metadata and the current owner's draft summaries are invalidated
together; status, published version, links and existing status ordering update
without a page reload. This does not expose other users' private drafts or add
submission fields absent from the existing list contract. Publisher-only lists
never query the editor-only owner projection. Published-only catalogues remain
readable under their existing authorization.

TanStack Query retains the last successful rows during failed refreshes, with
visible Retry, type-specific Workflow keys and cancellation of superseded reads.
Signals arriving during an old in-flight read cause one follow-up read, coalescing
bursts. One feed is scoped to each mounted catalogue and closes on unmount/logout;
no new connection starts on ordinary renders. Hidden tabs defer signal refreshes
and catch up when visible. Queries retain a 60-second visible-tab fallback for
missed/unavailable events. Viewers without an authoring role use these authorized
reads without opening an authoring or global operator stream.

Applied and unfinished name/status filters, MAIN/REUSABLE/ALL choice and copy form
input survive updates. A selected status remains selectable even when its final
matching row changes status; it shows no matches until changed or cleared. Other
modules keep CatalogSearch's prior default behavior. Open editor/canvas behavior
is untouched. No new API, schema, backend timer, origin, credential, dependency or
platform resource. Release frontend only after production build and shared Cases
compatibility checks; Gateway/Workflow/Case/other MFE deployments are unchanged.

## Independent Decision Table roles (2026-11-04)

Decision catalogue rows order Draft before Published, with Submitted/Outdated
drafts between them. Search/status filters and within-group ordering are retained.
This sorting is frontend-only and adds no API or runtime configuration.

Decision XML export buttons are temporarily hidden across draft, review/history
and published-version views. The export handlers/client/API and their independent
decision-role checks remain implemented. Workflow export controls are unchanged.
This is frontend presentation only; no backend or schema change is required.

Decision creation/editing uses decision-editor; review/publication uses
decision-publisher. Workflow/Reusable retain their workflow role pair. List actions,
published-view Edit/Review and XML exports use only the owning domain. Personal
access requests carry kind and cache by kind; decision responses must echo DECISION,
with no workflow/old-server fallback. Source independently enforces kind on every
new and legacy authoring command, history and export. Existing owner/contributor
self-publication restrictions and outdated-draft handling remain unchanged.
Gateway normalizes role pairs for mounted/default registries without changing URLs.
Deploy gated Workflow, Gateway, then frontend, with shared Cases build/check only.
Role definitions can be created with Gateway's audited explicit tenant-scoped SQL;
assign users/groups through Access Rights. No automatic grants or new platform
resource/config/schema/timer/credential is introduced.

## Submitted workflow review tests (2026-11-03)

The saved preview heading has a right-aligned action row for Export selected XML,
Test workflow rN and Publish selected revision. MAIN review tests require the
existing superadmin test permission and Publisher role. They send the selected
definition/draft/revision/hash through Gateway to the new additive test-runs
endpoint and never substitute the latest published workflow. An older backend
returns a visible error rather than starting a different version. Starting a test
locks its inputs/Cancel until the request finishes and navigates to that execution.
Native Flowable test storage and append-only authoring revisions preserve exact
source evidence; no application schema or new configuration is required.

Execution Monitor and execution detail label version-0 TEST runs Submitted draft
test and retain their runtime diagram instead of linking to a nonexistent published
version. Withdraw is removed from the UI; submitted drafts remain read-only and
can be archived, with history preserved. The legacy backend contract is retained.
Release Source Workflow with its existing migration/preflight gate before frontend.
Shared test-panel changes require SPA/Cases build checks. No platform impact.

## Return to the previous Workflow page (2026-11-03)

Workflow Back links now follow the page visited immediately before the current
screen, retaining that page's URL query and fragment. For example, Published
version → Edit → Back returns to the published version; a second Back returns
to the catalogue or history page that opened it. The same behavior covers decision
authoring/history, execution views and Case configuration detail.

The module retains a bounded in-memory navigation history and follows browser
POP/REPLACE operations, so Back does not push a new entry and bounce forward again.
Query-only changes on the same page are skipped. Direct links, refreshed pages or
unknown/outside-module history retain the existing safe catalogue/version-history
or execution return destination. Back never uses an arbitrary caller-supplied URL.
No saved draft/canvas, API, authentication or permission contract changes. Release
only the frontend after tests/build and shared Cases compatibility checks. No platform impact.

## Personal drafts and independent publication (2026-11-02)

The dependency update notice appears above the draft actions in the personal editor,
and loads its existing amber border/background even when opening the editor directly.
Apply/Keep buttons retain an 8px horizontal gap and spacing when they wrap.
Both buttons explicitly say they save the draft. The confirmation names the saved
revision and explains that editing can continue and submission can wait. The action
row shows Unsaved changes or All changes saved with the draft revision, and distinguishes
pending checks/processing, stale sessions and unavailable reads from a confirmed save.
Confirmation messages retain their success styling and include an × close button
with an accessible Close message label, which hides
only the message without changing the reviewed draft or sending another request.
A reason is required for submission, publication, archiving and
published-base acknowledgement; saving and validating do not require one.
Change reason is prompted in a native modal only after clicking Submit for publication;
there is no reason field on the editing page. Cancel preserves the canvas and sends no
save/submission request. Other audited actions request their own action-specific reason.
The dialog stays open through failures, retains the entered reason and prevents dismissal
while processing. The draft action row aligns right and scrolls horizontally when needed.
The personal BPMN editor retains a bordered workspace and bordered palette buttons,
alongside the existing palette/canvas/properties separators.
Save draft is disabled until the XML differs from the saved draft. Submit is
disabled when the XML matches the draft's immutable published base, so saved edits
remain eligible for submission after saving/reopening. New unpublished definitions
can submit their initial draft. Formatting, namespace prefixes and exporter metadata
do not count as edits; content, mappings, dependency pins and diagram coordinates do.
Editor command events include undo/redo and DMN cell/rule changes. Selection and zoom
do not mark changes. During an asynchronous content check Submit and Save are disabled.
The initial editor export establishes how the opened XML is represented after import,
so automatic layout/default normalization does not enable Save or Submit. Editing is
held until that baseline is ready; loading/reviewing a replacement draft resets it.
Validation/submission reuse an unchanged saved revision rather than saving it again.
Existing stale-session, dependency review, frozen-draft and API permission checks
remain active. These are UI guards; the backend API contract is unchanged.
Release only frontend after Workflow/shared-editor tests and SPA/Cases build checks.
No platform impact.

MAIN/REUSABLE workflows and DMN decisions use a shared personal-authoring screen.
Editor (workflow-editor for workflows, decision-editor for decisions) opens their
own draft; Publisher (workflow-publisher or decision-publisher for its own domain)
lists submitted peer drafts and previews exact saved revisions read-only. Both
the publication list and saved preview display the submitted change reason; the list
wraps long reasons and preserves line breaks through the existing note field. Both
roles may coexist, but self/contributor publication is rejected by Workflow API.
The user creates/assigns these roles later. All new requests use the shared host
gateway client, including XML export and authenticated workflow-watch enrollment.
Submission freezes content; unwanted submissions can be archived. Dependency banners
and background checks preserve the live canvas and personal Apply/Keep choices.
Other users' publications retain drafts and require explicit base comparison.
History includes archived saved revisions. Published-version and personal-revision
XML downloads are audited; import/autosave are not included. Source's
docs/personal-authoring.md specifies V25/V26/V27, compatibility and release gates.
Build/check shared Cases code, but replace only Gateway, Workflow and frontend.

## Email template dependency review (2026-10-29)

The Workflow Editor includes email template updates in its existing Needs review
banner, with links to exact published template versions. Apply updates and Keep
selected versions both include unsaved canvas XML and optimistic draft/review
revisions. Conflicts retain local edits. The template catalogue refreshes before
applying email updates so updated pins render in the properties panel. Authors review mappings,
validate and publish explicitly. Runtime workflows remain pinned.

Release Notification's bounded published metadata endpoint first, then Source
Workflow Service after its V23/V24 migration gate, then this frontend only. Existing
watch/inbox routing and authorization are reused. No new browser API path/origin,
configuration, credential, timer or platform resource is required; email-version
links reuse the existing SPA route and Nginx fallback. Build/check Cases for shared
source compatibility without replacing its runtime. See Source's
docs/workflow-dependency-review.md for scan bounds, recovery and schema impact.

## Email Template drafts and publishing (2026-10-29)

Create template or Create draft opens the visual editor. Save draft accepts
unfinished subject/body/blocks and saves them durably. Close and return later,
then choose Continue editing on the template row. Publish validates the editor,
saves its current contents and publishes that exact saved revision. Successful
publication opens the immutable version and clears the draft. A stale409 keeps
the current editor values so the author can review the current saved state.

The administration list shows Draft/Published and Published version separately.
A pending draft can coexist with an older published version. Draft-only entries
show Not published. The editor's current draft revision comes from the API and
is never assumed to start at1 or increment by1. Existing version history remains
published immutable history; draft save events are recorded by Notification's
configuration audit.

Only administration uses templates?includeDrafts=true and the new draft APIs.
Workflow Editor's catalogue, saved BPMN references, reminders and actual sending
remain published-only and unchanged. Published versions are never overwritten.
Email publication now participates in the dependency review described above.
Release services/notification_email_service with its additive V6 migration gate
first, then frontend only. No Gateway/Workflow/Case release, new browser origin,
credential, dependency or polling is required. Notification's serving Flyway is
disabled and its dev chart uses a separate migration Job; EKS rollout is external.

## Authoring list search (2026-10-29)

Use Search or Enter to apply the fields together; Clear restores the list.
Text matching is a case-insensitive literal substring with surrounding spaces
ignored. Workflow Editor searches Workflow Name, Decision Tables searches Name,
Email Template searches the displayed template key as Template Name, and Case
Configuration searches Request Type name or code. No matches has its own message.

All four pages offer All statuses plus the distinct
statuses displayed in their complete loaded list, before name/status filtering.
Email Template combines Template Name and Status on Search/Enter; Clear resets
both. It offers Draft and/or Published only when present in the full catalogue.
A template with a pending draft displays Draft, including one with an older
published version. Filtering never removes other available dropdown choices.
Workflow keeps its existing MAIN/REUSABLE/ALL filter and Needs review/Draft
precedence. Configuration status remains the prefix version's effective-date
Active/Future/Expired, rather than the request type's enabled flag. Filtering
does not send extra API or directory requests. The forms wrap within narrow
panels; the Email table's rounded outer frame is retained.
Each search form sits inside a padded white box with a rounded border, matching
Execution Monitor filters. Red Clear and blue Search share a bottom row aligned
to the right; fields and actions wrap within narrow panels.
Email search actions use the shared reject-button/primary-button classes as well
as their standalone email styles, retaining filled colours and white text under
the embedded Workbench button cascade.

Release frontend only after SPA validation and Cases shared-source compatibility
build/check. No platform impact, API contract, schema, permission, configuration,
dependency or polling change. Existing local branch/deployment guards apply.

Cases recovery now consumes protocol-2 scoped revision signals with retained read
retries and a silent-stream watchdog. Healthy connections do not run the 60-second
full-data browser refresh. Keep old-server compatibility and all other module
timers. Source Case API V8 migration precedes the independent Cases-only release.
See cases-recovery.md; the host client still owns token/session forwarding.

Cases SSE transport (2026-10-22): shared hostFetch preserves live readable bodies
using the injected Axios fetch/stream adapter; ordinary JSON stays unchanged.
Cases is an independent compiled copy, so its live row-refresh correction is a
Cases-only release. Shared Workflow/Email host integration compatibility is tested;
the shell and its existing bell do not need replacement for this Cases fix.

Email Template Configuration retains a visible 1px outer table border and 8px rounded corners at all panel widths. Only the separate heading divider is removed. Keep the table header corners rounded as well; preserve scrolling and mobile cards.

2026-10-22: Email Template Configuration removes the heading separator above its
template table. Detail/editor separators stay unchanged. Release frontend only
for this CSS adjustment; no API, data, polling or platform impact.

Group voting requires frontend + Cases release after Source's V17/V18 gate and
Workflow Service. Shared canonical task metadata supports local group selection
and approval/rejection thresholds; Cases uses stage snapshots and authenticated
canVote metadata. Java gateway/shared Notification need no source replacement.
Existing API paths and host boundary are reused; see [group voting](group-voting.md).

Dependency review adds status priority, a named/versioned draft banner and optional personal watching to this SPA. `hostFetch` permits only `/notifications/workflow-watches/{UUID}` outside existing domain prefixes; internal publishers and external URLs remain rejected. Shared editor/client changes are compatibility-built with Cases; authoring-only behavior needs only frontend release. See [dependency review](workflow-dependency-review.md).

Dependency review adds status priority, a named/versioned draft banner and optional personal watching to this SPA. `hostFetch` permits only `/notifications/workflow-watches/{UUID}` outside existing domain prefixes; internal publishers and external URLs remain rejected. Shared editor/client changes are compatibility-built with Cases; authoring-only behavior needs only frontend release. See [dependency review](workflow-dependency-review.md).

## Repeated viewport resizing (2026-10-15)

Workflow Incidents and other local Workflow pages keep fitting the workspace
after repeated shrink/grow, including opening/resizing docked developer tools.
integration.css names workflow-platform-root on its surface selectors explicitly
so flowableStyles does not scope those selectors to a nonexistent descendant.
The root grows with flex and retains parent-relative height100% despite later
responsive CSS; --workspace-height sizes children rather than the measuring root.

Previously the scoped flex/height rules missed the root, which shrank but stayed
at the old measured height on expansion. Regression coverage runs CSS through
the real PostCSS scoping plugin and checks the root cascade. An isolated headless
Edge fixture using actual components and synthetic incidents reproduces the old
failure and verifies repeated desktop/narrow resize cycles. Release frontend
only; shared Cases source, APIs, authentication and stored data are unchanged.

## Entra assignee names (2026-10-14)

After Browse users selects an Entra user, the Workflow Editor Assignee field
shows the returned directory name immediately and continues to save the stable
tenant/object identity in BPMN. Reopening the draft resolves its current name
through the existing authenticated directory API. The original ID is available
in the field title and remains visible if the saved user's lookup is unavailable.

The name field is read-only to prevent names being written as assignment IDs.
Browse users replaces the selection. Clear selection clears the ID and focuses
the input so an author can type an expression such as `${approverUser}`. Local
identities, expressions and notification/reminder email values keep their normal
editable behavior. Reusable-workflow assignee overrides share this presentation.
Published viewer mutation controls remain absent.

Implementation: shared `DirectoryUserField.tsx`, its HTTP-level regression tests
and `PropertiesPanel.directory.test.tsx`. Tests cover immediate selection,
reopening without BPMN mutation, clear/expression focus, stale responses and
directory failures. Build the SPA for release; verify Cases typecheck/build and
artifact compatibility because both artifacts compile shared source. No API,
schema, credential, deployment-configuration or DMN lifecycle change is required.

Current frontend-only boundary (2026-10-14): deploy only UI artifacts with
`local-deployment/deploy-local.ps1`; independent Java now supplies the live API. Java source is
in `C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api` and its
local cutover is verified; real Entra/EKS acceptance remains separate. Existing LAN TLS/env/registry files are reused without
automatic regeneration. Earlier combined-stack release notes below are historical.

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

The Cases-only approval projection reads exact execution diagrams and pinned
future reusable versions through existing authenticated Workflow APIs. It counts
the selected route, later sequential approvals and parallel branches, excluding
unselected exclusive alternatives. Unknown route totals are labelled explicitly.
No API contract, gateway, Java service, schema, alert or delivery change is needed.
Rebuild/deploy mfe-cases only; verify the SPA build for shared-source compatibility.

## Workbench Cases navigation (2026-10-12)

The top-level Workbench item (WB, order 1, empty group) opens the existing Cases
remote. Its registry key stays `cases` to match the manifest; only its label and
position change. Register `/workflow/cases` once. A second entry with key
`workbench` at that path wins equal-length route matching and fails identity
validation. Registry-only changes belong to the independent API. UI deployment preserves
the existing LAN-mounted registry; Java registry/navigation parity is present; preserve the existing LAN registry bytes. No SPA or Cases rebuild is needed.

## Conditional incident-to-monitor return navigation (2026-10-15)

Incident recovery links pass an internal validated returnTo for Workflow Incidents.
Only that entry context makes Execution Monitor show Back to Workflow Incidents.
Direct visits/other modules/incidentId alone do not show it. Apply/Clear/reload and
the existing process-history return path retain the marker; Clear removes only
data filters. This is SPA-only and deploys frontend, preserving all API/Cases/LAN
configuration. No browser-history guesses or external navigation targets are used.

## Process Execution navigation (2026-10-12)

Process Execution is linked-only: admin-processes remains registered with its
existing supervisor role and /workflow/processes route, while the sidebar respects
showInNavigation: false. Hidden entries are excluded from navigation groups and
saved Recent shortcuts. ModulePage still matches the full authorised registry;
Case/Execution/incident links can open process detail. useModules data and APIs
are unchanged. This fix needs only a Workbench frontend rebuild/deployment.

## Cases created-date search (2026-10-12)

Cases sends optional createdFrom/createdTo ISO dates alongside existing text and
paging to Source Case API. Both bounds include their full Singapore day, and
either may be omitted. No-filter API requests are unchanged. Date inputs remain
draft filters until Search; Clear resets all filters and page zero. Date filters
persist across paging, page-size changes and status refresh. Shared client/CSS
edits are additive and preserve other consumers. Deploy the compatible Case API
first, then only the independent Cases MFE. No gateway, Workflow Service or
Notification Service deployment is needed. See mfe-cases/README.md.

## Cases support messages (2026-10-12)

Cases list, creation and detail use concise business-facing errors rather than
service diagnostics. Saved cases whose workflow has not started retain their
case number and direct users to support. Processing errors do not imply that all
work stopped: notification failures can follow completed engine work. Cases no
longer offers Retry start or recovery links; protected supervisor recovery remains
in the Workflow SPA Execution Monitor. Optional shared control error messages
are provided only by Cases. Rebuild Cases for this change; SPA compatibility is
verified with its typecheck/build. See mfe-cases/README.md for user behavior.

Implemented 2026-10-08 in the Updated_WorkbenchGateway checkout on feature/workbench_gateway. Since 2026-10-12, the local development/deployment target is `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell`, with the same application composition. As of 2026-10-14, its local UI deployment helper requires `feature/workbench_ui_update`; LAN setup retains its separate `dev` guard. Workflow and Email are local React pages in the existing Workbench SPA. Cases remains a custom manifest/ES-module MFE. The existing five business MFEs retain their package ownership and deployment model.

## Source and scope

Feature source was imported from C:/Projects/WorkflowSystem/UI/WorkBenchGateway/workbench_appshell_gateway, including its current working-tree changes. This donor is on Case_WorkflowEditor_Email_Calenders_Frontend at import time; the destination remains feature/workbench_gateway. The earlier WithLogin/master checkout is not the destination. See workflow-source-provenance.json for 144 original donor file hashes and their new locations. Those hashes describe the original source; imports, host routing and compatibility adaptations intentionally change destination bytes.

Workbench authentication/session startup, effective backend roles, notifications, client/search/PDPA/export APIs, Reporting/PIF services and the five existing root MFE folders are retained. No Workflow Service, Case API, Notification Service, Java, database or schema changes are included. Existing local .env files are preserved.

## Folder and dependency ownership

```text
workbench_appshell/
  frontend/
    package.json                     one dependency installation and lockfile
    package-lock.json
    vite.config.js                   Workbench SPA build and local proxy
    tsconfig.json
    src/                             existing shell, login, navbar, sidebar
    flowable/
      workflow-platform/src/         Workflow pages and local route adapter
      email-template-editor/src/     Email authoring pages
    flowable-shared-components/src/   shared components, API, engine helpers, styles
    dist/                            generated Workbench + Workflow + Email SPA
  mfe-cases/
    package.json                     convenience scripts; no own deps/lockfile
    mfe.config.json                  Cases identity and allowed API paths
    tsconfig.json
    vite.config.ts                   independent manifest library build
    Dockerfile
    Dockerfile.dockerignore          allowlisted repository-root build inputs
    nginx.conf
    src/{entry.tsx,routes.tsx,pages/}
    scripts/{generate-manifest.mjs,check-bundle.mjs}
    dist/                            generated Cases JS, CSS and manifest
```

flowable/ and flowable-shared-components/ have no package release, standalone server or independent build. Both consumers import shared source directly. Root-level mfe-cases/ has a separate build command and artifact, but intentionally uses frontend/package-lock.json and the repository-root Docker build context so shared source is available. The Cases Dockerfile-specific allowlist copies only its source and required frontend build/shared inputs, excluding other application sources, node_modules, generated output and local environment files. Install dependencies once in frontend/, not in mfe-cases/. Cases uses frontend dependencies through explicit build/type resolution; Vite keeps one React dependency instance across shared source. The unrelated root MFEs still install their own dependencies.

## Routing and shell integration

WorkbenchLayout remains mounted and supplies the actual SideBar, NavBar, session guard and authenticated Axios client. The existing authenticated GET /api/modules supplies the same backend-filtered registry to navigation and ModulePage; GET /api/me supplies effective roles. There is no second login or separate copy of the sidebar in Workflow, Email or Cases.

ModulePage still selects the longest allowed registered path. Entries marked local with appId workflow-platform load WorkbenchWorkflowRoutes through the host router. Cases is federated at /workflow/cases with manifest /ui/cases/manifest.json. Unregistered local pages are rejected rather than bypassing the role-filtered registry. /workflow redirects to Cases. Existing business routes still use their original loader behavior.

The imported Workflow Platform retains its existing screens:

| Base route | Build/runtime |
| --- | --- |
| /workflow/cases (list, new, detail) | Independent Cases MFE |
| /workflow/workflows (new, designer, published/history) | Workbench SPA |
| /workflow/decisions (new, designer, published/history) | Workbench SPA |
| /workflow/executions and /workflow/processes/:id | Workbench SPA |
| /workflow/dead-letters | Workbench SPA, all workflow incidents |
| /workflow/dead-letters/notifications | Workbench SPA, retained Notification DLQ recovery |
| /workflow/case-configuration | Workbench SPA, retained Workflow administration |
| /workflow/business-calendars | Workbench SPA, retained Workflow administration |
| /workflow/email-templates | Workbench SPA |

Lazy route chunks are part of one Workbench release; they are not remote manifests. Feature CSS is scoped to the Workflow workspace, including bpmn-js/dmn-js styles. Responsive rules use the available workspace width. Cases renders into a Shadow DOM with separately verified styles. Neither feature renders a second shell.

## Gateway and authentication

The existing dispatcher, verified identity, auth, rate limiting, breaker, metrics and startup remain authoritative. The three additions are stream proxies registered before express.json():

| Gateway prefix | Environment setting | Local Compose default |
| --- | --- | --- |
| /api/services/workflow-platform | MS_WORKFLOW_PLATFORM_BASE_URL | http://host.docker.internal:8080 |
| /api/services/workflow-platform-cases | MS_WORKFLOW_PLATFORM_CASES_BASE_URL | http://host.docker.internal:8081 |
| /api/services/workflow-platform-notifications | MS_WORKFLOW_PLATFORM_NOTIFICATIONS_BASE_URL | http://host.docker.internal:8082 |

All use authenticated delegated requests, preserve raw XML bodies/query strings and forward the verified bearer token. The gateway strips spoofed identity/internal recovery headers, sets Workflow actor headers from req.user, and strips browser cookies from service calls. Client timeout is one second longer than the upstream timeout. Missing configured services fail with 503. Feature requests use the host Axios /api base and only the three allowed /services/.../api/v1 prefixes; they do not connect directly to upstreams.

Failed-execution restart and Notification retry/replay require a verified supervisor and server-side keys of at least 32 characters. Configure EXECUTION_RECOVERY_GATEWAY_KEY_FILE and NOTIFICATION_DLQ_GATEWAY_KEY_FILE with readable secret-file paths that match the relevant upstream credentials. Missing keys fail closed. Never put these values in VITE_* or feature source. The base Compose file does not mount these files. `local-deployment/compose.local.yml` adds read-only mounts using host paths from ignored `deployment/local.env` for the existing local services; see [deployment setup](../docs/deployment.md).

Cases assets are public static code proxied at /ui/cases/ through backend/src/gateway/workflowPlatform.js. UI_CASES_BASE_URL is http://localhost:5189 for a directly running gateway and http://mfe-cases:8080 in Compose. Static proxy requests omit authorization/cookies. This does not make Case APIs public. The existing unrelated /api/workflow Flowable example remains separate; imported pages use the three application-service prefixes above.

## Build and check

Use Node 26.13.0 (matching the frontend Dockerfiles) and the committed lockfile. From frontend/:

```powershell
npm ci
npm test
npm run build
npm run build:cases
npm run check:cases
```

npm test runs Node host tests and the Vitest TS/TSX feature tests, including the sibling mfe-cases tests. From mfe-cases/, npm run build and npm test delegate to the frontend build/check commands; npm run dev builds Cases and serves preview on port 5189. npm run build typechecks Workflow/Email/shared source and builds only the SPA into dist/. build:cases typechecks the separate graph and generates ../mfe-cases/dist/. check:cases imports the actual emitted bundle into jsdom, checks lifecycle/navigation/abort behavior, verifies JS/CSS SHA-384, and confirms fonts are self-contained. Do not hand-edit generated output.

From backend/, npm ci then node --test checks the gateway and existing APIs. From the repository root, docker compose config --quiet checks Compose without deployment. scripts/test-all.ps1 also tests the other services/remotes and runs both frontend builds; scripts/verify-remotes.mjs expects all six remote outputs already built. These broad checks need dependencies for every selected package.

## Local run and deployment

Workflow Service, Case API and shared Notification Service must already be available separately. The existing Workbench Flowable REST example on port 8090 does not replace those application APIs. For Compose, override the three MS_WORKFLOW_PLATFORM_* settings in the invoking environment when upstream addresses differ from the defaults. Existing backend/.env direct-run values are not overwritten; Compose environment entries override env_file values for these paths.

For the existing local stack, verify `deployment/local.env` against its example and run the application-only deployment command:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File local-deployment/deploy-local.ps1 -RemoveObsoleteContainers
```

This assumes the existing Workbench dependencies and separately owned Source/Notification services are already running. The script builds before replacement, preserves infrastructure/data and cleans only the explicitly obsolete UI service names after readiness checks. See [prerequisites, commands and local ports](../docs/deployment.md). The base Compose file can bootstrap Workbench infrastructure in a fresh environment, but it does not start separately owned application services or provision a client into an already imported Keycloak realm. Cases uses host port 5189 to avoid Reporting (5178) and donor Workflow app ports. For direct local development, run backend npm run dev and frontend npm run dev; build Cases, then serve mfe-cases/dist on localhost:5189 with npm run preview:cases from frontend/ (or npm run dev from mfe-cases/). Open Workbench at localhost:5173 and use its login.

| Later change | Build/deploy |
| --- | --- |
| Workflow or Email pages | Build frontend once; deploy the Workbench SPA |
| Cases pages | build:cases + check:cases; deploy only Cases assets/image |
| Shared source used by both SPA and Cases | Rebuild/test and deploy both consuming artifacts |
| Shared source used by just one consumer | Rebuild/test and deploy that consumer |
| Gateway paths, security guard or baked-in registries | Rebuild/deploy backend |
| Java/API behavior | Deploy the owning service separately |

There is no published shared-package step. A shared change does not automatically update already-deployed artifacts; each consumer includes the source version present when it was built. Keep API contracts compatible during staggered releases.

Production hosting must serve frontend/dist as the SPA, fall back to index.html for browser routes such as /workflow/workflows/123/edit, and proxy /api/ plus /ui/cases/ to the gateway BEFORE that fallback. Point UI_CASES_BASE_URL at the independent Cases asset service. Publish hashed Cases JS/CSS first and manifest.json last; keep old hashed files for rollback. Manifest caching is disabled at the asset server, while the loader caches manifests for 60 seconds. CSP must allow the loader's Blob module and injected scoped styles. The frontend Dockerfile now builds the SPA once and serves it with nginx, including deep-link fallback and the gateway/Cases proxies. Direct `npm run dev` still uses Vite. Production TLS/ingress and private service access remain deployment-owned.

## Verification and remaining limits

On 2026-10-08: SPA typecheck/build passed; Cases typecheck/build and generated-bundle smoke passed; 26 host tests passed; The latest relocation check passed all 58 Vitest files / 202 tests using npm run test:flowable -- --maxWorkers=1. Backend: 228 tests, 221 passed, zero unexpected failures, three opt-in skips and four pre-existing session TODOs. Existing root MFEs and local .env files were preserved; donor file hashes were recorded for source traceability.

The current working tree was subsequently deployed locally: ten application builds, healthy application containers, compiled SPA/deep links and 39 referenced assets, six remote integrity checks, five reachable gateway upstreams, direct read-only application API checks, and unauthenticated gateway rejection passed. Twelve obsolete Workbench UI containers were removed; all databases, volumes and Source/Notification dependencies were preserved. The isolated backend-image suite passed 219 of 228 tests, with five skips and four existing TODOs.

This does not prove real Entra sign-in, authenticated Workflow/Case/Notification mutations or production readiness. Browser automation could not connect. Reporting has a reachable health endpoint but cannot acquire its M2M token until the older running Keycloak realm receives the dedicated client; adding it requires separate approval and the realm was not changed. Existing session TODOs and large designer chunks remain. Next check: provision that one client after approval and verify actual Workbench navigation, designer saves, Email versioning and Cases approval with a signed-in user.

## Signed-in actor attribution (2026-10-08)

Workflow, Cases and Email Template writes use the authenticated Workbench gateway. The browser sends the signed-in user's access token through the existing API client; feature code no longer configures a local/default actor or sends `X-Actor`. After token/session validation and RBAC, the gateway derives `X-Actor` from verified identity. For Entra this is `entra-<tid>-<oid>` (lowercase UUIDs), matching the existing Workflow directory IDs. Login/display-name changes do not change this identity. Supported Keycloak and explicit local-bypass identities use `keycloak:<oid>` and `bypass:<oid>` respectively; this change does not enable bypass.

The proxy removes browser-supplied actor/provider/internal credential headers and supplies its own verified values. Writes with a missing or unsupported stable identity fail with 403 `ACTOR_ID_UNAVAILABLE`, before upstream mutation. Existing authentication, delegated scope/client/tenant checks, roles, request streams and recovery guards still apply. `X-User-Name` remains the display name for existing business services. Actor attribution is separate from task assignee, candidate membership and `approvedBy`; this change does not grant task permissions or rewrite those values.

Workflow Service and Case API already persist `X-Actor` in their command/audit handlers. The unchanged Notification template API already records it as each new version's `createdBy`. No Java/Notification service rebuild or database migration is needed. Notification delivery/replay/retry attribution is outside this change. Existing records showing `local-user`, `local-admin` or other defaults remain historical records; they cannot reliably be backfilled to the real user.

Read-only Workflow/Case/Email history resolves the existing Entra ID through the Workflow directory, showing a readable name with the ID in the tooltip. If directory access fails or the user is unavailable, show the stored ID. Directory lookups are optional for attribution: saving does not require a Graph lookup.

This release changes gateway plus shared frontend source: build/deploy `backend`, `frontend` and `mfe-cases`. From a PowerShell prompt in this checkout:

```powershell
& .\deployment\deploy-local.ps1 -Services @('backend','frontend','mfe-cases')
```

Acceptance after real Entra sign-in: create/save a Workflow draft, create an Email template version and create/update a Case/configuration record; inspect their existing audit/version fields for the same `entra-<tid>-<oid>` user ID. Repeat with a second authorized user and check the actors differ. Historical defaults must remain intact. Signed-token fixture tests verify gateway attribution and spoof rejection; they do not constitute a real Entra/browser or live business-write test.

Verification completed: 26 host tests and 59 feature suites / 203 tests passed. Host backend: 232 tests, 225 passed, zero unexpected failures, three opt-in skips and four existing session TODOs. Isolated built backend image: 232 tests, 223 passed, zero unexpected failures, five skips and the same four TODOs. Both SPA/Cases typecheck/build and Cases artifact integrity/navigation/lifecycle checks passed. All three selected Docker builds passed.

Deployed only `backend`, `frontend` and `mfe-cases` with the application-only script. All 22 containers are running; the other 19 container IDs (including Source/Notification and all infrastructure) are unchanged. Running gateway contains the stable actor resolver with `BYPASS_AUTH=false`. Post-deploy checks passed: health/readiness, 39 referenced SPA assets, deep-link fallback, six remote JS/CSS manifest integrity checks and unauthenticated 401 rejection for the feature APIs. Four tracked environment files match the original baseline. No existing business/audit data was edited, no commit was made, and no Source/Notification service was rebuilt or redeployed.

Remaining acceptance: sign in personally at http://localhost:5173, save/create records in Workflow/Email/Cases and inspect their newly persisted actor fields, then repeat with another authorized user. Signed-user attribution is proven at the gateway with synthetic verified tokens; actual Entra browser writes remain unverified. Existing historical default actors and the unrelated Reporting M2M-client limitation are unchanged.

## Case interaction SSE (2026-10-08)

The shared Workbench bell subscribes to authenticated per-user notifications and
links to the existing case route. Workflow/Email remain one SPA build; Cases
remains independently built and needs no rebuild for this feature. Deployment
requires the updated Source Workflow Service, gateway and SPA, a dedicated
server-only key, and directory group mappings/permissions for unassigned tasks.
See [delivery, setup and acceptance](case-interaction-notifications.md).


## Sharing the current Docker app on the LAN

See [LAN HTTPS hosting](../local-deployment/LAN-ACCESS.md). The combined SPA and independently built Cases use the same HTTPS origin; all business MFE assets are proxied using deployment-only registry addresses. Source/Case/Notification services and Cases artifacts do not need rebuilding. Login still requires each exact origin registered with Entra and trusted HTTPS on the client.

## Contextual Process Execution return navigation (2026-10-14)

Process Execution shows one Back link for the originating module: Workflow
Incidents, Execution Monitor or Workflow Editor. Process links carry a validated
application returnTo URL, preserving query/hash through reload/new tabs; child
executions keep the same module destination. A directly opened/legacy execution
URL defaults to Execution Monitor. The separate View workflow for this execution
action still opens the exact pinned version. No backend/API/history/authorization
change or browser-history guessing is needed. Only the Workbench SPA is rebuilt;
Cases/shared tooling and all independently owned services remain unchanged.

## Authoring UI follow-up (2026-11-02)

Published workflow/reusable/decision entries use Open to view their latest saved
publication. Edit inside the read-only view opens the Editor's personal draft;
Publisher-only users get Review drafts. Draft entries retain Edit. The personal
page owns vertical scrolling within the host and gives its canvas a bounded
height; draft/Fit controls occupy one horizontally scrollable row. Change reason
explains lifecycle audit requirements, while Save/Validate require no reason.
No platform impact or new service calls. All 403 shared UI tests and the production
build passed; the frontend-only local deployment and served asset checks passed.
Signed-in visual acceptance was blocked by unavailable Microsoft Edge access.

Published-view Back links now preserve the catalogue origin using fixed
`from=workflows` / `from=decisions` query markers, including direct/new-tab opens.
Links from history keep the Version history destination. The read-only BPMN
viewer refits after actual canvas layout changes and initially locks pan/scroll.
Use + or − to unlock navigation; Fit recentres the complete diagram and locks it
again. Node selection still shows read-only properties. Resize observers are
cleaned up on unmount. This adds no endpoint, origin, schema or configuration.
Follow-up validation passed all 407 shared UI tests, production build/type checking,
and Cases compatibility build/check. Cases remains on its existing deployed image.

## Outdated personal drafts (2026-11-04)

Authoring revision/version display prefixes are uppercase R/V. A personal draft
starts at R1; saves and lifecycle/review/restart commands append revisions, so the
current displayed revision can already be R3. This is one draft's saved history,
not a count of separate drafts. Stored numbers, API fields and XML exports are
unchanged by this presentation adjustment.

Personal MAIN/REUSABLE/Decision drafts now show Outdated when their published base
changes. Submit and Publish stay blocked. The owner sees "A newer workflow version
has been published. Update to the latest version to continue." Start from latest
published version opens a native confirmation explaining current content replacement,
unsaved edit loss and retention of saved revisions in read-only history. The Gateway
restart-latest command binds revision/publishedVersion; success alone reimports the
exact published XML as a new draft revision, including from an outdated submission.
Cancel, failure and live signals preserve the open canvas. No merge or fallback to
acknowledgement-only rebase. Owners manually reapply wanted edits. Snapshot published
version and summary stale flags are additive/optional for rollout compatibility.
Release gated Workflow first, then frontend; build/check shared Cases only. No
platform impact, new schema/config/timer/host/credential or Cases replacement.
