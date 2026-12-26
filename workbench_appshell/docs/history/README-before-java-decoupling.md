# Workbench App Shell

## Process Execution navigation (2026-10-12)

Process Execution is accessed from other modules and is hidden from the sidebar
and its Recent shortcuts. Its registered route and supervisor access remain
available. Navigation respects the registry's showInNavigation setting.

## Cases created-date search (2026-10-12)

Cases supports Created from/Created to alongside text search, including one-day
and open-ended ranges in Singapore time. Filters apply server-side across all
cases and remain active during paging/refresh. Clear resets all filters.
Release the Source Case API update before rebuilding/deploying only mfe-cases;
see [Cases usage and checks](mfe-cases/README.md#created-date-search).

## Cases error messages (2026-10-12)

Cases explains workflow start/processing issues in plain language and directs
users to support with their case number. Case list/detail no longer display raw
diagnostics or retry/recovery controls. Recovery remains in Execution Monitor.
See [Cases behavior and validation](mfe-cases/README.md#user-facing-errors).

## Current local development and deployment checkout (2026-10-12)

Use `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on branch `dev`.
Phase 1/2 Workflow capabilities and the existing Workbench SPA/MFE composition remain unchanged.
Deploy from this root with PowerShell 7: `./deployment/deploy-local.ps1`;
use `-Services backend,frontend` for gateway/SPA changes and select `mfe-cases`
when Cases/shared source changes. The script checks `dev`, builds before cutover
and preserves the `workbench_appshell` project, infrastructure and named volumes.
Ignored local settings and existing LAN TLS material are carried over from
Updated_WorkbenchGateway; tracked environment files remain unchanged. See
[deployment details](deployment/README.md) and [handoff](HANDOFF.md) for verification.

Workbench is a React/Vite application shell with a Node.js/Express API. It provides navigation, authentication, session handling, Flowable workflow access, and independently built UI modules. The Client 360, Regulatory Services, and Master Search modules are **inside this repository**; running `todp-java-framework` is not required.

This README describes the current local implementation. For the current federation contract and production deployment considerations, see [docs/federated-module-integration.md](docs/federated-module-integration.md).

## Workflow and Email frontend composition (2026-10-08)

Workflow and Email now compile into the existing Workbench React SPA with its actual navbar, sidebar, login and effective roles. **One frontend build/deployment includes Workbench + Workflow + Email.** Cases remains a separately built manifest MFE at /workflow/cases. The five existing business MFEs retain their independent builds.

Use frontend/flowable/workflow-platform, frontend/flowable/email-template-editor, mfe-cases and frontend/flowable-shared-components. Install once in frontend/; flowable/ and the shared folder have no package release or separate server. Cases uses the same dependency lockfile/shared source but produces its own mfe-cases/dist artifact. See [folders, commands, gateway setup and deployment](docs/workflow-spa-integration.md), [architecture](docs/architecture.md) and [handoff](HANDOFF.md).

From frontend/ with Node 26.9.x: npm ci, npm test, npm run build. For the independent Cases output also run npm run build:cases and npm run check:cases. The first integration needs a backend rebuild for its new registry/proxies; later Workflow/Email UI changes rebuild only the SPA, while shared changes rebuild affected consumers. Configure the separately deployed Workflow Service, Case API and shared Notification API; the existing Flowable REST example is not their replacement.

The original package-local MFE instructions below apply to the five root business packages. Cases intentionally shares source/dependencies and its Docker context is the repository root. The current checkout was deployed locally on 2026-10-08; see [repeatable deployment and checks](deployment/README.md). The Docker frontend now builds the combined SPA and serves it with nginx. Cases retains a separate image.

## Gateway branch integration and startup

The gateway implementation remains the base of this branch. `backend/src/app.js` mounts the application APIs through `backend/src/gateway/index.js`; `backend/src/server.js` registers the Master Search and PDPA audit export adapters before starting the worker, and handles listening/shutdown. Do not replace this startup with the older monolithic server or reintroduce `services/microserviceGateway.js`.

PDPA and notifications are mounted alongside client/search/export APIs. PIF and Reporting MFEs now use native authenticated APIs in the main backend (`/api/pif` and `/api/reporting/reports`), with no separate service folders, M2M credentials or API containers. Reporting remains synthetic, not live Redshift. Existing cached remotes can still use the legacy `/api/services/pif/pif` and `/api/services/reporting/reports` aliases.

### PIF and Reporting operation

Both remotes follow the same shared-backend boundary as Client 360 and Master Search: their UI packages build independently, and the shell supplies login, roles and an authenticated API client. They do not run their own API servers or depend on a root `services/` directory.

| Feature | MFE API calls (client adds `/api`) | Backend implementation |
| --- | --- | --- |
| PIF submission, verification and history | `/pif`, `/pif/pending`, `/pif/:uniqueId`, `/pif/:uniqueId/history`, `/pif/:uniqueId/verify` | `backend/src/pif/routes.js`, `store.js`, `notifier.js` |
| Reporting catalogue, filters, results and CSV | `/reporting/reports`, `/reporting/reports/:key`, `/reporting/reports/:key/data`, `/reporting/reports/:key/export` | `backend/src/reporting/routes.js`, `catalogue.js`, `query.js`, `csv.js` |

The backend derives identity from the verified login, not caller-supplied identity headers. PIF retains TR/SUP submission and PWM/SUP verification permissions; other users cannot read another user's submissions or history. Reporting retains its existing sample dataset and CSV behaviour. PIF email delivery remains **simulated**, not a live SMTP integration.

PIF's existing `pifdata` volume now mounts in the backend at `/app/pif-data`. `PIF_DATA_FILE` points to its `submissions.json`; direct Node development defaults to ignored `backend/pif-data/submissions.json`. Compose keeps the existing verification/reminder defaults of 24 hours / 60 minutes through `PIF_VERIFICATION_TTL_HOURS` and `PIF_REMINDER_THRESHOLD_MIN`. Never run the old PIF process and the new backend against the same file simultaneously. File storage remains a single-writer prototype, not a multi-replica production store.

For an existing installation, stop the retired PIF/Reporting API containers before starting the rebuilt backend and remotes. Preserve `pifdata`; do not use `down -v`. The initial API move needs a backend rebuild, but later UI-only releases can replace just `mfe-pif` or `mfe-reporting`. Rolling back the API move requires the previous backend image and the old service images/configuration together; stop the new PIF writer before restarting the old one.

For this existing local stack, use the application-only deployment script. It validates the branch, builds before replacement, reuses existing infrastructure/volumes and can remove only obsolete Workbench UI containers. After verifying `deployment/local.env` against `deployment/local.env.example`:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File deployment/deploy-local.ps1 -RemoveObsoleteContainers
docker compose ps
```

Open [http://localhost:5173](http://localhost:5173) and use Entra sign-in. The script requires existing Workbench infrastructure and separately running Source/Notification services; see [prerequisites and ports](deployment/README.md). Workbench PostgreSQL uses host 5436 and search-db uses 5435, avoiding Source 5433 and Notification 5434. You do not need additional `npm run dev` terminals with Compose. Builds use each package's lockfile through `npm ci`; keep lockfiles and manifest-generation scripts versioned. Service health checks and dependency ordering reduce frontend proxy errors during startup. `/health` is backend liveness; `/ready` checks configured gateway upstreams, **not** every database or identity flow. HR/Finance are external examples and are omitted locally unless `MS_HR_BASE_URL` / `MS_FINANCE_BASE_URL` are supplied to Compose.

For validation, run these separately from the repository root after installing dependencies in the relevant packages:

```powershell
cd backend; node --test
cd frontend; node --test test/entraToken.test.js test/groupModules.test.js
cd mfe-reporting; npm test
cd backend; node --test test/pifReporting.integration.test.js test/reportingQuery.test.js
```

The opt-in PostgreSQL tests use `EXPORT_TEST_DATABASE_URL`, `NOTIFICATION_TEST_DATABASE_URL` and `MASTER_SEARCH_STORE_URL` for export, notification and saved-search checks respectively. Use a test database/account with permission to create temporary schemas; tests create synthetic data and clean up only their own fixtures. No live CARS writes are required for startup verification.

**Production caveats:** this Compose setup is local development, not an EKS deployment. The backend suite retains four TODO regressions concerning revoked sessions, logout, sign-out-all and concurrent-session limits. Backend dependency auditing also reports high-severity transitive advisories in the proxy dependency chain; do not apply a breaking `npm audit fix --force` blindly. Resolve/review these before production, use real secrets and private database/artifact storage, disable development auth/role overrides, and configure production TLS/ingress and private service access. The frontend image already serves compiled assets with nginx; `npm run dev` remains available for source development. A real Entra sign-in and live PDPA writes need separately scoped verification.

Several existing `.env` files are already tracked in Git despite ignore rules. This integration does not remove your working configuration or stage it. Review tracked environment files and move secrets to deployment secret storage before publishing/deploying; adding an ignore rule alone does not remove tracked credentials.

## MFE naming convention

Each remote uses the same `mfe-<feature>` name for its folder, npm package and Docker Compose service: `mfe-client360`, `mfe-inhousesystems`, `mfe-mastersearch`, `mfe-pif`, `mfe-reporting` and `mfe-uam`. This convention does not change sidebar labels, module keys, browser/API routes, ports or manifest URLs. Use the new service names in rebuild/log commands; the historical README backup retains its original names.

PIF deployment examples now live in `deploy/rosa/mfe-pif/` and use the matching resource/image names. The example public hostname is deliberately unchanged to preserve its manifest URL. If an external pipeline or cluster already uses the old names, update its source-path filters, buildspec location, ECR repository and resource references together; these external systems are not changed automatically by a repository rename.

## Independent MFE operation

Repository checks use `scripts/test-all.ps1`: frontend `npm test` runs both host and Flowable feature suites, followed by SPA, six business remote (including UAM), and Cases builds and artifact checks. `-WithLocalDatabase` uses Workbench search-db on host port 5435; supply `-LocalDatabaseUrl` for a dedicated test database or another host mapping. Database tests may create fixtures, so use an appropriate test database. The local deployment script includes UAM on port 5179 and checks its manifest when selected.

The six UI packages—`mfe-client360`, `mfe-inhousesystems`, `mfe-mastersearch`, `mfe-pif`, `mfe-reporting` and `mfe-uam`—can be built, tested and deployed separately **within the workbench shell**. They do not have separate logins. The shell owns authentication, navigation, effective roles and the authenticated API client; backend APIs remain shared dependencies.

### Boundaries each MFE follows

- **Own package and build:** each MFE owns its dependencies, lockfile, Docker build context and generated bundle. It must not import source from `frontend/`, `backend/` or a sibling MFE.
- **Explicit integration contract:** `mfe.config.json` declares its identity, base route, contract version and allowed API prefixes. The entry exports `mount`, `unmount` and `contractVersion`; the shell supplies `{ apiClient, roles, pathname, navigate }` as plain props.
- **Local lifecycle:** `src/contracts.js` manages the React root, aborts pending HTTP requests on unmount and prevents stale handlers from navigating after the module is replaced. Aborting a request does not cancel a server-side export or undo an accepted database write.
- **Local failure handling:** `src/MfeBoundary.jsx` catches rendering failures inside the remote root. The shell handles bundle-loading failures with a Retry action. Neither fallback is a general sandbox for all JavaScript failures.
- **Scoped presentation:** use `var(--wb-*)` theme tokens and selectors scoped to the module root; remove module styles when unmounting. Do not leave global styles in `document.head`.
- **Verified artifacts:** builds generate one self-contained, hashed ES bundle and a manifest. The shell verifies bundle integrity, supported contract version and any supplied identity/route metadata before mounting.
- **Server-owned security and data:** UI API-prefix checks prevent accidental coupling, not unauthorized access. Authentication, roles, ownership, SQL and credentials belong in the backend/services.

### Build or release an existing MFE

From the package being changed, for example `mfe-mastersearch/`:

```powershell
npm ci
npm test
npm run build
```

The build runs Vite, generates `dist/manifest.json` and verifies its matching `mount.<hash>.js`. Do not edit those generated files manually. From the repository root, with the existing shell/backend dependencies running:

```powershell
docker compose up -d --build --no-deps mfe-mastersearch
```

A compatible UI-only release needs no shell/backend rebuild. API changes still require the corresponding backend/service deployment. For static hosting, upload the hashed bundle first and replace the manifest last. Keep previous bundles available; rollback restores the previous manifest and bundle, or the previous MFE container image.

The loader caches manifests for up to **60 seconds** and reuses verified bundles. A later mount checks for a new release after that interval; an already open screen is not forcibly replaced. Retry invalidates the manifest cache.

For new registrations, the default registry is `backend/src/config/modules.json`. Deployments can optionally mount a registry read-only and set `MODULES_CONFIG_PATH` to its backend-container path. The backend reads that file per request; Compose does not create this mount automatically. Without the override, registry changes require a backend image rebuild. Reload the shell to retrieve updated registrations.

See [Adding a new MFE, step by step](#adding-a-new-mfe-step-by-step) below and the [detailed integration contract](docs/federated-module-integration.md). Repository-wide checks are available through `powershell -NoProfile -File scripts/test-all.ps1` after installing dependencies in the packages it tests. Optional browser smoke checks use synthetic APIs; see `scripts/test-mfe-browser.mjs`.

## Current features at a glance

| Area | What is available now | Details |
| --- | --- | --- |
| Microsoft Entra ID | MSAL/PKCE sign-in, silent token acquisition, tenant/API scope validation, and Continue sign-in without automatically signing out other Microsoft sites. | [Entra setup](#microsoft-entra-sign-in-local-and-deployed) |
| Roles and sessions | Backend-derived user roles, role-filtered navigation, Redis session control, and an explicitly reversible **local-only** Supervisor override. Graph/group-based RBAC is not implemented. | [Current access-control boundaries](#roles-sidebar-visibility-and-current-boundaries), [Supervisor override](#local-development-supervisor-override--turning-it-onoff) |
| Client 360 | Search/category/sort controls with Reset; tabbed client and account views; assigned-dealer data; linked PDPA compliance records and Create/Edit navigation. | [Client screens](#client-360-list-and-detail-screens), [Compliance actions](#client-360-compliance-actions) |
| Regulatory Services / PDPA | Independent system-selection cards, without step numbers or directional arrows; connected PDPA Accounts List, Create, Edit, Delete, Reports and View History Log. CDB, FATCA, W8BEN, RWS and SIP remain skeleton workspaces. | [Integrated modules](#the-integrated-client-modules), [PDPA operations](#creating-pdpa-consent) |
| Master Search | Criteria/column selection, tooltips, collapsible columns, linked result rows, top-50 preview plus total count, user-specific favourites/history and inline removal confirmations. | [Search interface](#master-search-interface) |
| CSV export | Reusable asynchronous backend service, progress/cancellation, owner-protected downloads, and one-hour completed-file availability; used by Master Search and PDPA Reports. | [Export reuse](#reusing-the-asynchronous-csv-export-service), [PDPA Reports](#pdpa-reports) |
| Notifications | Reusable backend producer API and shell bell with unread count, preview links, view-based read handling, scrolling and Clear all. Updates use 30-second visible-tab polling. | [Notification reuse](#reusing-the-in-app-notification-service) |
| Audit and time | Transactional PDPA audit events, Changed by account names, before/after details, Singapore-time reporting and CARS timestamp markers. | [Audit history](#pdpa-audit-history), [Timezone](#application-timezone) |
| Retrieval performance | Consolidated Client 360 profile query, scoped dropdown/status caches and short-lived PDPA list retention without caching consent write checks. | [Retrieval performance](#client--pdpa-retrieval-performance) |

For first-time setup, start with [Quick start](#quick-start-windows-powershell) and [Entra configuration](#microsoft-entra-sign-in-local-and-deployed). For code changes, see [Project layout](#project-layout), [query maintenance](#redshift-and-query-maintenance), and [rebuilding the affected services](#rebuilding-after-a-change). Existing architecture, module-integration and reusable-service instructions are retained below.

## Client / PDPA retrieval performance

- Client 360 profiles now use one SQL statement for the profile and linked accounts, including account-ID navigation. The first account (ordered by account number/ID) still supplies the same fallback fields. Account details and list eligibility are unchanged.
- Authenticated category/group dropdowns have a **five-minute**, bounded, process-local backend cache, scoped by provider/user/roles. Concurrent identical requests share one load; failed loads are not cached. Successful PDPA Create/Update/Delete invalidates all PDPA dropdown entries in that backend process. No consent records, revisions, write scopes or permission checks are cached.
- Client 360 displays retrieved rows independently of the connectivity indicator. `/api/client-information/source-status` reuses successful checks for **30 seconds**, unsuccessful checks for **5 seconds**; its indicator can therefore briefly lag a connection change. These caches are server-side; HTTP responses remain `no-store`.
- PDPA Accounts List retains filters, pagination and displayed results while switching tabs within the same workspace. Returning within **one minute** reuses that view; returning later reloads it. Search/Reset always requests fresh rows. Successful PDPA writes invalidate the retained list, which reloads on returning to Accounts List. Leaving the workspace clears its local view. Other users' changes become visible through Search/Reset or the next stale-view reload, not through a real-time subscription.
- Cache implementation: `backend/src/services/lookupCache.js`; TTLs/consumers: `backend/src/routes/clientData.routes.js` and `pdpa.routes.js`. List freshness: `mfe-inhousesystems/src/utils/listFreshness.js`. With multiple backend replicas, each has its own cache; a write invalidates only the handling replica, and other replicas expire their dropdown entries within five minutes.

These changes avoid redundant retrieval; uncached client reads now use the local PostgreSQL gold copy, and PDPA reads use the PostgreSQL-owned CARS tables. Consent validation, audit atomicity and UI/API contracts remain unchanged by the source migration.

## Client 360 compliance actions

In **Client 360 → Client profile → Compliance**, the PDPA panel shows **Create** at the top right when a successful lookup finds no linked consents, or **Edit** when linked records exist. When several records appear, choose the account/applicant in the panel before selecting Edit; the selector covers the current page, with Previous/Next for further records. The Edit screen reloads saved account details, consent dates, Yes/No indicators, remark and the current revision. Loading failures do not offer Create as if no records existed. No action is saved until the user explicitly submits the PDPA form.

Create opens `/clients/inhouse-systems/pdpa/create` with the normal account picker. Edit opens `/clients/inhouse-systems/pdpa/edit/account/<accountId>/applicant/<applicantIndex>`; `null` represents a missing applicant index and `0` is a valid index. These paths use the shell's injected `pathname`/`navigate` contract, not shared React context or query-string state. Links contain only selection identifiers, never NRICs or consent values.

Maintenance: `mfe-client360/src/PdpaCompliance.jsx` and both remotes' `src/utils/pdpaNavigation.js`; `mfe-inhousesystems/src/PdpaWorkspace.jsx` loads the Edit form through authenticated, uncached `GET /api/inhouse-systems/pdpa/existing-accounts/by-account/:accountId` (optional `applicantIndex`). Stale links show an error and allow manual account selection. Existing update/family/audit rules remain unchanged. Run `node --test test/pdpaNavigation.test.js` from `backend/` (cross-remote path tests require the full repository) and rebuild `backend`, `mfe-client360` and `mfe-inhousesystems` after changing this integration.

## PDPA Reports

In **Clients → Regulatory Services → PDPA → Reports**, select **Consent Created**, **Consent Updated** or **Consent Deleted**. Set the required **End Date**, and optionally a **Start Date**. Leaving Start Date empty reports only the end date. A range includes both whole dates in **GMT+8**.

Select **Generate Report** to display a preview below the filters: up to **50 audit events**, the **total matching count**, and the same columns used in the CSV. The table has its own scroll area for reviewing wide/long results. This step does not create an export file. The preview and export status stay hidden on initial entry; previous exports are not automatically restored.

After reviewing the preview, select **Download CSV**. The reusable asynchronous export service generates **all matching events**, shows progress, and downloads the completed CSV. It uses the preview's submitted filters and event-time cutoff, so later events do not enter that export. Changing filters or generating another report clears the previous preview/status and requires a new preview before exporting. Filters are disabled during generation/download. You can cancel CSV generation or download the ready file again within its one-hour availability. Changing PDPA tabs does not stop generation while this workspace stays open. Zero matches produces a CSV containing column headers only.

The source is `cars.pdpa_audit_log`, not the current consent/accounts list: one CSV row represents one account/applicant audit event. Reports include action/time/user, audit references, and before/after consent values (Yes/No indicators). Deleted consents remain reportable and no gold join is needed. “Consent Updated” includes overwrites of existing consents during Create, since those audit events have action UPDATE. Changes made before audit tracking was introduced are not reconstructed.

Technical references: `mfe-inhousesystems/src/PdpaReports.jsx`, `backend/src/exports/pdpaAuditReport.js`, and report methods in `backend/src/redshift/pdpaAuditRepository.js`. The adapter is registered in `backend/src/server.js` and uses the existing `/api/exports` API; see [backend/EXPORT_SERVICE.md](backend/EXPORT_SERVICE.md) for the request contract. Rebuild changed services with `docker compose up -d --build --no-deps backend mfe-inhousesystems`.

## Application timezone

All displayed times use **Singapore time (GMT+8 / `Asia/Singapore`)**, regardless of the browser/computer timezone. This covers notifications, saved searches/history, export availability, PIF verification, and PDPA audit/source timestamps. Audit From/To date filters cover Singapore calendar days; PDPA's automatic Consent Updated Date uses the current Singapore date.

Application PostgreSQL job/session/notification timestamps remain UTC for reliable expiry and elapsed-time calculations. **CARS is an exception:** new PDPA consent/audit timestamps store Singapore wall-clock time with `timestamp_timezone = 'Asia/Singapore'`; existing unmarked application UTC records are not rewritten. CARS API timestamps carry their appropriate offset, and mixed records filter/sort by the correct instant. PostgreSQL provisioning uses `backend/sql/pdpa_postgres.sql`; the old `setup-cars-timezone.js` targets Redshift and is not part of the new setup. Birth dates, account open dates, consent dates and trade dates remain calendar dates, without adding eight hours. CSV timestamp Date objects use an explicit `+08:00` offset; Master Search date-only columns remain `YYYY-MM-DD`.

For maintenance, each independently built UI package has `src/utils/dateTime.js`. Keep these helpers aligned when changing display conventions. Backend calendar boundaries and CSV timestamps are in `backend/src/utils/businessTime.js`; PDPA filters are in `pdpaAuditRepository.js` and the Singapore date stamp is in `pdpaRepository.js`. Run `node --test test/businessTime.test.js` from `backend/` to verify the policy across packages (the UI checks require the full repository, not just the backend Docker context).

## Quick start (Windows PowerShell)

Prerequisites: Docker Desktop with the Linux engine running, and free host ports for the services below. Node.js/npm are needed only when running or building packages directly outside Docker.

1. From the `workbench_appshell` directory, create local environment files if they do not exist:

   ```powershell
   Copy-Item backend/.env.example backend/.env
   Copy-Item frontend/.env.example frontend/.env   ```

   Do not overwrite existing `.env` files: they may contain your working local configuration. The examples default to real authentication; configure Entra as described below. To deliberately use the mock local user, set both `VITE_BYPASS_AUTH=true` and `BYPASS_AUTH=true` **on your own machine only**. Runtime client/PDPA connections derive from `MASTER_SEARCH_STORE_URL`, or use explicit `GOLD_DATABASE_URL` / `PDPA_DATABASE_URL`. Redshift's `REDSHIFT_HOST`, `REDSHIFT_PORT`, `REDSHIFT_DATABASE`, `REDSHIFT_USERNAME`, and `REDSHIFT_PASSWORD` are needed only for initial import and gold refresh. Provision fresh database volumes using [Local client data](#local-client-data-gold-and-pdpa) before expecting client screens to work. Never put database credentials in a frontend package or commit them.

2. Start the complete stack:

   ```powershell
   docker compose up -d --build
   docker compose ps
   ```

3. Open [http://localhost:5173](http://localhost:5173). The **Clients** sidebar group contains Client 360, Regulatory Services, and Master Search. To inspect startup errors, use `docker compose logs --tail=100 backend frontend mfe-client360 mfe-inhousesystems mfe-mastersearch`.

4. When finished, run `docker compose down`. This stops the containers without deleting their named data volumes.

| Local URL/port | Service | Purpose |
| --- | --- | --- |
| `http://localhost:5173` | `frontend` | App shell |
| `http://localhost:4000` | `backend` | API and local PostgreSQL client/PDPA access |
| `http://localhost:5174` | `mfe-pif` | PIF remote UI |
| `http://localhost:5175` | `mfe-client360` | Client 360 remote UI |
| `http://localhost:5176` | `mfe-inhousesystems` | Regulatory Services remote UI |
| `http://localhost:5177` | `mfe-mastersearch` | Master Search remote UI |
| `http://localhost:5178` | `mfe-reporting` | Reporting remote UI (sample reports) |
| `http://localhost:5179` | `mfe-uam` | UAM Customer Portal remote UI (UAM backend runs separately on `127.0.0.1:3000`) |
| `http://localhost:8090` | `flowable` | Flowable REST |
| `http://localhost:8180` | `keycloak` | Local identity provider |
| `localhost:5433` | `postgres` | Host mapping for Flowable's internal port `5432` |
| `localhost:5434` | `search-db` | App-owned storage for saved searches, export jobs, and in-app notifications |
| `localhost:6379` | `redis` | Session store |

Host port `5433` belongs to **Flowable's PostgreSQL database**; `5434` belongs to `search-db`, hosting the separate `workbench`, `gold`, `pdpa` and `centralised_address` databases. Containers use `search-db:5432`; host processes use `localhost:5434`. Redshift remains the external import/refresh source (normally port `5439`), not a runtime client-data dependency. If you change a host port, update the direct-development URLs that refer to it.

## Architecture

```text
┌──────────────────────┐  Bearer token + session ID  ┌──────────────────────┐    REST    ┌─────────────┐
│ Frontend app shell   │ ───────────────────────────▶ │ Express backend      │ ─────────▶ │ Flowable    │
│ React / Vite         │ ◀─────────────────────────── │ APIs + module registry│ ◀───────── │ BPMN engine │
│ localhost:5173       │    JSON / module config      │ localhost:4000       │            └──────┬──────┘
└───────┬────────┬─────┘                              └───┬──────┬──────┬───┘                   │
        │        │                                        │      │      │                       │ JDBC
        │ OIDC   │ Fetch manifest + verified bundle      │      │      │                       ▼
        ▼        ▼                                        │      │      │                 ┌─────────────┐
┌──────────────┐ ┌───────────────────────────┐            │      │      │                 │ PostgreSQL  │
│ Entra ID or  │ │ Independent UI modules    │            │      │      │                 │ Flowable DB │
│ Keycloak     │ │ PIF · Client 360          │            │      │      │                 └─────────────┘
└──────────────┘ │ Inhouse · Master Search   │            │      │      │
                 │ + Reporting; 5174–5178    │            │      │      └── Proxy / M2M ──▶ External Workflow / other services
                 └───────────────────────────┘            │      │
                                                          │      └── SQL ─────────▶ Search DB: gold / pdpa / centralised_address
                                                          ├── Sessions ───────────▶ Redis
                                                          └── Saved searches / jobs / notifications ──▶ Search DB (PostgreSQL)

Master Search UI ◀── create / status / download ──▶ /api/exports
                                                     │
                                                     ├── Job state ──▶ Search DB
                                                     └── Worker ─────▶ Local gold / CARS (batched reads)
                                                            │
                                                            └── CSV ──▶ exportdata volume

Completed Master Search export ──▶ Notification service ──▶ Search DB
Frontend bell ◀── /api/notifications (30-second visible-tab polling) ◀── Express backend

Datalake ──▶ AWS Redshift ── operator-run sync ──▶ search-db / gold (read-only copy)
                                                  ▲
search-db / pdpa: CARS consent + audit writes ── read-only postgres_fdw gold links
search-db / workbench: favourites, history, export jobs and notifications (unchanged)
search-db / centralised_address: imported CA account segregation lookup (read-only)
```

The backend's `modules.json` is the source of truth for module labels, sidebar groups, routes, roles, and remote manifest URLs. The frontend loads this registry through `GET /api/modules`; it does not contain separate hard-coded routes for each client module.

Federated UI modules are built and served independently of the shell. When a user opens one, the shell downloads its manifest and bundle, verifies the bundle's integrity, and mounts it in its own React root. The shell supplies the authenticated API client and navigation functions. Database credentials and SQL remain in the backend; the client modules do **not** query Redshift from the browser. This is a **custom manifest-and-ES-module federation mechanism**, not the `@module-federation/vite` plugin. “Standalone module” means independently built and served, not a complete independent application with its own login and navigation.

Flowable uses its own Compose PostgreSQL service. The separate `search-db` server hosts `workbench` for favourites/history/jobs/notifications, `gold` for copied client/account/dealer data, and `pdpa` for locally owned CARS consent/audit records. `pdpa` joins gold using read-only foreign tables on the same server. Redshift supplies initial imports and explicit gold refreshes only; the application no longer writes Redshift. CSVs remain in the backend's `exportdata` volume; notifications contain protected links, not CSVs. Redis stores sessions. PIF and Reporting use native authenticated backend feature APIs; PIF data remains in the existing pifdata volume.

## Project layout

```text
workbench_appshell/
├─ backend/
│  ├─ .env.example                 # Backend/auth, PostgreSQL and upstream sync settings
│  ├─ src/
│  │  ├─ app.js                    # App factory: mounts APIs through the gateway
│  │  ├─ auth/                     # Entra/Keycloak validation, sessions, local role override
│  │  ├─ config/
│  │  │  ├─ modules.json           # Navigation and federated UI registry
│  │  │  └─ microservices.json     # Backend service gateway registry
│  │  ├─ modules/moduleRegistry.js # Loads and role-filters modules
│  │  ├─ data/postgresClient.js    # Restricted gold/pdpa pools, status and snapshots
│  │  ├─ redshift/                 # Historical folder name; repositories now query PG
│  │  │  ├─ redshiftClient.js      # Legacy upstream helper, not runtime client access
│  │  │  ├─ clientDataRepository.js # Client, account and assigned-dealer queries
│  │  │  ├─ masterSearchRepository.js
│  │  │  ├─ pdpaRepository.js      # Consent retrieval and transactional family writes
│  │  │  └─ pdpaAuditRepository.js # Audit events, history and report queries
│  │  ├─ exports/                  # Report adapters, job store, worker, CSV writer
│  │  ├─ gateway/                  # Proxy dispatch, edge security, health, aggregation
│  │  ├─ routes/                   # Auth, modules, workflow, PDPA/data/export/notification APIs
│  │  ├─ services/                 # Shared backend utilities, not standalone servers
│  │  ├─ pif/                      # Native PIF API, JSON store, simulated mail
│  │  ├─ reporting/                # Native Reporting API, catalogue, query and CSV
│  │  ├─ utils/businessTime.js     # Singapore calendar boundaries and timestamp formatting
│  │  ├─ workflow/                 # Flowable REST client
│  │  └─ server.js                 # Listen/shutdown, report registration and worker startup
│  ├─ sql/                         # PostgreSQL import/refresh + DDL; legacy Redshift scripts
│  ├─ test/                        # Node built-in unit and opt-in integration tests
│  ├─ EXPORT_SERVICE.md            # Export API, limits, deployment notes
│  └─ NOTIFICATION_SERVICE.md      # Notification producer/read contracts
├─ frontend/
│  └─ src/
│     ├─ auth/                     # MSAL/Entra, Keycloak, session actions, API client/profile
│     ├─ components/               # Top navigation and sidebar
│     ├─ hooks/                    # Session guard and backend-derived workbench identity
│     ├─ modules/
│     │  ├─ useModules.js          # Retrieves module registry
│     │  ├─ FederatedModule.jsx    # Shell loading/retry and remote lifecycle handoff
│     │  └─ remoteLoader.js        # Manifest/contract checks, integrity and bundle cache
│     ├─ pages/
│     │  ├─ WorkbenchLayout.jsx
│     │  └─ ModulePage.jsx         # Matches URLs to registered modules
│     ├─ utils/dateTime.js         # Singapore-time display helpers
│     └─ theme.css                 # Shared visual tokens
├─ mfe-client360/                  # Client/account tabs, dealers and linked PDPA compliance
├─ mfe-inhousesystems/             # System selector, PDPA CRUD/audit/reports, other skeletons
├─ mfe-mastersearch/               # Search, favourites, history, CSV export UI
├─ mfe-pif/                         # Independently built PIF screen
├─ mfe-reporting/                   # Independently built Reporting screen
├─ keycloak/realm-export.json      # Local development realm
├─ docs/federated-module-integration.md
└─ docker-compose.yml              # Full local stack, ports, exportdata volume
```

Each federated UI directory owns its `package.json`/lockfile, `mfe.config.json`, `src/entry.jsx`, lifecycle helper, error boundary, tests, Vite settings, manifest generation/verification and Docker configuration. Entries export `mount()`, `unmount()` and `contractVersion`. The packages can be built and replaced individually without source imports from the host or siblings.

## The integrated client modules

| Sidebar label | Shell route | UI package | Current data behavior |
| --- | --- | --- | --- |
| Client 360 | `/clients/360` | `mfe-client360/` | Search/category/sort/Reset; tabbed client profiles and account details with dealer information and PDPA compliance actions. |
| Regulatory Services | `/clients/inhouse-systems` | `mfe-inhousesystems/` | Independent system-selection cards; PDPA Accounts List, Create/Edit/Delete, transactional History, report preview and full CSV export use CARS with read-only gold enrichment. Other systems remain skeletons. |
| Master Search | `/clients/master-search` | `mfe-mastersearch/` | Search, user-specific favourites and history, linked results, and asynchronous CSV export. |
| UAM Customer Portal | `/clients/uam` | `mfe-uam/` | The UAM Portal from the UAM repository, signed in with a workbench host token; bulk upload and the other UAM pages talk to the separate UAM backend. |

The current list-query scopes differ: Client 360's `clientDataRepository.js` includes `account_group_code in ('IEQTY', 'CEQTY', 'BDQTY')`; Master Search's `masterSearchRepository.js` includes only `('IEQTY', 'CEQTY')`. **Neither adds an `account_status = 'ACTIVE'` predicate**, even though some Client 360 screen text still says “active IEQTY and CEQTY.” Direct profile/account lookups support all product groups. These are the current SQL rules, not filters inferred from the labels; changing the README does not change the queries. Master Search always returns an internal account ID (`__accountId`) to preserve result-row navigation, whether or not Account ID is selected as a displayed column. Its row link targets `/clients/360/account/<accountId>`, which opens the Client 360 profile by account ID.

### Client 360 list and detail screens

- The list defaults to **All accounts**, an empty search and **Client name** ordering. **Reset**, beside Search, restores those controls and reloads the default view. Search also accepts Enter. Client names open profiles; account names open account details; the final column displays account status rather than a duplicate account link.
- Client profiles have **Overview, Accounts, Compliance, Documents and Activity** tabs. Overview separates identity/contact details; Accounts shows linked accounts and their dealer names/codes. Compliance retrieves PDPA consents and provides the Create/Edit actions described above. Other compliance sources, documents, relationships and activity timelines remain clearly labelled placeholders.
- Account details have **Overview, Controls, Compliance and History** tabs, separating identity/correspondence, operating flags and classification. Overview includes a linked client profile and an **Assigned dealer** section. Account History and future servicing actions remain placeholders.
- Dealer information comes from a left join of `gold.dim_account` and `gold.dim_dealer` on `dealer_code`. Details include the available name/status, contact/address and OIC/ED fields. An absent dealer does not exclude the account. The back link sits above the page title.

### Master Search interface

- **Search** contains criteria, returned columns and Save as favourite. Exact matching uses the complete value; pattern matching supports `*` for many characters and `?` for one. Contextual tooltips explain the controls.
- Returned columns are expandable/collapsible with a selected count. Results follow the selectable column-list order, not checkbox-click order. Wide results scroll inside their own section without expanding the whole page.
- **Run search** shows a spinner and Searching feedback and is disabled while retrieving. The preview contains up to **50 rows**, with the actual total count and a tooltip explaining the limit; a failed count is shown as unavailable rather than as zero.
- The entire result row highlights on hover/focus and links to the Client 360 profile using the hidden account ID. Account ID appears as a column only when selected; omitting it does not break the row link.
- **Favourites** and **History** have their own scrolling lists. Favourite removal is per entry; history clearing affects the user's entire recent list. Both use inline confirmation, not browser popups. Loading a saved setup clears the previous results/export progress display without cancelling an export already running.
- **Export all matches (CSV)** generates all matches for the last successful search, not just the preview. It shows a spinner, disabled generation button, progress and cancellation; see the reusable export section below.

### Where to find things

| What you want to change | File or directory |
| --- | --- |
| Module names, sidebar grouping, roles, routes, manifest URLs | `backend/src/config/modules.json` |
| Read and role-filter module definitions | `backend/src/modules/moduleRegistry.js`, `backend/src/routes/modules.routes.js` |
| Fetch available modules in the shell | `frontend/src/modules/useModules.js` |
| Match a browser URL to a module | `frontend/src/pages/ModulePage.jsx` |
| Load/retry and mount/unmount a remote UI | `frontend/src/modules/FederatedModule.jsx` |
| Validate remote metadata/integrity and cache bundles | `frontend/src/modules/remoteLoader.js` |
| Declare an MFE's identity, route and API scope | Each MFE's `mfe.config.json` |
| MFE lifecycle and local rendering fallback | Each MFE's `src/contracts.js` and `src/MfeBoundary.jsx` |
| Client 360 entry and screens | `mfe-client360/src/entry.jsx`, `Client360.jsx`, `TodpDetails.jsx` |
| Regulatory Services entry and screens | `mfe-inhousesystems/src/entry.jsx`, `InhouseSystems.jsx`, `PdpaWorkspace.jsx` |
| PDPA read API and SQL | `backend/src/routes/pdpa.routes.js`, `backend/src/redshift/pdpaRepository.js` |
| PDPA audit identity/history/report SQL | `backend/src/redshift/pdpaAuditRepository.js`, `backend/src/services/pdpaConsent.js` |
| PDPA report preview and CSV UI | `mfe-inhousesystems/src/PdpaReports.jsx`, `backend/src/exports/pdpaAuditReport.js` |
| Client 360 PDPA panel and Create/Edit links | `mfe-client360/src/PdpaCompliance.jsx`, both remotes' `src/utils/pdpaNavigation.js` |
| Entra browser login, tokens and session recovery | `frontend/src/auth/msalConfig.js`, `entraToken.js`, `sessionActions.js`, `frontend/src/pages/Login.jsx` |
| Entra verification and local Supervisor override | `backend/src/auth/auth.js`, `entraProfiles.js`, `entraAccess.js`, `entraDevRoles.js` |
| Backend-derived shell identity/roles | `backend/src/routes/me.routes.js`, `frontend/src/auth/workbenchProfile.js`, `frontend/src/hooks/useWorkbenchUser.js` |
| Master Search entry and screen | `mfe-mastersearch/src/entry.jsx`, `MasterSearch.jsx` |
| Build settings and verified manifest | Each UI package's `vite.config.js`, `scripts/generate-manifest.mjs`, `scripts/verify-contract.mjs` and `package.json` |
| Static remote hosting and browser CORS/cache headers | Each client UI package's `Dockerfile` and `nginx.conf` |
| Start services and map ports | `docker-compose.yml` |
| PostgreSQL client connections and health checks | `backend/src/data/postgresClient.js` |
| Client 360 SQL and field mapping | `backend/src/redshift/clientDataRepository.js` |
| Master Search SQL and allowed columns | `backend/src/redshift/masterSearchRepository.js` |
| Export API, report adapter, and worker | `backend/src/routes/exports.routes.js`, `backend/src/exports/masterSearchReport.js`, `backend/src/exports/worker.js` |
| Notification publishing and inbox API | `backend/src/services/notificationService.js`, `backend/src/routes/notifications.routes.js`, `backend/NOTIFICATION_SERVICE.md` |
| API endpoints for those repositories | `backend/src/routes/clientData.routes.js`, `masterSearch.routes.js`, mounted in `backend/src/app.js` |
| Example configuration (without real credentials) | `backend/.env.example`, `frontend/.env.example` |

### How the shell reads a standalone module

1. `backend/src/config/modules.json` registers a module with a unique `key`, `path`, `roles`, `type: "federated"`, and a browser-reachable `manifestUrl`. The current client manifests are at ports 5175–5177.
2. `GET /api/modules` reads the registry, filters it for the user's roles, and returns it to the shell. `frontend/src/modules/useModules.js` provides the same list to the navigation and page layout.
3. On a matching URL, `frontend/src/pages/ModulePage.jsx` selects the module. It accepts the module's base path and nested paths such as `/clients/360/account/<id>`.
4. `frontend/src/modules/FederatedModule.jsx` delegates loading to `remoteLoader.js`. The loader validates supported contract metadata and identity/route against registration, downloads the manifest's `mount.<hash>.js`, checks its bytes against `integrity`, then imports through a Blob URL. Verified bundles are reused; manifests expire after 60 seconds. Loading failures show a Retry action without removing shell navigation.
5. The bundle exports `mount(container, props)`, `unmount(container)` and `contractVersion`. The shell supplies `{ apiClient, roles, pathname, navigate }`. The package-local lifecycle helper creates its **own** React root; host React context is not shared. Its local error boundary catches rendering failures. On removal or route changes, unmount disposes the root, aborts pending HTTP and prevents stale navigation.
6. The module calls its scoped, injected `apiClient` using paths relative to `/api` (e.g. `/client-information/clients`) and `navigate` for shell URLs. The shell's Vite proxy sends `/api` traffic to the backend (`backend:4000` in Docker, `localhost:4000` for local Vite). The browser fetches module manifests from `localhost:<remote-port>`; a Docker service name would not work in a browser URL on the host.

Each client package builds a **single, self-contained ES module** that includes its own React/ReactDOM. The build script creates and verifies the hashed `mount` file and contract-versioned `manifest.json`; nginx serves the manifest without caching and the hashed file as immutable, with CORS headers so the shell can read and verify both. Because the loader imports from a Blob URL, do not introduce relative code-split chunks without changing the loader design.

### How these three modules were integrated

The integration followed the same pattern for each screen:

1. The TODP screen functionality was brought into its own top-level React package (`mfe-client360/`, `mfe-inhousesystems/`, or `mfe-mastersearch/`) inside `workbench_appshell`. The old TODP application is not a runtime dependency.
2. Each package gained an `src/entry.jsx` that exports the `mount`/`unmount` contract, plus a Vite library build and manifest generator. The screens use the app shell's `--wb-*` CSS variables and receive shell capabilities as props.
3. The client-data and search APIs were added to the existing Express backend. `backend/src/data/postgresClient.js` now supplies restricted PostgreSQL connections; repository files retain their historical `src/redshift/` paths and map source columns to browser-facing fields. All routes still require authentication. Redshift is only the upstream import/refresh source.
4. The three registry entries were added under the **Clients** group in `backend/src/config/modules.json`: `/clients/360`, `/clients/inhouse-systems`, and `/clients/master-search`. No per-module route or import was added to `frontend/src/App.jsx`; its catch-all route and generic loader handle all three.
5. The packages were given their own Docker services and host ports in `docker-compose.yml`. Their manifests refer to their own independently built bundles.
6. Navigation and data flow were connected: Client 360 uses the client-data API; Master Search uses the search API and retains a hidden account ID for its Client 360 row link. Regulatory Services subsequently gained PDPA retrieval, consent writes and audit/report APIs. Its Reports tab reuses the backend export service rather than implementing another CSV generator. Other inhouse systems remain source-free skeletons. The display name is Regulatory Services; the MFE package (`mfe-inhousesystems`), module key (`inhouse-systems`) and routes remain unchanged.

## UAM Customer Portal (`mfe-uam`)

`mfe-uam` is a thin contract-v1 wrapper. The portal itself, `<uam-customer-portal>`, is built in the UAM repository (`uam-customer-portal/UAM Customer Micro Frontend`) and copied into `mfe-uam/vendor/uam.js`; `vendor/uam.source.json` records the source commit and SHA-384. Do not edit `vendor/uam.js` here — change the UAM repository and sync again.

Sign-in runs through the workbench. On mount the wrapper calls `POST /api/uam/host-token`; the backend checks that the user can see the `uam` module and signs a one-time ES256 host JWT (60 s, `aud: "uam"`, `sub: <provider>:<oid>`, `scope` from `UAM_HOST_TOKEN_SCOPES`). The portal exchanges it at `<UAM_API_BASE_URL>/session` and asks again whenever its UAM session needs renewing. The UAM backend verifies the token with `GET /api/uam/jwks.json` and accepts it only when its host registry lists the issuer, the JWKS URL and the shell origin. Code: `backend/src/uam/hostToken.js`, `backend/src/routes/uam.routes.js`, `mfe-uam/src/portalRoot.js`.

| Variable (`backend/.env`) | Default | Meaning |
| --- | --- | --- |
| `UAM_HOST_ISSUER` | `workbench-local` | `iss`; must equal `issuer` in the UAM host registry |
| `UAM_API_BASE_URL` | `http://127.0.0.1:3000/uam/v1` | Browser-facing UAM API base, returned with each token |
| `UAM_HOST_TOKEN_SCOPES` | `bulk.submit,bulk.read` | Asserted scopes; UAM intersects them with the registry |
| `UAM_HOST_SIGNING_JWK` | empty | Private EC P-256 JWK from a secret store. Empty in development: a new key per process. Empty in production: the route returns 503 |

Run locally (UAM backend from the UAM repository, everything else from here):

1. Start the UAM backend with this repository's registry, for example from `UAM Customer Backend/`: `node --env-file=.env --env-file=<file containing UAM_HOST_REGISTRY_PATH=<absolute path to deploy/uam/hosts.workbench-local.json>> src/main.ts`. Its database and CMP settings stay as documented in the UAM repository.
2. Start the workbench (Compose or direct). The UAM backend must reach `http://127.0.0.1:4000/api/uam/jwks.json`.
3. Open `http://localhost:5173/clients/uam` — `localhost`, not `127.0.0.1`: UAM compares the browser origin exactly.

Update the portal after a UAM release:

```powershell
# In the UAM repository, UAM Customer Micro Frontend/
npm run build
# In workbench_appshell/mfe-uam/
npm run vendor:sync -- "<UAM repo>/UAM Customer Micro Frontend/dist/uam.js"
npm test
npm run build
# From workbench_appshell/
docker compose up -d --build --no-deps mfe-uam
```

Known limits: the portal keeps its own page navigation inside the module (the shell URL stays `/clients/uam`); each mount starts a new UAM session; the portal needs a module area of at least 960 × 560 px and otherwise shows only "Enlarge the window to use UAM"; UAM's own permissions are still the legacy host-scope rules of the running UAM server; a deployed environment needs its own registry file, a real signing key and an HTTPS UAM API base.

## Adding a new MFE, step by step

The following example adds a hypothetical **New Module** at `/clients/new-module`. It illustrates the current implementation; these example files and registrations are not already part of the application.

### 1. Choose its identity and local port

Use these values consistently throughout the example:

| Setting | Example | Where it must agree |
| --- | --- | --- |
| Package/folder/Compose service | `mfe-newmodule` | Package, lockfile, directory and Compose |
| Public module key | `new-module` | MFE configuration and backend registry |
| Base route | `/clients/new-module` | MFE configuration and backend registry |
| Local browser port | `5179` | Vite/preview scripts, Compose host mapping and manifest URL |
| Root CSS class | `.mfe-newmodule` | Entry wrapper and module selectors |

The existing remotes use 5174–5178. Port 5179 is an example not currently assigned in Compose; check that another local process is not using it before choosing it.

### 2. Create the package from an existing structural example

Use `mfe-mastersearch/` as a reference for the build/contract files, not as a feature to duplicate. Create a sibling `mfe-newmodule/` directory with this structure:

```text
mfe-newmodule/
├─ package.json
├─ package-lock.json
├─ mfe.config.json
├─ vite.config.js
├─ Dockerfile
├─ nginx.conf
├─ .dockerignore
├─ src/
│  ├─ entry.jsx
│  ├─ contracts.js
│  ├─ MfeBoundary.jsx
│  └─ NewModule.jsx
├─ scripts/
│  ├─ generate-manifest.mjs
│  └─ verify-contract.mjs
└─ test/
   └─ contract.test.js
```

Reuse the current package-local contract helper, error boundary, build scripts, tests and hosting configuration. Do not copy `node_modules/`, `dist/`, caches, secrets or Master Search feature code. Keep required source/test/build files eligible for version control; the repository has explicit ignore exceptions for remote build scripts.

### 3. Configure the package and its contract

Set `package.json`'s `name` to `mfe-newmodule`. Keep the selected dependency versions and refresh the copied lockfile metadata from that directory:

```powershell
npm install --package-lock-only
```

Review the lockfile changes and include it in version control. Each MFE has its own lockfile; there is no root npm workspace to install it for you.

Set `mfe.config.json`:

```json
{
  "name": "mfe-newmodule",
  "moduleKey": "new-module",
  "basePath": "/clients/new-module",
  "contractVersion": 1,
  "apiPrefixes": ["/client-information"]
}
```

This example permits the existing Client Information API. Replace that prefix with the APIs your feature actually needs. Prefixes are relative to the injected client's `/api` base: use `/client-information`, not `/api/client-information`, a Redshift endpoint or a service hostname. Do not expand permissions by adding unrelated prefixes. A UI-only feature need not make API calls; if it declares an empty prefix list, adapt the copied tests that assume an API prefix exists.

### 4. Implement the screen and entry

Create `src/NewModule.jsx`. A minimal screen can use the shell theme and navigation without accessing host React context:

```jsx
export default function NewModule({ navigate }) {
  return (
    <section style={{ color: "var(--wb-navy, #1a3a5c)" }}>
      <h2>New Module</h2>
      <p>Your module content goes here.</p>
      <button type="button" onClick={() => navigate("/clients/360")}>
        Open Client 360
      </button>
    </section>
  );
}
```

Use the current lifecycle helper in `src/entry.jsx`:

```jsx
import { createRoot } from "react-dom/client";
import NewModule from "./NewModule";
import definition from "../mfe.config.json";
import { createMfeLifecycle, contractVersion as version } from "./contracts";
import MfeBoundary from "./MfeBoundary";

export const contractVersion = version;

const lifecycle = createMfeLifecycle({
  createRoot,
  definition,
  render: props => (
    <div className="mfe-newmodule" data-mfe={definition.moduleKey}
      style={{ minWidth: 0 }}>
      <MfeBoundary><NewModule {...props} /></MfeBoundary>
    </div>
  ),
});

export function mount(container, props = {}) {
  lifecycle.mount(container, props);
}

export function unmount(container) {
  lifecycle.unmount(container);
}
```

The screen can receive `apiClient`, `roles` and `pathname` as needed. Call `apiClient.get("/client-information/source-status")`, for example, to reuse an existing authenticated API. Use `navigate` for cross-module links and `pathname` for nested views; do not import a sibling screen or use the host's router/context.

For module CSS, prefix selectors with `.mfe-newmodule`, give animations unique names and keep styles inside the mounted tree. Follow the scoped style pattern in `mfe-mastersearch/src/entry.jsx`; do not retain its feature-specific selectors.

### 5. Set the build and hosting configuration

In `vite.config.js`, retain the reference library entry (`src/entry.jsx`), bundled React/ReactDOM, production React definition and single self-contained ES output. Relative code-split JavaScript chunks do not work with the shell's Blob-URL importer.

Change Vite's local server/preview port to 5179 and update the package scripts:

```json
{
  "scripts": {
    "dev": "npm run build && vite preview --port 5179 --strictPort",
    "build": "vite build && node scripts/generate-manifest.mjs && node scripts/verify-contract.mjs",
    "preview": "vite preview --port 5179",
    "test": "node --test",
    "test:contract": "node --test test/contract.test.js",
    "test:artifact": "node scripts/verify-contract.mjs"
  }
}
```

This is the scripts section of the existing package, not a replacement for its dependencies or other metadata.

The Master Search reference Dockerfile serves nginx on **container port 80**, separate from the local preview port. Keep `nginx.conf`'s manifest no-cache and hashed-bundle immutable-cache rules. Both files need browser-readable CORS headers. The local reference uses `*`; restrict allowed origins appropriately in production. Keep generated output and installed dependencies out of the Docker build context through `.dockerignore`.

### 6. Add backend functionality only when needed

If the feature uses existing APIs, no new backend route is necessary. Otherwise:

- Add an authenticated router under `backend/src/routes/` and mount it in `backend/src/app.js`, following an existing feature router.
- Keep queries/data access in the backend repository/store or appropriate service, not JSX.
- Apply input validation, role/owner checks and parameterized SQL as appropriate. Sidebar visibility is not an API access check.
- Add the new API prefix to `mfe.config.json` and test it. A separately hosted API service should follow the existing gateway/service pattern rather than being called directly from the browser.

Do not change `server.js` merely to register a normal feature route; it handles listening/shutdown and export-worker startup. For reusable export/notification integration, use the service instructions elsewhere in this README.

### 7. Register the module with the shell

Add an entry inside the `modules` array in `backend/src/config/modules.json`:

```json
{
  "key": "new-module",
  "label": "New Module",
  "abbr": "NM",
  "group": "Clients",
  "order": 13,
  "path": "/clients/new-module",
  "type": "federated",
  "manifestUrl": "http://localhost:5179/manifest.json",
  "roles": ["*"]
}
```

`key` and `path` must match `mfe.config.json`; choose unique values and a suitable sidebar order/group. `roles: ["*"]` makes this example visible to all authenticated roles. Use the intended existing persona keys for restricted features and enforce access on the server.

The manifest URL must be reachable by the **user's browser**. Do not use a Compose-only hostname there. Use the deployed public URL in a deployed environment; no feature-specific import or route needs to be added to `frontend/src/App.jsx`.

If using `MODULES_CONFIG_PATH`, update that mounted registry instead of the default file; see [Independent MFE operation](#independent-mfe-operation).

### 8. Add its Compose service

Under the existing `services:` section in `docker-compose.yml`, add:

```yaml
  mfe-newmodule:
    build: ./mfe-newmodule
    ports:
      - "5179:80"
```

This mapping matches the copied nginx configuration: browser port 5179 → container port 80. No database credentials or separate login configuration belong in this UI service.

### 9. Test and build the package independently

Inside `mfe-newmodule/`:

```powershell
npm ci
npm test
npm run build
npm run test:artifact
```

Confirm that the build produces `dist/manifest.json` and exactly one `mount.<hash>.js`. The checks verify module identity, lifecycle exports, SHA-384 integrity, HTTP scope and local import boundaries. Add feature-specific tests; copied contract tests alone do not validate your new feature's business behaviour.

Include the new package in the repository-wide checks:

- Add `["new-module", "mfe-newmodule"]` to the `remotes` list in `scripts/verify-remotes.mjs`.
- Add `mfe-newmodule` to `$remotes` in `scripts/test-all.ps1`.
- Extend the optional browser smoke harness with appropriate synthetic responses and checks when needed. Do not reuse another feature's fixture blindly.

These lists are explicit, not auto-discovered. After installing dependencies and building the packages involved, run from the repository root:

```powershell
node scripts/verify-remotes.mjs
powershell -NoProfile -File scripts/test-all.ps1
```

### 10. Start it in the shell and verify the user flow

With the existing local stack running, from the repository root:

```powershell
docker compose up -d --build --no-deps backend mfe-newmodule
```

The backend rebuild is needed for the new baked-in registration. If an external registry is already mounted and only its contents changed, rebuild/start just the new MFE instead.

Open [http://localhost:5173](http://localhost:5173), reload the registry view, then select **Clients → New Module**. Check that:

- The manifest URL loads and its metadata matches the registration.
- The expected user role sees the sidebar item.
- The screen, authenticated requests and nested/cross-module links work.
- Leaving/re-entering cleans up the old instance and mounts a fresh one.
- A module-local failure does not remove the shell navigation.

For direct development instead of the Docker remote, run `npm run dev` in its package **while the shell/backend remain running**. Do not run both servers on port 5179. The remote command builds and serves preview; it is not hot reload and its manifest URL is not a standalone login page.

For later compatible UI-only releases, rebuild **only `mfe-newmodule`**. A backend API change requires its own backend/service deployment. See [Build or release an existing MFE](#build-or-release-an-existing-mfe) for update and rollback behaviour.

## Local client data: gold and PDPA

The application databases are on the existing **`search-db` server**, shown as **360-pg-db** in pgAdmin. Refresh pgAdmin's Databases tree to see `gold`, `pdpa` and `centralised_address`; the existing `workbench` database is not renamed or replaced.

| Database | Schema / tables | Ownership |
| --- | --- | --- |
| `workbench` | Existing preference, history, export-job and notification tables | Existing app storage; unchanged |
| `gold` | `gold.dim_account`, `gold.dim_customer`, `gold.dim_dealer` | Operator-refreshed Redshift copy; app role `workbench_gold_reader` has SELECT only |
| `pdpa` | `cars.pdpa_clients`, `cars.pdpa_audit_log` | PostgreSQL owns subsequent consent writes; app role `workbench_pdpa_writer` can mutate consents and append audits |
| `pdpa` | `gold.dim_*` foreign tables | Read-only links to the local `gold` database, not Redshift |
| `centralised_address` | `ca."Account_Segregation_Code_Mapping"`, `ca."Account_Segregation_Type"` | Imported account classifications; app role `workbench_ca_reader` has SELECT only |

This copies the **three gold tables currently consumed by the app**, not every table in the gold layer. Imports preserve all rows/columns of these tables, including closed accounts. Application eligibility filters are unchanged. Existing duplicate PDPA keys are preserved; ambiguous edits/deletions still fail safely rather than choosing a record arbitrarily.

### First-time provisioning / cutover

Configure backend-only Redshift credentials and the existing search-store connection. From the repository root, with Docker running:

```powershell
docker compose up -d search-db
docker compose build backend
docker compose run --rm --no-deps backend npm run data:setup
docker compose run --rm --no-deps backend npm run data:sync:gold

# Stop the old application writer before the final one-time CARS copy.
docker compose stop backend
docker compose run --rm --no-deps backend npm run data:import:pdpa
docker compose run --rm --no-deps backend npm run data:link:gold
docker compose up -d --build backend mfe-client360 mfe-inhousesystems mfe-mastersearch
```

Stop any other writers to the old Redshift CARS tables during cutover too. Check each command succeeds before proceeding. Import streams 5,000-row batches, compares source/target row counts and full-value checksums, then publishes atomically. Failure rolls back unpublished local changes and does not write Redshift. `data:setup` creates databases and restricted roles; `data:import:pdpa` creates PostgreSQL CARS tables using `backend/sql/pdpa_postgres.sql`.

`data:link:gold` configures `postgres_fdw` in the PDPA database. Its default server address is `search-db:5432`, resolved **by PostgreSQL**, so it uses password authentication rather than Docker's trusted loopback rule. For a different server, set `GOLD_FDW_HOST` / `GOLD_FDW_PORT` in the operator environment. Do not disable FDW password requirements or grant gold write access to fix connectivity.

For direct Node development, use `localhost:5434` in `MASTER_SEARCH_STORE_URL` and run the same `npm run data:*` scripts from `backend/`. Empty `GOLD_DATABASE_URL` / `PDPA_DATABASE_URL` derive the host/port/password from that URL, using the restricted role and database names above. Explicit URLs override this local convenience. The local provisioner reuses the existing local password for these roles; production needs separately managed credentials and DBA-managed grants/FDW user mappings. `CLIENT_DATA_ADMIN_URL` optionally supplies the operator provisioning connection.

### Account Segregation Code in Client 360

Account details → **Controls** shows **Account Segregation Code** beside Institutional account. `backend/src/data/accountSegregationRepository.js` looks up the account number using mapping `Clino`, and joins mapping `SubCode` to type `CategoryCode`, displaying e.g. **4 - Clients**. It prefers an exact account-number match, then removes leading zeros for numeric numbers only because the imported mapping omits them. It preserves multiple distinct codes; unknown codes show **Description unavailable**, and no mapping shows a dash. A lookup outage shows **Unavailable** without hiding the rest of the account.

The existing authenticated account-details API adds `accountSegregationCode` and `accountSegregationAvailable`. Lists, consolidated profiles, search/export scope and gold/PDPA data are unchanged. The UI is `mfe-client360/src/TodpDetails.jsx`, with Controls fields in `src/accountControls.js`.

After importing the two CA tables into `centralised_address`, provision their read-only role and account-number index (this does not import or change rows):

```powershell
# From the repository root; build the updated backend image first.
docker compose build backend
docker compose run --rm --no-deps backend npm run data:setup:ca
docker compose up -d --build --no-deps backend mfe-client360
```

For direct development, run `npm run data:setup:ca` from `backend/`. The script uses `CLIENT_DATA_ADMIN_URL` or `MASTER_SEARCH_STORE_URL` for operator access; the tables must already exist. Runtime `CENTRALISED_ADDRESS_DATABASE_URL` overrides the default URL derived from `MASTER_SEARCH_STORE_URL` with database `centralised_address` and role `workbench_ca_reader`. As with gold, local provisioning reuses the operator password **only when creating the role**; production should use a separately managed reader credential and DBA grants. Do not use the operator login for runtime reads. Back up this database alongside the other application databases.

Run `node --test test/accountSegregation.test.js test/clientDataMigration.test.js` from `backend/`; the real-SQL case uses `CLIENT_DATA_TEST_ADMIN_URL` to create/drop its own synthetic database. Run `npm test` and `npm run build` from `mfe-client360/` for UI/contract verification.

### Refreshing gold later

```powershell
# Existing backend image/container, from the repository root:
docker compose exec -T backend npm run data:sync:gold
```

This refreshes gold only; it **never** imports or overwrites CARS. Gold publication keeps live tables and replaces rows transactionally, so readers see a complete old or new copy; Master Search CSV batches hold a repeatable-read snapshot. No backend/MFE rebuild is needed for a data refresh. Existing dropdown caches can retain values for five minutes. Refreshes are manual: no scheduler or incremental replication is configured yet.

PDPA reimport is deliberately refused after its completed-migration marker exists. Do not remove that marker to force a resync: local consent/audit writes would be at risk. Back up the `gold`, `pdpa` and `workbench` databases and preserve `searchdata`; `docker compose down -v` destroys that storage. After any local PDPA writes, rollback cannot simply point the app back to Redshift—those writes must first be reconciled. Old `setup-pdpa-audit.js` / `setup-cars-timezone.js` scripts target Redshift and must not be used for this PostgreSQL setup.

### Connectivity and migration tests

Authenticated `GET /api/client-information/source-status` reports the gold provider/database, last refresh and imported row counts; `GET /api/inhouse-systems/pdpa/source-status` reports the PDPA import status. These supplement `/ready`, which checks gateway upstreams, not client databases. Imported PDPA row counts describe the initial copy, not a live count after consent changes.

```powershell
# From backend/; use a PostgreSQL admin URL supplied privately in your environment.
$env:CLIENT_DATA_TEST_ADMIN_URL = $env:CLIENT_DATA_ADMIN_URL
node --test test/clientDataMigration.test.js test/clientDataPostgres.integration.test.js test/masterSearchExport.test.js
```

The integration test creates and drops its own disposable database. It checks family CRUD, closed-account deletion, audit rollback, GMT+8 and export snapshots using synthetic records only; without `CLIENT_DATA_TEST_ADMIN_URL` it skips. Do not run mutation tests against real client accounts.

## PDPA confirmation notifications

Successful PDPA Create, Edit and Delete actions publish a personal bell notification with the affected consent/account counts. Create confirmations distinguish new records from overwritten consents. Clicking opens **View History Log**, filtered to the exact operation; Reset returns to all history. Only the authenticated user performing the action receives this confirmation.

PDPA CSVs also publish **PDPA report downloaded** after a full successful file transfer—not when Generate Report previews results or while CSV generation is pending. Clicking opens that report's protected download view; the existing one-hour file expiry still applies. Repeated transfers of the same file do not duplicate an existing notification. A server cannot confirm the browser's final disk save. Master Search's existing **CSV export ready** notification is unchanged.

The reusable publisher remains `backend/src/services/notificationService.js`; PDPA-specific payloads are in `backend/src/services/pdpaNotifications.js`. No frontend notification API or new database is needed. Bell polling remains 30 seconds. PDPA notification publication is best-effort: an outage never reverses a committed consent change or makes a successful operation appear to have failed. The existing CARS audit log remains authoritative; clearing notifications does not remove audits. See [Notification service](backend/NOTIFICATION_SERVICE.md) for events, links and tests. Rebuild `backend` and `mfe-inhousesystems` after deploying these changes.

## Redshift and query maintenance

Runtime client queries now use PostgreSQL, configured through `backend/src/data/postgresClient.js` and `backend/.env.example`. Redshift credentials are retained only for `backend/sql/migrate-client-data.js` imports/refreshes; `REDSHIFT_ENABLED` no longer gates runtime client retrieval. A Redshift outage does not prevent reading the already-published local copy, but prevents refreshing it. A missing local database or permission still makes the relevant module unavailable.

Edit `backend/src/redshift/clientDataRepository.js` for Client 360 list, category, profile, account-detail and dealer SQL. Edit `backend/src/redshift/masterSearchRepository.js` for Master Search's selectable columns, criteria, and result SQL. The query builder allows only mapped columns and passes user values as SQL parameters. Both repositories use `gold.dim_account` joined to `gold.dim_customer`; Client 360 additionally joins `gold.dim_dealer` by `dealer_code`. The repositories have separate `ELIGIBLE` constants: changing one does not change the other's account-group scope. If you change source columns or aliases, check the returned field mapping and the corresponding UI component.

PDPA reads live from `pdpa` database's `cars.pdpa_clients` through `backend/src/redshift/pdpaRepository.js` and authenticated `/api/inhouse-systems/pdpa` routes. It joins the local gold foreign tables on `pdpa_clients.clino = dim_account.account_number`, then `dim_customer` for missing display fields. Accounts List is paginated, searchable and filtered by account group code; Client ID links open Client 360. Direct lookups retain all product groups and list eligibility is unchanged. Create's prefix suggestions (minimum three characters) exclude account numbers already in CARS; selection rechecks eligibility and populates disabled Product Group, ID number, account name and client name fields. POST/PUT/DELETE `/api/inhouse-systems/pdpa/consents` retain their existing contracts. The restricted PostgreSQL role has consent SELECT/INSERT/UPDATE/DELETE, audit SELECT/INSERT and read-only gold access. Client 360 Compliance uses `GET /api/inhouse-systems/pdpa/clients/:clientId/consents`, preserving separate applicants. Both screens display `1 = Yes` (green), `0 = No` (red), and a dash for unsupported/missing values. Indicator-label DTO fields are unchanged. Rebuild `backend` after SQL/API edits and the affected remote after UI edits.

PDPA Accounts List and its group/category dropdowns first collect account numbers from CARS, then pass that set to the gold foreign query using a scalar array subquery and `ANY`. This avoids transferring the entire gold account/customer dataset across the database link. Dropdowns no longer retrieve unused customer enrichment. Matching, all search/group/category/client filters and timestamp ordering still happen **before pagination**; do not limit raw CARS rows first. Separate applicants, duplicate gold matches and existing missing-gold behaviour are preserved. Query-plan/regression coverage is in `backend/test/pdpaRetrieval.test.js` and the disposable-database test below. Only the backend needs rebuilding for this SQL change.

After selecting a Create account, the section below Remark lists related accounts matching the selected NRIC/Passport number in gold **or an existing CARS applicant's NRIC**. `GET /api/inhouse-systems/pdpa/available-accounts/:accountId/related-accounts` derives the identity server-side using `dim_customer.id_number` with `dim_account.id_number` as fallback. Matching is exact, case-insensitive and trimmed. Related accounts with any `CLOSED` gold version are excluded; NULL/unknown and other non-closed statuses and all product groups remain eligible. The list has its own scrollbar and 50-account pagination. Loading it does not save anything, but **Create applies the entered consent to the whole eligible family**, creating missing records and overwriting existing same-NRIC consents. The backend resolves the complete family inside the write transaction; it does not use only the displayed page. Changing Clino or clearing the form removes the old list. The primary Create picker still excludes accounts already registered in PDPA.

Create's related-account preview and save-time lookup share `CREATE_FAMILY_CTE` in `backend/src/redshift/pdpaRepository.js`. Indexed customer-ID and account-ID-number fallback queries collect candidate account numbers, combined with matching CARS identities. Materialized scalar arrays then restrict foreign gold enrichment and the all-version CLOSED check to that candidate set. This avoids the full gold transfer caused by correlated CARS checks. Do not replace this with an unrestricted cross-database join, apply pagination before eligibility checks, or remove the different-applicant conflict and 1,000-record safeguards. Regression tests cover preview pagination, duplicate gold versions, CARS-only identity matches, fallback identity, closed versions and safe Create writes in a disposable database. Only `backend` needs rebuilding for this query fix; no MFE or schema change is required.

Edit and Delete share Create's Clino picker and two-column consent form in `mfe-inhousesystems/src/PdpaWorkspace.jsx`. Their suggestions search **only** existing CARS accounts and distinguish applicants; selection reloads the exact account/applicant via `GET /api/inhouse-systems/pdpa/existing-accounts/consent`. Gold is left-joined for display, so a missing gold account does not hide an existing consent. Saved consent values populate the form and identity fields stay disabled. Edit displays related existing consents through the read-only `POST /api/inhouse-systems/pdpa/consents/update-preview`, then applies Update to existing same-NRIC records only. Delete keeps all fields read-only and requires an in-page multi-account confirmation. Changing Clino or using Clear Fields removes the old selection, related list and confirmation. Rebuild `backend` and `mfe-inhousesystems` after changing these flows.

Master Search has Search, Favourites, and History tabs. Favourites store named criteria, returned columns and sorting (up to 25 per user); History keeps the latest 50 **successful** searches and page result counts. Removal/clearing uses inline confirmations, and both lists scroll within their tabs. Ownership comes from the authenticated provider/user ID. These records remain in `search-db`'s `workbench` database and named volume; source results now come from the separate `gold` database. Docker sets `MASTER_SEARCH_STORE_URL`; `.env.example` shows the host URL. Use managed credentials outside local development. Search results still load with a warning if history persistence is unavailable.

### Creating PDPA consent

- Select an account under Create, enter a consent date and choose Yes/No for Phone, Text Message and Fax. Remark is optional (maximum 255 UTF-8 bytes). Consent Updated Date is not shown on Create.
- The UI sends only `accountId`, `consentDate`, `phone`, `textMessage`, `fax` and `remark` to the authenticated `POST /api/inhouse-systems/pdpa/consents`. The date can be ISO `YYYY-MM-DD` or `DD/MM/YYYY`; the backend validates it and stores `DD/MM/YYYY` to match CARS.
- `backend/src/services/pdpaConsent.js` validates the inputs. `backend/src/redshift/pdpaRepository.js` derives Clino and NRIC from gold server-side; it never accepts browser-supplied identity/audit fields and never writes or locks gold.
- One transaction locks **only** `cars.pdpa_clients`, rechecks that the selected account has no consent, and resolves related non-closed gold accounts and existing same-NRIC CARS applicants. It creates missing consents with `applicantindex = 1` and overwrites existing matching applicants' consent fields without changing account number, NRIC or applicant index. Different-NRIC applicants are untouched. If applicant 1 is occupied by a different identity and no matching consent exists, the operation returns 409 instead of guessing a new applicant number. Duplicate keys or an over-broad family are also rejected; at most 1,000 affected records are allowed. Writes/readback and audit inserts use bounded chunks of 100.
- `pdpa_updated_by` uses the authenticated login (50-byte limit); `pdpa_updated_date` uses PostgreSQL `statement_timestamp() AT TIME ZONE 'Asia/Singapore'`, stored as GMT+8 with a timezone marker. New consents have NULL `consent_updateddte`; overwritten consents get the current Singapore date. Yes/No are 1/0. The response retains the selected record plus `batch: { createdRecords, updatedRecords, accountCount }`.
- Creation now needs **INSERT and UPDATE** on CARS, plus audit INSERT, SELECT and transaction-lock access. Missing privileges return 403. An already-registered primary selection returns 409; invalid source identity returns 422. Gold is never written. Any write/readback/audit failure rolls back the whole family; check Accounts List/History before retrying an uncertain network outcome.
- Rebuild `backend` and `mfe-inhousesystems` after changing this create flow. Current migration/CRUD tests are `test/clientDataMigration.test.js` and `test/clientDataPostgres.integration.test.js`; the latter needs a privately supplied test admin connection.

Recommended real-SQL verification uses a **disposable PostgreSQL database with synthetic records only**:

```powershell
# From backend/, after setting CLIENT_DATA_TEST_ADMIN_URL privately:
node --test test/clientDataPostgres.integration.test.js
```

This verifies mixed Create inserts/overwrites, existing-only Edit, same-NRIC Delete, CLOSED exclusion/inclusion, audit rollback, history/report retrieval, GMT+8 and snapshot consistency. The generated fixture database is dropped afterward. Without the opt-in connection it skips; do not use old Redshift live-record probes against unspecified client families.

### Updating PDPA consent

1. Open **Edit**, enter at least three account-number characters in Clino, and select the correct applicant record.
2. Edit Consent Date, Phone, Text Message, Fax and Remark. Consent Date and the three Yes/No choices are required. Review the related existing consents below Remark. Consent Updated Date is read-only and stamped automatically on every updated record.
3. Click **Update**. The button shows a spinner and `Updating…`; the form and workspace navigation are disabled while saving. On success the saved values and revision are refreshed, with a confirmation message. Account number, applicant index, NRIC and gold identity/display fields are never changed by this operation.

The authenticated `PUT /api/inhouse-systems/pdpa/consents` takes `accountNumber`, explicit integer-or-NULL `applicantIndex`, the loaded opaque `revision`, and the five editable fields. Legacy `updatedDate` input is ignored. The backend locks CARS, checks the selected revision, and derives the identity from that **CARS applicant's own NRIC**, not the gold primary customer. It updates the selected consent and existing same-NRIC consents on eligible non-closed gold accounts, including matching additional applicants on the same account. Missing PDPA consents are **never inserted by Edit**. Different-NRIC applicants, related CLOSED accounts and related accounts missing from gold are untouched. Related scope is rechecked when saving; the preview is informative, not a frozen reservation. Duplicate keys or a stale selection return 409. The response includes `batch: { updatedRecords, accountCount }`. Validation is in `pdpaConsent.js`; scope and parameterized SQL are in `pdpaRepository.js`.

`pdpa_updated_by` comes from the authenticated login and `pdpa_updated_date` uses `statement_timestamp() AT TIME ZONE 'Asia/Singapore'` with a Singapore marker. Edit sets `consent_updateddte = TO_CHAR(statement_timestamp() AT TIME ZONE 'Asia/Singapore', 'DD/MM/YYYY')` in the same UPDATE. Consent Date remains `DD/MM/YYYY`; indicators remain 1/0. The PDPA writer needs UPDATE/lock permission on CARS, never gold write permission. Reload the record before retrying an uncertain network outcome.

Run the mocked batch, validation, revision, audit and error tests from `backend/`:

```powershell
node --test test/clientDataMigration.test.js test/clientDataPostgres.integration.test.js test/clientServices.integration.test.js
```

Use the disposable-database command above for real PostgreSQL SQL verification. Rebuild the backend image when its implementation changes.

### Deleting PDPA consent across related accounts

1. Open **Delete**, search Clino and select the correct applicant. The existing consent fields stay read-only.
2. Click **Delete**. This reads the scope without deleting anything, then displays a scrollable in-page confirmation with the account numbers, applicants and total record/account counts. Use **Cancel deletion** to leave the records unchanged.
3. Click **Confirm deletion** only after checking that list. The button shows `Deleting consent…`, and the form/navigation are disabled until the request finishes. Success clears the selection and displays the number of deleted consents/accounts.

The scope includes the selected consent and existing CARS records sharing that applicant's stored `cars.pdpa_clients.nric` (trimmed, case-insensitive), including matching other applicant records on the same account and **related CLOSED accounts**. Deletion ignores account status; all statuses and product groups are eligible. Gold only checks related-account existence, never substitutes a primary customer's identity for a joint applicant, and is never changed. Related accounts missing from gold remain excluded. The explicitly selected consent is included even if its own account is closed or missing from gold. Different-NRIC applicants are preserved. Accounts without a consent have nothing to delete. This CLOSED-account inclusion applies only to Delete; Create/Edit retain their exclusions.

- `POST /api/inhouse-systems/pdpa/consents/deletion-preview` accepts `accountNumber`, explicit integer-or-NULL `applicantIndex`, and the loaded `revision`; it returns the reviewed keys/counts and an opaque `scopeRevision`. It is read-only and does not log the selection in a URL.
- `DELETE /api/inhouse-systems/pdpa/consents` accepts the same selection, `scopeRevision`, and `confirmed: true`. The backend—not the browser—derives all target identities and account keys. Validation is in `backend/src/services/pdpaConsent.js`, SQL in `pdpaRepository.js`, and the confirmation UI in `mfe-inhousesystems/src/PdpaDeleteConsent.jsx`.
- One transaction locks only CARS, rechecks the selected revision and complete reviewed scope, then deletes exact account/applicant keys with an additional NRIC predicate. A changed scope or ambiguous duplicate returns 409 without deleting. Empty identity or a scope exceeding 1,000 consent records is rejected rather than guessing or truncating. Missing DELETE permission returns 403. Unexpected affected-row counts or failures roll back the entire batch. The lock briefly blocks other CARS operations; gold is never locked or written.
- This is **permanent deletion**, not soft deletion. Each deleted consent's prior values remain in `cars.pdpa_audit_log`; the History tab can display them even after the consent/account is removed. An audit entry is not a restore button. A network failure can leave the outcome uncertain: check Accounts List/History and reload before making another request. There is no automatic retry.

Run the disposable PostgreSQL fixture from `backend/`; it verifies family deletion including CLOSED accounts, leaving unrelated identities intact:

```powershell
node --test test/clientDataPostgres.integration.test.js
```

Set `CLIENT_DATA_TEST_ADMIN_URL` privately to enable that test; otherwise it skips. No real consent records are deleted. The old Redshift fixture/live-record probes are not the current verification workflow. Rebuild `backend` and `mfe-inhousesystems` after changing this feature; no host frontend rebuild is needed.

### PDPA audit history

Successful PDPA **Create, Update and Delete** operations append to **`cars.pdpa_audit_log`** in the **same PostgreSQL transaction** as the consent change. Audit failures roll back the whole operation. Rejected/rolled-back requests do not create success events. Gold remains read-only. Imported audit history is preserved; earlier unlogged changes are not invented or backfilled.

Each affected account/applicant has its own event containing:

- A server-generated event UUID and operation UUID. All events in a Create/Edit/Delete batch share the operation UUID and full affected-record count. A Create batch records new consents as CREATE and overwritten existing consents as UPDATE, not as invented new records.
- Action, account number, applicant index and database-generated GMT+8 timestamp with a timezone marker. PostgreSQL sessions stay UTC while CARS writes explicitly use Singapore wall-clock time; no global timezone change is made. Historical unmarked UTC events remain untouched. Screens display both kinds correctly in GMT+8; the automatic Consent Updated Date uses Singapore's calendar date.
- Authenticated provider, stable user subject (`req.user.oid`) and the login account/display name (`req.user.name`). New events store the account name in the existing `actor_username` column, shown as **Changed by** in History and CSV reports; a missing/blank name falls back to the stable subject, not email. The existing column's 50-byte limit is validated without truncation. These values come from verified server-side identity, never browser-supplied actor fields. Historical audit events are not rewritten and may still contain the previous login/email value. Consent records' `pdpa_updated_by` stamping is unchanged. Local bypass records are explicitly labelled as development logins in the UI.
- Versioned before/after snapshots of consent date, updated date, Phone/Text Message/Fax, Remark and the previous/current record update stamps. Create has no before record; Delete has no after record. Update also records a field-level change list, including an empty list when only the audit stamps changed.

Snapshots intentionally exclude NRIC, client/account names, gold enrichment, credentials and session/token data. They still contain account keys and the business Remark, which can itself contain sensitive text: treat the audit table and its backups as restricted data. Console/error logs never print snapshots or bound values.

**View History Log** loads the latest 50 consent events per page, with its own scrollbar, account/user/action/GMT+8-date filters, Reset and Refresh. **Show changes** lazily retrieves before/after details; Yes is green and No is red. Audit references expose the event/operation IDs and stable actor identity for investigation. The To date includes that whole Singapore day: the backend uses Singapore or equivalent UTC midnight boundaries according to each event's storage marker. Reads do not depend on gold or the current consent row, so deleted accounts remain traceable. The authenticated APIs are:

- `POST /api/inhouse-systems/pdpa/audit-history/search` — read-only paginated search. Filter values are in the body, not access-log URLs.
- `GET /api/inhouse-systems/pdpa/audit-history/:auditId` — one event's snapshots and metadata.

Both responses use `Cache-Control: no-store`. History currently follows the PDPA module's existing authenticated-access policy (not per-user history isolation); there is no separate audit-reader role yet. Do not assume it is restricted to administrators merely because a different shell Audit Trail link is role-gated.

#### Audit table setup and deployment

The audit table is now in the PostgreSQL `pdpa` database's CARS schema, imported with existing events. PostgreSQL DDL is `backend/sql/pdpa_postgres.sql`; SQL lives in `backend/src/redshift/pdpaAuditRepository.js`, called transactionally by `pdpaRepository.js`. The UI is `mfe-inhousesystems/src/PdpaHistory.jsx`. The repositories keep their historical folder names.

For a new environment, use the first-time PostgreSQL provisioning/cutover sequence above **before enabling writers**. Do not rerun the one-time PDPA import on an already-migrated database:

```powershell
# Deploy application changes after database provisioning:
docker compose up -d --build --no-deps backend mfe-inhousesystems
```

The operator/DBA owns CARS tables. The runtime role receives **audit SELECT/INSERT only**, consent SELECT/INSERT/UPDATE/DELETE, and read-only gold links. Missing audit permissions fail consent writes rather than disabling logging. The old `pdpa_audit_log.sql` / `setup-pdpa-audit.js` remain legacy Redshift assets and must not be applied as PostgreSQL provisioning.

The application exposes no audit UPDATE/DELETE API, and its restricted role cannot perform those operations. Operator/DBA access can still alter tables; this is not cryptographic/WORM immutability. Agree reader roles, backup/retention and tamper-resistant archival before production. No automatic audit purge is implemented. Direct SQL writes by other tools are **not** captured by the application audit; those writers must participate separately. See [OWASP logging guidance](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html).

#### Audit verification

From `backend/`, use the opt-in disposable-database integration test for actual consent/audit SQL, or `node --test` for all available tests. Supply the test admin connection privately; it creates and removes its own fixture database, not real account records:

```powershell
node --test test/clientDataMigration.test.js test/clientDataPostgres.integration.test.js
```

## Reusing the asynchronous CSV export service

The export service is shared backend functionality, **not a separate UI module**. Each module tells it what data to export; the service handles the background job, CSV creation, progress, and download.

1. **Define the report in the backend.** Add a report file under `backend/src/exports/`, following `masterSearchReport.js`. Specify which request options are allowed, which columns appear in the CSV, and how to retrieve the matching data. Retrieve large datasets in small batches rather than loading everything into memory.
2. **Register the report.** Add its registration to `backend/src/server.js` so the export service recognizes its report name. Master Search registers the name `master-search`; another module needs its own unique name.
3. **Connect the module's Export button.** Send the selected filters and columns to `POST /api/exports` with the registered report name. Send the *search settings*, not the displayed rows or a SQL query. `mfe-mastersearch/src/MasterSearch.jsx` shows the existing button and request.
4. **Show progress and deliver the file.** Use the returned job ID to check `GET /api/exports/:id`. Show its status and rows processed; when it completes, download from `GET /api/exports/:id/download`. The module can also offer a Cancel button using `POST /api/exports/:id/cancel`.
5. **Test and rebuild the affected parts.** Test the new report's filters, columns, and large-result handling. Rebuild `backend` for the new report and the module's UI service for its Export button. The shared CSV writer and job API normally stay unchanged.

Master Search shows up to **50 matching rows** in its results preview and separately counts all matches, displaying that total beside the preview and in its results tooltip. If the count fails, the preview still loads and the total is marked unavailable. CSV export requests **all matching rows**, not just the preview. It submits the last successfully run search definition; the backend reruns that definition in batches. Its progress bar shows rows written against an estimated total, so the percentage and remaining time are estimates. A new search or loading a favourite/history entry hides the previous result set's progress bar, but an unfinished export continues in the background and can still be cancelled. Export jobs use the app-owned `search-db`; CSV files use the `exportdata` volume. Local file storage is not sufficient for a multi-host deployment without shared or private artifact storage. See [backend/EXPORT_SERVICE.md](backend/EXPORT_SERVICE.md) for the full API, limits, tests, and deployment caveats.

## Reusing the in-app notification service

Notifications are shared backend functionality, **not** a federated UI module. Master Search is the first producer: after a CSV export completes, `backend/src/exports/worker.js` publishes a notification for that job's owner. The notification links to `/clients/master-search/exports/<job-id>`, where the same owner check still applies. New completed CSV files are downloadable for **one hour**; clearing the notification does not delete the export job or file.

To notify a user from another module:

1. **Choose the recipient and destination.** Use the recipient's stable identity-provider `provider` and `oid`, not an email address or a user ID supplied by the browser. The notification `source` must match a key in `backend/src/config/modules.json`, and its `targetPath` must stay under that module's registered route. Keep the title and preview short and free of sensitive client details.
2. **Publish after the business action succeeds.** Backend code calls `createNotification()` in `backend/src/services/notificationService.js` with `recipient`, `source`, `eventType`, a stable unique `eventId`, `title`, `preview`, and `targetPath`. The same event sent again to the same recipient is not duplicated. See `backend/src/exports/worker.js` for the working Master Search example. Do not publish directly from browser code.
3. **For a separate trusted service**, call `POST /api/notifications/internal/publish` with the same fields. This endpoint requires a valid service bearer token, the `notifications.publish` app role, and a client ID listed in the `NOTIFICATION_PUBLISHER_CLIENT_IDS` environment setting (shown in `backend/.env.example`); the allowlist is empty by default. Local `BYPASS_AUTH` does **not** bypass this publisher check.

The app shell owns the bell UI in `frontend/src/components/NavBar/NavBar.jsx`. It checks `/api/notifications/summary` every **30 seconds while the tab is visible** and again when the window gains focus. This is polling, **not** a real-time push connection, so a newly generated notification may take up to roughly 30 seconds to appear without a refresh. Opening the bell marks that user's unread notifications viewed and clears the badge; newly viewed rows remain highlighted until the list closes. The dropdown shows five rows before scrolling, loads older notifications 30 at a time, and offers **Clear all** with inline confirmation. Clear all permanently removes only that user's notification records.

`backend/src/routes/notifications.routes.js` exposes the authenticated summary, paginated list, mark-read, and clear endpoints; `backend/src/services/notificationStore.js` stores owner-scoped records in the app-owned `search-db` PostgreSQL database (`NOTIFICATION_STORE_URL`, falling back to `MASTER_SEARCH_STORE_URL`). There is no automatic notification-retention policy or email/browser-push delivery yet. For the exact request contract, security checks, and tests, see [backend/NOTIFICATION_SERVICE.md](backend/NOTIFICATION_SERVICE.md).

## Rebuilding after a change

From `workbench_appshell`, while Compose is running:

| Changed files | What to run |
| --- | --- |
| `backend/` SQL, API, export adapter/worker, `.env`, or `modules.json` | `docker compose up -d --build backend` |
| `mfe-client360/` | `docker compose up -d --build --no-deps mfe-client360` |
| `mfe-inhousesystems/` | `docker compose up -d --build --no-deps mfe-inhousesystems` |
| `mfe-mastersearch/` | `docker compose up -d --build --no-deps mfe-mastersearch` |
| `mfe-pif/` | `docker compose up -d --build --no-deps mfe-pif` |
| `mfe-reporting/` | `docker compose up -d --build --no-deps mfe-reporting` |
| frontend/src/ shell, frontend/flowable/ Workflow/Email or frontend build-time .env | docker compose up -d --build --no-deps frontend |
| mfe-cases/ | docker compose up -d --build --no-deps mfe-cases |
| frontend/flowable-shared-components/ used by both consumers | docker compose up -d --build --no-deps frontend mfe-cases |
| Several parts or first-time setup | `docker compose up -d --build` |

You generally do **not** need to stop the whole stack first: Compose replaces the selected service. Refresh the browser after a rebuild; a previously cached remote manifest may take up to 60 seconds to expire. For logs, run `docker compose logs --tail=100 <service-name>`. For direct package development outside Docker, run `npm ci` in each package you need, then its `npm run dev`; the three client packages' `dev` scripts build and serve their remote bundle rather than offering ordinary Vite hot reload. Keep the backend and shell running as well.

## Authentication and other services

The shell supports Microsoft Entra ID or local Keycloak OIDC. `frontend/.env` selects the login provider; `backend/.env` selects accepted token issuers. Redis backs server-side session limits and revocation; the backend also has an in-memory fallback for local development. Backend service-to-service calls can use OAuth2 client credentials. Flowable supplies workflow REST APIs, and `backend/src/config/microservices.json` configures external Workflow routes and optional HR/Finance examples.

Selecting Entra for user sign-in does **not** remove Keycloak from the local stack: it remains available for local OIDC and configured external M2M routes. PIF and Reporting no longer require M2M clients. All business remotes reuse the shell's identity and API client; there is no separate Microsoft login or database connection inside each module.

The supplied `.env.example` files default to authentication bypass **off**. **Never use `BYPASS_AUTH=true` or `VITE_BYPASS_AUTH=true` in a shared or production environment.** The Compose Keycloak credentials and other examples are for development only. Protect `backend/.env`, rotate any exposed credentials, and use a managed secret store for deployed environments.

Repository warning: `backend/.env` and `frontend/.env` are currently tracked by Git despite the `.env` ignore pattern. Do not commit real credentials. Removing sensitive configuration from tracking/history requires a separate repository cleanup; this integration does not remove existing files or rewrite Git history.

### Microsoft Entra sign-in (local and deployed)

Entra login is owned by the frontend shell; remotes reuse its injected authenticated `apiClient`. This is a browser/MSAL authorization-code flow with PKCE: **no client secret** is needed or stored in the frontend. The supplied `api://2049b968-1864-4ad1-a385-38eb417098d5/UOBKH_SG_PROJECT360_Access` is the **full delegated scope**, not just an Application ID URI.

1. In Entra, register `http://localhost:5173` under the **Single-page application** platform, enable/consent the API scope, and allow the test user to sign in. The current registration issues **v1 access tokens**, so local configuration explicitly accepts both v1 and v2. MSAL still uses the modern v2 authorization-code/PKCE flow: the API registration, not the login endpoint, controls the access-token format. If administrators later set `api.requestedAccessTokenVersion: 2`, v2 tokens already work; remove v1 compatibility after any cached v1 tokens expire. For cloud, add the actual HTTPS SPA redirect URL; deployment to cloud is not needed for local testing.
2. Set these public frontend values in `frontend/.env`:

   ```dotenv
   VITE_AUTH_PROVIDER=entra
   VITE_BYPASS_AUTH=false
   VITE_ENTRA_TENANT_ID=7eadc1e1-1a4d-4f70-9305-931a048687ff
   VITE_ENTRA_CLIENT_ID=2049b968-1864-4ad1-a385-38eb417098d5
   VITE_ENTRA_REDIRECT_URI=http://localhost:5173
   VITE_ENTRA_API_SCOPE=api://2049b968-1864-4ad1-a385-38eb417098d5/UOBKH_SG_PROJECT360_Access
   ```

3. Set these backend values in `backend/.env`, retaining existing database and internal M2M configuration:

   ```dotenv
   BYPASS_AUTH=false
   AUTH_PROVIDERS=entra
   ENTRA_TENANT_ID=7eadc1e1-1a4d-4f70-9305-931a048687ff
   ENTRA_API_AUDIENCE=2049b968-1864-4ad1-a385-38eb417098d5
   ENTRA_ISSUER=https://login.microsoftonline.com/7eadc1e1-1a4d-4f70-9305-931a048687ff/v2.0
   ENTRA_API_SCOPE=api://2049b968-1864-4ad1-a385-38eb417098d5/UOBKH_SG_PROJECT360_Access
   ENTRA_ALLOWED_CLIENT_IDS=2049b968-1864-4ad1-a385-38eb417098d5
   ENTRA_API_TOKEN_VERSIONS=1.0,2.0
   ENTRA_API_V1_AUDIENCE=api://2049b968-1864-4ad1-a385-38eb417098d5
   ```

   The v2 audience is the **API registration GUID**, not its `api://...` URI. V1 additionally permits the explicitly configured API resource URI (without the scope suffix), uses the exact `https://sts.windows.net/<tenant>/` issuer, and fetches the tenant's v1 signing keys. Both formats retain signature/expiry/audience checks; version and `tid` must agree with the selected issuer profile. The current setup uses one registration for SPA/API; with separate registrations use the SPA GUID in `VITE_ENTRA_CLIENT_ID`/`ENTRA_ALLOWED_CLIENT_IDS`, and the API GUID in `ENTRA_API_AUDIENCE` and its exposed scope. The backend requires the exact scope name in the verified token's `scp` claim and the SPA client in `azp` (v2) or `appid` (v1); it does not accept ID tokens, Graph tokens, or app-only tokens for user routes. V1 is disabled by default in `.env.example`; enabling it also requires `ENTRA_API_V1_AUDIENCE`. App-only notification publishing retains its separate role/allowlist checks.

4. From the repository root, rebuild/recreate only the changed shell and backend, retaining the other running services:

   ```powershell
   docker compose up -d --build --no-deps frontend backend
   ```

   For direct development, restart `npm run dev` in both `frontend/` and `backend/`. Keep the remote UI services running. Open `http://localhost:5173`, select **Sign in with Microsoft Entra ID**, and complete your organisation's login/MFA. The shell requests the workbench scope at sign-in, processes the redirect before loading modules, and silently refreshes access tokens. If Microsoft requires interaction again, or a workbench session is idle/rejected, the shell presents a **Continue sign-in** button rather than opening popups or invoking Microsoft logout. This preserves your Microsoft SSO sessions on other sites. Only explicitly selecting **Sign out** revokes the current server session and uses MSAL's Microsoft sign-out flow; that explicit action may affect shared SSO.

5. Verify the signed-in name and Client 360/Master Search/PDPA retrieval. Unauthenticated API requests should return `401`; valid tokens missing the scope or from unapproved clients return `403`. Missing backend scope/client configuration returns `503`. A token-version/issuer/audience mismatch returns `401`—do not fix it by disabling validation. Redirect/consent/assignment errors are displayed without raw token data. Existing role-gated modules stay role-gated; normal Entra authentication does not assign Supervisor. The optional local-development override below can explicitly grant it.

#### Roles, sidebar visibility and current boundaries

- The backend takes roles from the verified access token, applies the optional local override below, and exposes effective identity/roles through **`GET /api/me`**. The Entra shell uses this profile for the top-bar role display and remote props, rather than relying on ID-token roles. A failed profile load displays an error/Retry instead of falling back to elevated permissions.
- **`GET /api/modules`** filters `backend/src/config/modules.json` using the same effective roles. Missing sidebar entries after Entra login are generally role-filtered, not deleted modules. `roles: ["*"]` entries remain available to all authenticated users; role-gated entries require the matching persona value. Registry comparisons are case-insensitive, but do not translate labels: `Supervisor` is not an alias for `sup`. Existing persona keys are `ta`, `fin`, `cus`, `sup`, `tr` and `pwm`.
- Without assigned roles or the development override, a valid Entra sign-in does not automatically grant `sup`. Configure matching Entra app-role values/assignments to use the existing token-role mechanism. A generic User label is not a grant of Supervisor access.
- Backend `requireRole()` checks exist for selected routes, but most Client 360, Master Search and PDPA endpoints currently require authentication without separate per-action role restrictions. Sidebar filtering is **not** a substitute for API authorization. PDPA audit history is shared with users who have the module's current authenticated access; saved searches, notifications and exports instead have per-user ownership checks.
- **Microsoft Graph group retrieval, group-to-permission mapping and granular source-controlled RBAC remain discussed enhancements, not implemented features.** No Graph permission or client secret is needed for the current browser sign-in alone.

New PDPA audit events use the verified user's **account/display name** for `actor_username` / **Changed by**, not their email. Stable provider/user ID is retained for attribution; a missing name falls back to that stable ID. Historical events and consent records' `pdpa_updated_by` stamping are unchanged. See [PDPA audit history](#pdpa-audit-history) for the field limits and transaction behaviour.

#### Local-development Supervisor override — turning it on/off

The current local `backend/.env` enables this requested override:

```dotenv
NODE_ENV=development
ENTRA_DEV_DEFAULT_ROLE=sup
```

Every **successfully validated Entra user of this backend** receives effective `sup` permissions, including access to role-gated modules and protected Supervisor operations. This is not merely a sidebar display setting. Authentication, tenant/audience/signature/expiry, delegated scope and client checks still run. Original Entra claims, stable user ownership, Keycloak roles and app-only notification publisher permissions are unchanged.

To return to Entra-assigned roles, edit **`backend/.env`** and clear the value (or remove the line):

```dotenv
ENTRA_DEV_DEFAULT_ROLE=
```

From `workbench_appshell/`, recreate only the backend to pick up the environment change:

```powershell
docker compose up -d --no-deps --force-recreate backend
```

If running directly, stop the backend with Ctrl+C and restart `npm run dev` inside `backend/`. Then refresh the browser. No frontend rebuild or Microsoft SSO sign-out is needed when switching this setting. Permissions are recomputed from verified claims on each request, so an old server session carrying `sup` does not retain Supervisor authorization after the override is disabled.

Implementation: `backend/src/auth/entraDevRoles.js` validates the flag; `backend/src/auth/auth.js` adds the role **after** delegated-user access validation, never in the reusable `verifyToken()` used by app-only publishers. The shell fetches effective roles through the existing authenticated `GET /api/me` endpoint via `frontend/src/auth/workbenchProfile.js` and `frontend/src/hooks/useWorkbenchUser.js`; `frontend/src/pages/WorkbenchLayout.jsx` gives these same roles to the account label and remote modules. A failed profile load does not fall back to elevated UI permissions.

The template `backend/.env.example` leaves the override empty. `backend/.dockerignore` excludes actual `.env` files from the backend image; Compose still injects the local settings through `env_file`. Only `sup` or an empty value is supported. If enabled without **exactly** `NODE_ENV=development`, the backend refuses startup. Before shared/cloud deployment, clear this flag and set `NODE_ENV=production`; do not expose a backend marked development with this override to other users. The environment check cannot detect that a development instance has been deployed or exposed publicly.

Authentication uses Entra's stable user ID for per-user saved searches, history, exports, notifications and PDPA audit actors. Old mock-user records remain in their separate ownership scope; signing in does not migrate or expose them. Gold remains read-only, while CARS writes now belong to PostgreSQL. Do not reuse the previously shared secret; rotate it through the administrators even though this SPA integration does not use it.

Regression commands (synthetic users/keys only, no live account or data writes):

```powershell
cd backend
node --test test/entraAuth.test.js test/workflowAndAuth.test.js test/notifications.test.js test/moduleRegistry.test.js
```

```powershell
cd frontend
node --test test/entraToken.test.js test/groupModules.test.js
npm run build
```

These tests verify v1/v2 signed-token rejection/acceptance, delegated scope/client boundaries, development-only Supervisor configuration and reversal, app-only publishing compatibility, backend-derived UI roles, silent token acquisition, preservation of Microsoft SSO on workbench expiry/rejection, interaction handling and sanitized errors. They do not prove a real user's consent/MFA/Conditional Access; complete one interactive browser sign-in to verify the tenant registration end to end. Authentication source: `frontend/src/auth/msalConfig.js`, `entraToken.js`, `sessionActions.js`, `workbenchProfile.js`, `apiClient.js`, `frontend/src/main.jsx`, `pages/Login.jsx`, and `backend/src/auth/{auth.js,entraAccess.js,entraDevRoles.js,entraProfiles.js,providers.js}`.

## Common startup checks

- If Docker says `//./pipe/dockerDesktopLinuxEngine` does not exist, check that Docker Desktop has started and its Linux engine is running. The Compose `version` warning is unrelated to that connection failure.
- If port `5432` is already in use, note that this Compose file maps Flowable PostgreSQL to host port `5433`; check for another stack or a different Compose file before changing anything. Containers still reach it internally at `postgres:5432`.
- If the frontend reports an `/api/modules` proxy error, check `docker compose ps` and backend logs. Inside Docker the frontend proxy target is `http://backend:4000`, not `localhost:4000`.
- If a module appears in the sidebar but will not load, open its `manifestUrl`, check that the hashed bundle is present, and inspect browser console/network errors for CORS or integrity failures. Confirm its Compose service is running.
- If a client module renders but shows no data, check backend logs, local database URLs/grants, and `/api/client-information/source-status` or `/api/inhouse-systems/pdpa/source-status`. Fresh volumes require explicit gold/PDPA provisioning. Redshift network access matters for import/refresh, not reads of an existing local copy.

Additional references: [PIF UI README](mfe-pif/README.md), [Reporting MFE README](mfe-reporting/README.md), and [federated module integration guide](docs/federated-module-integration.md).

## Docker testing status (2026-10-08)

Built and deployed ten application images from this dirty working tree on `feature/workbench_gateway`. Removed twelve obsolete UI containers after successful startup probes. The fifteen Workbench containers and seven separately owned Source/Notification containers are running. Existing databases, volumes, Keycloak users and all twelve infrastructure/Source/Notification container IDs were retained. Tracked `.env` files were not changed; Entra remains configured and authentication bypass is false.

Verified compiled SPA/deep links and 39 referenced assets, all six remote JS/CSS integrity manifests, gateway `/health` and `/ready` (five reachable upstreams), direct read-only Workflow/Case/Notification API requests, and unauthenticated gateway API rejection. The isolated backend-image suite passed: 228 tests, 219 passed, five skipped and four existing TODOs, zero unexpected failures. Two extra skips reflect repository-wide naming checks absent from a backend-only image.

PIF and Reporting no longer require dedicated Keycloak M2M clients: the main backend authenticates the user directly. Retired realm clients can remain unused; this change does not reset Keycloak or its users. Existing auth TODOs and live external Workflow/UAM integration still require their own verification.

## Signed-in actor attribution (2026-10-08)

Workflow, Email Templates and Cases now use a stable actor ID derived by the gateway from the verified signed-in user (`entra-<tid>-<oid>` for Entra). Feature clients no longer send fixed actors. Existing history displays resolve the user's name when available and otherwise show the stored ID. Historical defaults remain unchanged. This release requires the gateway, SPA and Cases artifacts; no Source Java or shared Notification Service code/deployment change is required. See [actor rules, deployment and acceptance](docs/workflow-spa-integration.md#signed-in-actor-attribution-2026-10-08) and [ADR-002](docs/decisions/ADR-002-verified-workflow-actor.md).

## Case interaction alerts (2026-10-08)

The shared Workbench bell now supports durable case task alerts and authenticated
SSE. Notify the assigned user; when unassigned notify all enabled mapped Entra
candidate-group members. Configure the server-only publisher key and directory
membership permissions; see [setup, delivery and limits](docs/case-interaction-notifications.md)
and [ADR-003](docs/decisions/ADR-003-case-interaction-inbox-sse.md). This feature
extends Source Workflow Service with V12 and changes the gateway/SPA; Case API,
Cases MFE and shared Notification Service remain unchanged.


## LAN sharing (2026-10-08)

Opt-in HTTPS sharing is available at https://10.160.102.6:5443 while localhost:5173 remains available. See [LAN setup, required Entra redirect, client certificate trust and firewall](deployment/LAN-ACCESS.md). Use PowerShell 7 for the LAN deployment; deployment/local.env and tracked application .env files remain unchanged.

## Workflow Incidents (2026-10-12)

Administration's former Notification DLQ entry is now **Workflow Incidents** at
`/workflow/dead-letters`. It defaults to all recorded Workflow Service incidents,
including resolved failures, with server paging and status/category/severity
filters. View details and history reads the authoritative incident/event APIs.
Recovery links use existing task execution, Execution Monitor or Notification
recovery screens; the list itself performs no retry. Notification DLQ remains
available at `/workflow/dead-letters/notifications`. See
[the module guide](docs/workflow-incidents.md) for scope and deployment.
