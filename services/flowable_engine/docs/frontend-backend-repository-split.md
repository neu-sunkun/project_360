# One frontend repository and one backend repository, without MFE

Date: 2026-10-07. Status: analysis and migration proposal; no runtime migration performed.

The requested target is one frontend Git repository containing one React application,
and one backend Git repository containing the browser gateway and backend services.
This document interprets the request as the whole Workbench, including existing client,
PIF and Reporting screens, not only the Workflow screens. Repository names below are
illustrative; no remote repositories or branches have been created.

Phases 1 and 2 remain the current implemented Workflow scope. This is a packaging and
frontend composition change, not implementation of the future public API or production
hardening phases. Existing backend services retain their domain boundaries.

## Current implementation and evidence

| Area | Current source | Consequence for the split |
|---|---|---|
| Workbench shell/authentication/navigation | Workbench `frontend/src/App.jsx`, `pages/WorkbenchLayout.jsx`, `auth/apiClient.js` | Retain one outer shell, authentication context and browser router. |
| Runtime UI composition | Workbench `frontend/src/pages/ModulePage.jsx`, `modules/FederatedModule.jsx`, `backend/src/config/modules.json` | This is MFE: manifests load independent bundles with mount/unmount and separate React roots. Removing the Module Federation plugin alone does not remove it. |
| Workflow features | Workbench `frontend/workflow-platform/src/pages`, `src/module/apps`, `vite.modules.config.ts` | Seven shared-source builds plus the separate Email Templates build become ordinary application features. Preserve Notification DLQ as well as the earlier seven screens. |
| Email authoring | Workbench `frontend/email-template-editor/src` | Import the editor directly; retain immutable versions and the isolated saved-email HTML preview. |
| Client/PIF/Reporting features | Workbench `client-360-ui`, `inhouse-systems-ui`, `master-search-ui`, `pif-ui`, `reporting-ui` | Convert all retained screens into locally imported components to meet the full no-MFE target. |
| Browser gateway | Workbench `backend/src/server.js`, `gateway/dispatcher.js`, `src/auth`, `src/routes`, `src/services` | Move to the backend repository. Preserve the full existing gateway and application routes, not just Workflow proxies. |
| Java APIs/engine/data | Source `../workflow_service`, `../case_api_service`, `contracts/messaging`, `infrastructure/postgres` | Already backend-owned; retain here as the basis of the backend repository. |
| Other Workbench APIs/state | Workbench `services/pif-service`, `services/reporting-service`, Compose/search/export/session resources | Inventory active implementations, callers and deployment wiring before moving. Folder presence alone does not prove a deployed service. |
| Shared Notification Service | `C:\Projects\project_360\services\notification_email_service` | Remains an external shared dependency under the current ownership rule. |

Source inspection found React 18.3.1 in the shell/legacy UI packages and React 19.3.0
in Workflow/Email packages, with slightly different router declarations. Independent
roots currently separate these dependencies. A single application must choose and
verify one compatible React/React DOM/router/auth-library dependency set before merging
components. Do not simply alias the directories into the shell and assume compatibility.

The dormant Workflow `src/App.tsx` also imports
`workflowEmailTemplateEditor/EmailTemplateEditorPage`; consolidation must remove this
remote import as well as the active manifest loader. Do not make that standalone app
the new host unchanged: it has its own shell and relative routes.

Additional source findings to resolve during inventory:

- The current Workbench checkout is on `Case_WorkflowEditor_Email_Calenders_Frontend`,
  not the gateway branch named by historical ownership notes. Source is on
  `MQ-and-Workflow-design-update`. Both working trees have substantial pending work;
  capture tracked changes, intended untracked files and recovery snapshots first.
- Reporting is registered with the same localhost manifest port 5178 as Cases, but
  is absent from the inspected local Compose service list. Establish its supported
  deployment and screen behavior before treating it as a working migration baseline.
- Legacy Flowable REST, PostgreSQL and Keycloak infrastructure also appear in Workbench
  Compose. Audit their actual consumers; do not delete them merely because embedded
  Flowable exists in Workflow Service.

These are source/configuration findings, not live browser or container verification.

## Target ownership and structure

```text
workbench-frontend/                 # one Git repo, one app build/release
  src/
    app/                           # root, router, layout, navigation
    auth/                          # browser login/token/session client
    api/                           # authenticated API adapters and DTOs
    components/                    # shared controls and presentation
    features/
      clients/                     # Client 360, Inhouse, Master Search
      pif/
      reporting/
      cases/
      workflows/
      decisions/
      executions/
      email-templates/
      case-configuration/
      business-calendars/
      notification-dlq/
      administration/
    styles/
  public/
  package.json                     # one app dependency set and lockfile
  vite.config.ts
  Dockerfile                       # static app assets only
  deployment/                      # frontend image/static-server settings

workbench-backend/                  # one Git repo, multiple service deployables
  gateway/                         # existing Workbench Express backend
  services/
    workflow-service/
    case-api/
    pif-service/                   # verified active standalone implementation
    reporting-service/             # when confirmed as retained backend scope
  contracts/                       # API compatibility + producer messaging
  infrastructure/                  # database/bootstrap and backend dependencies
  deployment/                      # API images, credentials, orchestration
  docs/
```

Use Source as the backend base and the current Workbench source as the frontend base.
Final names/remote URLs and history preservation strategy are migration inputs, not
assumptions to execute. Keep Git provenance through a reviewed history import/extraction
or documented source commits and transfer manifest. Do not commit local environment
files, credentials, generated exports, node_modules or build output.

One backend repository does not mean one backend process, one image, one database
owner or one release version. Keep independent Java POMs/Dockerfiles, gateway npm
dependencies and standalone backend service builds. Backend images must build without
a sibling frontend checkout; frontend must build without backend source.

Exactly two repositories applies here to the Workbench/Workflow product code.
Notification is currently a separately owned shared service. If the intention is
literally only two repositories including every shared service, incorporating
Notification requires a separate explicit ownership decision and migration scope;
this proposal does not silently absorb it. External HR/Finance and identity providers
remain service integrations rather than frontend/backend source to copy.

## Browser-to-backend contract

```mermaid
flowchart LR
    Browser[Browser: one React application] --> Edge[HTTPS edge / static frontend]
    Edge -->|/api/*| Gateway[Backend repository: Express gateway]
    Gateway --> Case[Case API]
    Gateway --> Workflow[Workflow Service / embedded Flowable]
    Gateway --> Other[PIF / Reporting / existing backend routes]
    Gateway --> Notification[Shared Notification Service]
    Case -->|HTTP| Workflow
    Workflow -->|status callback| Case
    Workflow -->|outbox / RabbitMQ| Notification
```

Keep the current browser URLs during the first migration:

| Purpose | Browser API prefix |
|---|---|
| Workflow/DMN/runtime/directory | `/api/services/workflow-platform/api/v1` |
| Cases/request types/calendars | `/api/services/workflow-platform-cases/api/v1` |
| Notification templates/DLQ | `/api/services/workflow-platform-notifications/api/v1` |
| Other Workbench APIs | Existing allow-listed gateway contracts |

Retain route paths such as `/workflow/cases/:id`, `/workflow/processes/:id` and
`/workflow/workflows/:id/versions/:version`, plus legacy client/PIF/Reporting paths.
An edge proxy sends `/api/*` to the backend gateway and serves static frontend assets
for UI routes. Separate repositories can still use the same public origin. In local
development, Vite proxies `/api` to a configured running gateway; the proxy URL is
configuration, not an import of backend code.

Preserve bearer acquisition, server-issued session IDs and current provider behavior.
The gateway validates the caller, strips spoofed identity/internal-credential headers,
derives audit identity and enforces supervisor credentials for recovery/replay. Roles
in navigation do not authorize API operations. Keep existing authorization limitations
explicit; repository separation does not resolve them. Never put M2M, Graph, recovery,
database or SMTP secrets in frontend source or public configuration. Do not expand
direct browser access to the Java APIs, Flowable or RabbitMQ.

## Removing MFE while preserving modular code

1. Keep one `createRoot`, one browser router, one authentication provider hierarchy
   and one shared API client. Features consume context/hooks or ordinary props.
2. Replace manifest fetching, Blob imports and mount/unmount contracts with direct
   local feature imports. Navigation metadata may remain server-owned for labels and
   role filtering, but it must not choose or download executable frontend code.
3. Replace per-module MemoryRouter/path translators with nested routes under the host
   router. Check relative links, query/hash handling, back/forward and exact historical
   version URLs. Do not retain a second standalone Workflow shell inside Workbench.
4. Convert `hostFetch` and mutable `configureWorkflowPlatformRuntime` setup into shared
   authenticated API adapters/context. Preserve error codes, JSON null behavior,
   request bodies, cancellation and download responses; reconcile the existing Axios
   `/api` base with fetch-style paths to avoid double or missing prefixes.
5. Replace Shadow DOM style isolation with feature-scoped CSS/CSS Modules and shared
   tokens. Keep a named `workbench-ui` workspace container and measured workspace
   height where current styles depend on them. Test global resets, bpmn-js/dmn-js
   menus, fonts, overlays, mobile lists and scroll/pagination behavior. Remove shadow
   event adapters only after normal-DOM interaction verification.
6. Keep local route-level lazy imports for large designers/features. All chunks are
   built and released together with the frontend; lazy loading does not introduce
   independent application releases. React's [lazy documentation](https://react.dev/reference/react/lazy)
   supports deferred local imports, and Vite's [production build guidance](https://vite.dev/guide/build.html)
   describes the static application build and deployment caching considerations.
7. After parity is verified, remove manifest generation, remote entry points,
   federation dependencies/configuration, asset proxy discovery and per-feature UI
   images from the target. Keep sandboxed email HTML previews as content isolation.

## Migration sequence and gates

| Step | Work | Completion gate |
|---|---|---|
| 1. Baseline | Confirm checkout/branches; record source commits, pending patches, intended untracked files, routes, auth, service consumers, volumes and config. Separate secrets from transferable files. | Reviewable copy/retain/remove manifest and recoverable source snapshots; no reset of pending work. |
| 2. Backend extraction | Retain Source APIs and move full Workbench gateway plus confirmed standalone APIs, tests and backend deployment resources. Preserve Docker DNS aliases and HTTP contracts. | Backend builds/tests without frontend source; current gateway contract tests pass. |
| 3. Frontend foundation | Establish one app/package/lockfile, compatible dependencies, shell/router/auth/API context and feature-scoped styling. | Login/session/navigation and one representative feature work with existing backend contracts. |
| 4. Feature consolidation | Convert clients/PIF/Reporting and the eight Workflow/Email features in reviewable batches. Preserve all real supported pages and exact version routes. | Feature regression tests and authenticated interaction parity; no remaining executable remote dependency in the target. |
| 5. Deployment separation | Publish one frontend image; backend deploys gateway/services independently. Split image inventories/charts/scripts and replace UI health probes with app/API health. | Clean checkout builds for each repo; deep-link refresh and same-origin API routing verified. |
| 6. Cutover | Exercise full staging stack, switch frontend/edge routing, retain prior images/config and compatible backend releases. | Authenticated browser acceptance, no manifest/mount/remote requests, business data unchanged. |
| 7. Cleanup | Retire old UI services and obsolete composition code after rollback window; update ADR status, ownership/build docs and handoffs. | No supported route or service consumer lost; old source snapshots retained. |

Move gateway before or alongside frontend consolidation because the frontend target
must contain no executable server/API code. Migration branches may temporarily keep
the old MFE application for comparison; the final frontend artifact must not depend
on it. Do not label an intermediate mixed application as the completed target.

Database/schema migration is not inherently required for this packaging change.
Preserve the actual existing volume names, schema ownership, case numbers, published
definitions, pinned versions, process IDs, histories, outbox and notification state.
Do not use `docker compose down -v`, recreate databases, copy live database files or
change Compose project names without explicit volume mappings and a recovery plan.
Relocate server-only credential mounts deliberately; do not duplicate keys into the UI.

## Build, release and verification model

Frontend CI performs deterministic dependency installation, type checking, relevant
UI tests and one production build, then publishes a single immutable frontend image.
Backend CI builds/tests affected deployables independently and publishes their images.
Keep browser API DTOs in the frontend and authoritative HTTP/OpenAPI contracts in the
backend; use versioned schema snapshots/generated types or contract tests, never
filesystem imports of server implementation. Deploy backward-compatible API additions
before a consuming frontend, and retire old contracts only after supported clients
have moved. Releasing a frontend feature requires rebuilding the frontend app, but
does not inherently require a backend rebuild.

Required acceptance evidence before cutover:

- Each repo builds in isolation; no sibling source paths or backend secrets in assets.
- One React root/router; no runtime manifest, remoteEntry, Blob loader, module mount
  or independent UI-origin requests. App-local lazy chunks are allowed.
- Real supported-provider sign-in, token refresh, session handling/logout, unauthorized
  API rejection and supervisor-only recovery/replay checks. Bypass smoke is insufficient.
- All retained routes support direct refresh and back/forward, including historical
  workflow/decision versions and process-instance context. Placeholder registry entries
  remain explicitly placeholders; do not fabricate missing feature implementations.
- Workflow/DMN draft editing, save/validate/publish/read-only inspection, directory
  selection, Call Activities, mappings and explicit pins preserve behavior.
- Cases retain paging, bounded refresh, numbering, payload rendering, task actions,
  status projection and business calendars/import preview/confirmation.
- Templates retain immutable versions and safe previews; Notification DLQ retains
  readable broker timestamps, selected email details and authenticated replay.
- Client/search/export/PIF/Reporting and gateway aggregation/administration retain their
  baseline behavior; verify long downloads, streamed uploads and error envelopes.
- Desktop/tablet/phone scrolling, sticky actions/pagination, keyboard/focus behavior
  and BPMN/DMN overlays are visually and interactively checked without Shadow DOM.
- Rollback uses retained frontend/edge config and API-compatible images without data
  rollback. Retain old hashed assets for supported cached clients during release changes.

This task updates analysis and continuity documents only. No repositories were created,
source moved, dependencies changed, services rebuilt/deployed or databases migrated.
Next implementation action: finalize the source transfer manifest and dependency
compatibility baseline, then perform steps 2 and 3 on isolated migration branches.
