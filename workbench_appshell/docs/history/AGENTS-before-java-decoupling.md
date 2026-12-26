# Agent guide — `workbench_appshell`

## Linked-only module navigation (2026-10-12)

The sidebar and Recent shortcuts must exclude modules with showInNavigation:
false, including Process Execution. Keep those entries in the role-filtered
registry and ModulePage route matching so authorised links from other modules
continue working. Do not filter useModules data or remove routes to hide a
navigation entry. Sidebar-only code changes need the frontend release.

## Cases created-date search (2026-10-12)

Send optional ISO createdFrom/createdTo to the paged Case API; dates include the
full Singapore day. Preserve filters during paging/refresh and reset page zero
on Search, Clear and page-size changes. Clear resets text and both dates.
Do not filter only loaded rows. Display case list creation timestamps in Singapore
time consistently with the filter. Deploy Case API before Cases; no gateway or
Workflow/Notification rebuild is required. See mfe-cases/README.md.

## Cases error presentation (2026-10-12)

Keep Cases messages polite, concise and focused on the action/business impact.
Never render raw lastError or exception messages in Cases, including embedded
task/assignee/directory controls. Use case state to distinguish pending/failed
starts from processing errors; never infer a cause from diagnostic text or claim
that support was notified. Cases has no retry or recovery controls/shortcuts;
supervisor recovery remains in Execution Monitor. Preserve backend diagnostics
and recovery APIs. For uncertain submissions/actions, ask users to check the case
list/status before another mutation. See mfe-cases/README.md.

## Current local deployment checkout (2026-10-12)

Use `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on `dev` for
local development and Docker deployment. `deployment/deploy-local.ps1` and
`deployment/setup-lan.ps1` require `dev`; use PowerShell 7 for LAN deployments.
Retain the existing `workbench_appshell` project, named volumes, server-only
credential mounts and ignored LAN TLS/settings. Deploy only selected application
services; do not recreate infrastructure or separately owned Source/Notification
services. The ten previously hosted Workbench applications were moved to DEV;
UAM was not running and was not introduced by this cutover. Existing script
defaults still include UAM, so use `-Services` for scoped deployments.
Workflow/Email remain in the SPA, Cases remains independent, and Phase 1/2
service ownership is unchanged. Preserve all accurate historical rules below.

Read this file before changing code. Treat source and package/configuration files as authoritative when documentation disagrees. Keep changes inside this repository; `todp-java-framework` is not a runtime dependency.

## Repository overview

This is a JavaScript workbench: Express API/gateway (`backend/`), React/Vite host (`frontend/`), six independently built remotes (five React packages plus the `mfe-uam` wrapper around the prebuilt UAM Portal), and native PIF/Reporting APIs inside the backend. The host owns sign-in, navigation, routing and Axios. The backend mediates Flowable, proxies, local PostgreSQL client/PDPA queries, saved searches, asynchronous CSVs and notifications. `search-db` hosts `workbench` (preferences/jobs/notifications), `gold` (read-only Redshift copy), and `pdpa` (CARS consent/audit write owner); Flowable has its own PostgreSQL service. Redshift is only an operator-run import/gold-refresh source. Export jobs use a PG queue/backend worker, not a broker. Reporting is synthetic.

## Repository structure

```text
backend/src/{app.js,server.js,gateway/,auth/,routes/,redshift/,services/,workflow/,modules/,config/}
backend/test/                 Node built-in unit, route and opt-in DB tests
backend/src/data/             Restricted gold/pdpa pools, status and export snapshots
backend/sql/                  Explicit import/refresh/provisioning; legacy Redshift assets
backend/src/exports/          Async CSV job store, worker, registry, report adapters
frontend/src/{App.jsx,pages/,modules/,auth/,components/,hooks/,theme.css}
mfe-cases/                    Cases MFE, frontend-owned dependencies/shared source
mfe-client360/                Client list, profile, account details remote
mfe-inhousesystems/           Connected PDPA CRUD/history/reports; other system skeletons
mfe-mastersearch/             Search, favourites, history remote
mfe-pif/                       PIF remote UI
mfe-reporting/                 Reporting remote UI and query-builder tests
mfe-uam/                       Contract-v1 wrapper around the vendored UAM Portal bundle
backend/src/pif/             Native authenticated PIF routes and JSON-file store
backend/src/reporting/       Native authenticated report catalogue/query/CSV; synthetic data
keycloak/                     Local realm import
docs/                         Federated-module integration guide
deploy/rosa/                  PIF deployment and example backend ConfigMap
deployment/                  Safe local application deployment/credential-mount override
docker-compose.yml            Local runtime, networks, ports, volumes
```

Each of the original five root MFE packages has its **own** `package.json` and lockfile. Workflow/Email and the new Cases MFE instead share the root frontend dependency installation; see the explicit composition rules below. There is no root `package.json` or npm workspace; the root `package-lock.json` has no runnable scripts. `README.md`, `docs/federated-module-integration.md`, `mfe-pif/README.md`, and `services/pif-service/README.md` provide deeper context.

MFE folder, npm package and Compose service names must agree: use `mfe-<feature>` (current features: client360, inhousesystems, mastersearch, pif, reporting, uam). Keep public module keys/routes/manifest URLs independent of these package names. See `backend/test/mfeNaming.test.js`; it skips in a backend-only Docker context.

## Architecture and boundaries

- `backend/src/server.js` handles process startup/shutdown and registers both export adapters before the worker starts. `app.js` creates the app through `gateway/index.js` and mounts auth/me/modules/workflow/client-information/master-search/exports/notifications and `/api/inhouse-systems/pdpa`. The gateway registers service proxies **before** `express.json()` to preserve request streams; keep this ordering and the app factory separate from process startup. The obsolete `services/microserviceGateway.js` is not present in this branch.
- `backend/src/config/modules.json` is a **flat**, role-filtered navigation registry. `backend/src/modules/moduleRegistry.js` serves it via `/api/modules`; `frontend/src/modules/useModules.js` supplies both navigation and page routing. Most `internal`/`workflow`/`microservice` registry entries still render a generic placeholder; a registry entry is not proof of a completed screen.
- `frontend/src/App.jsx` has a catch-all module route. `pages/ModulePage.jsx` matches the longest registered path; `modules/FederatedModule.jsx` fetches a remote's `manifest.json`, checks the hashed bundle against its integrity value, imports it, and calls `mount()`/`unmount()`. This is a custom manifest/ES-module loader, **not** the `@module-federation/vite` plugin.
- Remote entries export contract v1 and use package-local `src/contracts.js`/`src/MfeBoundary.jsx` for lifecycle/rendering isolation. `mfe.config.json` declares identity, route and allowed API prefixes. Props remain `{ apiClient, roles, pathname, navigate }`; do not import host context/router or sibling source. Prefix scoping is not authorization. Unmount aborts HTTP, not server jobs. Scope styles to the MFE root and remove them on unmount; use host CSS variables, not host source.
- `frontend/src/modules/remoteLoader.js` verifies version/identity/hash and caches immutable bundles; manifests expire after 60 seconds. Legacy manifests remain v1-compatible. `MODULES_CONFIG_PATH` optionally selects a mounted registry read on each backend request; deployments must arrange the mount themselves. The default registry remains unchanged.
- The browser never opens a database connection. `backend/src/data/postgresClient.js` supplies restricted `gold` / `pdpa` pools. Repositories retain historical `src/redshift/` paths but now run PostgreSQL SQL. The PDPA database's gold tables are read-only `postgres_fdw` links to the separate local gold database. Keep consent/audit writes in one PDPA transaction; never write gold or query Redshift from runtime client routes/adapters. Master Search retains SQL column allowlists and bound values. Preferences/history/jobs/notifications stay in the unchanged `workbench` database with authenticated `provider:oid` ownership.
- Workflow routes delegate to `workflow/flowableClient.js`. `gateway/dispatcher.js` and `gateway/routeRegistry.js` handle configured service proxies, OAuth2 M2M tokens and forwarded identity. Preserve spoofed-header stripping, delegated user auth, configured role checks, timeouts, circuit breaking, correlation IDs and structured gateway errors/logs. Native PIF/Reporting use requireAuth and verified req.user; they do not use M2M or browser identity headers. HR/Finance are optional external examples, not bundled services.
- `backend/src/exports/` runs owner-scoped CSV jobs from PostgreSQL and writes bounded files to `backend/export-data/` (a Compose volume). Master Search and PDPA audit reports register separate adapters; see `backend/EXPORT_SERVICE.md`. The export API accepts validated parameters, not SQL or browser result sets. Master Search completion publishes a persisted notification through `services/notificationService.js`; reads/clears are scoped by authenticated provider/oid.
- `/api/uam` signs one-time ES256 host tokens for `<uam-customer-portal>` (`uam/hostToken.js`, `routes/uam.routes.js`) and publishes their JWKS without authentication; the UAM backend is a separate service that trusts this issuer through `deploy/uam/hosts.workbench-local.json`. `mfe-uam/vendor/uam.js` is copied from the UAM repository with `npm run vendor:sync`; never edit it here.

## Verified development commands

From `workbench_appshell/`, after creating required local `.env` files from the corresponding `.env.example` files (see `README.md`):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File deployment/deploy-local.ps1
docker compose ps
docker compose logs --tail=100 backend frontend mfe-mastersearch
```

For direct package development, run `npm ci` **inside each package** whose dependencies you need. Each line below starts from the repository root and should be run in its own terminal when starting a long-running server. Verified scripts:

```powershell
cd backend; npm ci; npm run dev          # Express via nodemon
cd frontend; npm ci; npm run dev         # Vite host
cd mfe-mastersearch; npm ci; npm run dev # build, then Vite preview
```

`mfe-client360/`, `mfe-inhousesystems/`, `mfe-pif/` and `mfe-reporting/` have the same remote `dev` pattern on their own ports; `npm run build` runs Vite, manifest generation and `scripts/verify-contract.mjs`. `frontend/` has build/preview; backend has start/dev but no compilation step. Rebuild changed Compose services, e.g. `docker compose up -d --build backend mfe-mastersearch`; add `--wait --wait-timeout 120` to wait for startup. Remote dev is build-and-preview, not ordinary hot reload.

```powershell
cd frontend; npm run build
cd mfe-mastersearch; npm run build # same build script in the other remotes
```

```powershell
cd backend
node --test
node --test test/masterSearchPreferences.test.js
```

DB tests use `MASTER_SEARCH_STORE_URL` (saved searches), `EXPORT_TEST_DATABASE_URL` (exports), `NOTIFICATION_TEST_DATABASE_URL` (export-to-notification flow) and `CLIENT_DATA_TEST_ADMIN_URL` (disposable-database consent/audit/snapshot tests); absent configuration skips them. Export/notification fixtures need schema permission; client fixtures need CREATE DATABASE. No lint/format/type-check scripts or TypeScript configuration exist. Workbench stores create their tables lazily; client database provisioning is explicit:

```powershell
# From backend/, with appropriate operator connection and upstream credentials:
npm run data:setup
npm run data:sync:gold
# Stop all old Redshift CARS writers before the final one-time copy:
npm run data:import:pdpa
npm run data:link:gold
node --test test/clientDataMigration.test.js test/clientDataPostgres.integration.test.js test/masterSearchExport.test.js
```

See README for Docker commands and cutover order. `CLIENT_DATA_ADMIN_URL` overrides the default operator `MASTER_SEARCH_STORE_URL`. Runtime `GOLD_DATABASE_URL` / `PDPA_DATABASE_URL` override locally derived restricted URLs. FDW host/port are resolved by PostgreSQL; default `search-db:5432` uses password authentication, unlike Docker's trusted loopback. Do not disable FDW password checks.

## Coding conventions observed

- Backend feature code: CommonJS (`require`, `module.exports`), Express routers in `src/routes/*.routes.js`, camelCase functions. UI packages: ESM/JSX, PascalCase React components, `use*` hooks, local `useState`/`useEffect`; the host uses React Router. There is no central frontend state library.
- API endpoints normally apply `requireAuth` from `backend/src/auth/auth.js` at router level (`entraAuth.js` is a deprecated shim); PIF/Reporting are native authenticated feature routers. Backend handlers return JSON and use `400` for invalid input, `401`/`403` for access, `404` for missing records, and `502`/`503` for unavailable dependencies where implemented. Error handling is **not fully uniform** across routes; follow comparable routes rather than inventing a global contract.
- Data-access code belongs in the backend repository/store or Flowable client, not JSX. Preserve SQL parameterization and sort/column allowlists; preserve `__accountId` in Master Search results even when Account ID is not displayed, because row navigation depends on it.
- Account details alone enrich Controls from `centralised_address` via `data/accountSegregationRepository.js` and the restricted `workbench_ca_reader` pool. Match mapping `Clino` by account number (exact first, numeric leading-zero fallback); join `SubCode` to type `CategoryCode`, retain multiple codes and label missing descriptions. Never use client ID for this lookup or write these imported tables. Provision existing CA tables/SELECT grants/index explicitly with `npm run data:setup:ca`; `CENTRALISED_ADDRESS_DATABASE_URL` overrides the local derived connection. A failed optional lookup must preserve the account record and remain distinguishable from no mapping. See `test/accountSegregation.test.js` and `mfe-client360/src/accountControls.js`.
- Client profiles use one `DETAIL_SELECT` statement plus a restricted summary projection in `clientDataRepository.js`; preserve the first-account fallback and existing DTO fields. `services/lookupCache.js` is only for authenticated, provider/user/role-scoped dropdowns (5min) and connectivity checks (30s success/5s failure), not consent records, revision checks, permissions or transaction scope. PDPA routes clear their lookup cache after successful writes. It is process-local, not cross-replica invalidation. The retained PDPA list in `PdpaWorkspace.jsx` reuses a view for 1min on tab return; Search/Reset and successful writes invalidate it. See `test/lookupCache.test.js`, `clientDataRepository.test.js` and `pdpaListFreshness.test.js`.
- The gateway uses structured JSON access/error logging in `gateway/middleware/accessLog.js` and `gateway/errors.js`; feature/services also use prefixed `console.*`. Preserve request correlation and sanitization. Do not log credentials, tokens, client records or search terms.
- Host components use CSS files and `theme.css`; remotes often use inline styles with `var(--wb-*)`. Formatting is inconsistent (some client files are compact one-line JSX); no formatter is configured. Keep edited code readable without reformatting unrelated files.

## Adding functionality consistently

- **New remote UI:** follow `docs/federated-module-integration.md` and a current `mfe-*/` package. Add `src/entry.jsx` with symmetric `mount`/`unmount`, a single importable Vite ES bundle, `scripts/generate-manifest.mjs`, Docker serving/CORS, a Compose service, and one `type: "federated"` entry in `backend/src/config/modules.json`. The `manifestUrl` must be reachable by the **browser** (`localhost:<port>` locally), not merely by a Compose container. A new registry entry baked into the backend image needs a backend rebuild; updating an existing remote bundle does not require a host frontend rebuild.
- **New API:** add a router under `backend/src/routes/`, mount it in `app.js`, apply `requireAuth`, validate inputs and delegate to repositories/stores/workflow clients. Follow `clientData.routes.js`, `pdpa.routes.js` and `masterSearch.routes.js`; add role/owner scoping for user-specific data. Register new report adapters in `server.js`, not the app factory.
- **New proxied service:** follow `config/microservices.json` and `gateway/routeRegistry.js`; configure its env-based URL/auth/M2M/roles and a dedicated trusted service client. Register navigation separately only when needed. Follow the configured external Workflow or HR/Finance gateway examples; do not disable service authentication to resolve startup errors.
- **New data operation:** extend `redshift/clientDataRepository.js` / `masterSearchRepository.js` for gold PostgreSQL reads, or `pdpaRepository.js` / `pdpaAuditRepository.js` for local CARS. Use the correct `data/postgresClient.js` pool; never cross-write into gold. A newly required upstream table also needs explicit migration/FDW/index support in `sql/migrate-client-data.js`; it is not copied automatically. Saved-search state uses its existing store. Never use Flowable's database. PIF retains its local JSON store under backend/pif-data or PIF_DATA_FILE; Compose reuses pifdata.
- **New shell screen or state:** inspect `frontend/src/pages/WorkbenchLayout.jsx`, `ModulePage.jsx`, and `auth/apiClient.js`. Add module-specific UI as a remote when it needs independent deployment; pass shell capabilities through the mount props. Extend `frontend/src/theme.css` tokens only when needed across the shell.
- **Tests:** use Node's `node:test`/`node:assert` in the relevant package's `test/`. Backend tests often mock module dependencies; `clientServices.integration.test.js` drives real Express/gateway sockets with mocked stores. Keep DB tests opt-in and clean their own records. Check ignore rules: some tests/scripts are ignored despite other files already being tracked; make new required tests/build inputs eligible for version control.

## Independent MFE verification

Every remote has `npm test` (Node contract/unit tests), `npm run test:contract`, and `npm run test:artifact` (after build). `npm run build` generates **and verifies** manifest identity, single JS output, SHA-384 and lifecycle exports. Keep helpers/tests package-local so CI can build just that directory. Update declared API prefixes alongside tests when a feature legitimately gains an endpoint.

From the root, `scripts/test-all.ps1` tests/builds all five remotes plus shell/backend; `node scripts/verify-remotes.mjs` cross-checks registration against built artifacts. Optional `scripts/test-mfe-browser.mjs` checks actual bundles in a browser with synthetic API responses, not live Entra/Redshift. It requires external Playwright and a browser; see its header. Do not add these tooling dependencies to application packages merely to run it.

## Testing expectations

Some historical test references below (`businessTime.test.js`, `pdpaBatch.test.js`, `pdpaReports.test.js`) are absent in this checkout. They describe prior verification, not available commands or current coverage. Inspect `backend/test/` with ignore rules disabled before relying on a named test; do not claim the full PDPA domain rules are covered by the current mocked route smoke tests.

- Backend coverage includes gateway/auth/session boundaries, repositories, PDPA family/audit/report rules, caches, CSV limits/cancellation and preferences. `node --test` currently retains four TODO failures in session revocation/logout/sign-out-all/concurrency; exit zero is not evidence those cases pass. Do not remove TODO markers to conceal these gaps.
- Frontend: `npm test` after `npm ci`, including Node loader/auth tests and Vitest Workflow/Email/shared-source tests. Do not use broad node --test discovery in frontend/ now that it contains TS/TSX tests. Reporting UI/API have `npm test`; Reporting UI also tests the pure filter builder. PIF has Node tests under `services/pif-service/test/`. Built-bundle browser smoke checks are synthetic, not a live end-to-end suite.
- For changed validation or user scoping, extend the `node:test` cases. For database changes, test actual reads/writes against the appropriate configured store where possible; isolate users and clean synthetic records as the integration test does. A plain `node --test` run without `MASTER_SEARCH_STORE_URL` reports that integration test as skipped.
- For a remote UI change, run its tests/build and generated-artifact checks. For route/contract changes, run the synthetic browser smoke checks and test the relevant authenticated API/screen if available. Synthetic checks do not replace live integration verification.

## Constraints and guardrails

- User-facing times use `Asia/Singapore`, never the browser's implicit timezone. Job/session/notification expiry instants stay UTC. CARS writes use `statement_timestamp() AT TIME ZONE 'Asia/Singapore'` with a timezone marker; imported unmarked historical rows retain UTC interpretation. CARS APIs qualify timestamps and reports use Singapore day boundaries. PostgreSQL DATE values use a pool-local string parser; imports preserve microseconds. Do not bulk-shift imported timestamps or reinterpret calendar dates as instants. `sql/pdpa_postgres.sql` is current CARS DDL; old Redshift timezone/audit setup scripts must not be used for PG provisioning.
- PDPA family rules: Create inserts missing consents and overwrites existing same-NRIC consents; Edit updates existing records only; Delete removes existing same-NRIC records after scope confirmation, **including CLOSED accounts**. Create/Edit still exclude related CLOSED accounts. Related missing-gold accounts and different-NRIC applicants remain untouched in all three flows. Match Edit/Delete using the selected CARS applicant's identity, not gold's primary customer. Preserve applicant keys (including NULL), reject ambiguous duplicates, keep the 1,000-record safety limit, and audit mixed Create/Update events under one operation ID. See `pdpaRepository.js` and `test/pdpaBatch.test.js`.
- PDPA writes append per-consent events through `pdpaAuditRepository.js` in the **same PostgreSQL transaction**; audit failure aborts the change. `workbench_pdpa_writer` has audit SELECT/INSERT only; tables are operator-owned. Preserve stable actors/timezone markers; do not put NRIC/token/session data in snapshots. Gold is read-only. History/reports retain authenticated access, not a new admin-only policy. Reports require end date, default start to end, preserve before/after snapshots, preview cutoff and GMT+8 days, and stream bounded keyset batches. Use `test/clientDataPostgres.integration.test.js` with synthetic fixtures, never unspecified live-account mutation tests.
- PDPA routes publish owner-scoped confirmations through `services/pdpaNotifications.js` only after successful consent commits; event IDs match audit operation IDs. Download confirmations follow a full successful PDPA CSV GET transfer, never previews, HEAD/Range requests or failed downloads. Preserve Master Search's separate ready-event retry path. PDPA notifications are best-effort and must not fail/delay a committed operation; audit history remains authoritative. Deep links use pathname-only History operation and Reports job references in `mfe-inhousesystems/src/utils/pdpaNavigation.js`. Do not put NRICs, account numbers or snapshots in notification previews. See `test/pdpaNotifications.test.js` and `NOTIFICATION_SERVICE.md`.
- Imports stage/count/checksum all copied data and publish transactionally. Gold refresh uses DELETE/INSERT, **not live TRUNCATE/DROP**, preserving active export MVCC snapshots. Master Search export batches must share a repeatable-read snapshot. PDPA import is one-time and refuses an existing migration marker or nonempty CARS tables; never remove safeguards to overwrite PostgreSQL-owned consents. Do not point back to Redshift after local writes without reconciliation. Gold refresh is manual, not scheduled. Protect `searchdata` and all three database backups; do not use `down -v` as a repair.
- `.env` files are ignored; `.env.example` files are templates. Compose supplies service-DNS URLs inside containers; the frontend Vite proxy uses `API_PROXY_TARGET=http://backend:4000` in Docker and `localhost:4000` locally. Keep Redshift credentials, M2M secrets, and search-store credentials out of UI code and committed files. `BYPASS_AUTH` and `VITE_BYPASS_AUTH` disable real auth and are local-only.
- Despite ignore rules, existing backend/frontend `.env` files are already tracked. Ignoring does not untrack them. Do not stage local credential changes; remediation/credential rotation requires a separately scoped review, not a silent reset or deletion of working configuration.
- Remote `dist/`, hashed `mount.*.js`, and `manifest.json` are generated together by the package build. Never hand-edit generated artifacts. The loader imports via a Blob URL, so relative code-split chunks can break; verify output remains self-contained. Keep manifest integrity, CORS, and cache behavior aligned with `nginx.conf`.
- `backend/src/pif/notifier.js` is a **log-only** email stub; `backend/src/pif/store.js` writes a local JSON file. Do not describe those as production mail/durable storage. That data file can contain client/trade details and is ignored under backend/pif-data by .gitignore and .dockerignore; check for accidental inclusion.
- `clientDataRepository.js` list eligibility includes IEQTY/CEQTY/BDQTY; Master Search includes IEQTY/CEQTY. Neither adds `account_status = 'ACTIVE'`; some UI text is stale. Inspect actual SQL before changing scope.
- Local Compose is not production/EKS configuration: frontend uses Vite dev, Keycloak start-dev, PIF file storage, and CSVs need shared/private storage for multi-host deployment. Reporting is synthetic. `/ready` checks gateway upstreams, not auth/databases. Authenticated client/PDPA `source-status` endpoints check their databases/migration metadata. Local derived passwords are a development convenience, not a production credential policy. Review advisories/session TODOs before claiming production readiness.
- Follow `docs/federated-module-integration.md` for contract v1, registration, release order and rollback. Existing manifests without additive contract metadata remain accepted during rollout; do not silently introduce a breaking contract version.
- Deployment material is partial: `mfe-pif/buildspec.yml` and `deploy/rosa/mfe-pif/deployment.yaml` are PIF-specific; `deploy/rosa/backend/modules-configmap.yaml` contains placeholders and comments for a proposed mount. No repository-wide CI workflow or active migration framework is present in the inspected tree. Do not assume those examples are deployed.

## Agent working guidelines

- Inspect the relevant route, repository/store, UI remote, configuration, and comparable implementation before editing. Prefer their existing boundaries and utilities over new cross-package abstractions.
- Keep the change scoped; preserve unrelated worktree edits and public API/mount contracts unless the task explicitly changes them. Avoid new dependencies without a concrete need and update that package's lockfile if one is added.
- Do not commit or print secrets, token-bearing headers, Redshift results, or PIF client/trade data. Treat auth, role checks, user scoping, SQL allowlists, and M2M forwarding as security-sensitive.
- The optional `ENTRA_DEV_DEFAULT_ROLE=sup` grants every validated Entra user effective Supervisor permissions only with `NODE_ENV=development`; other environments refuse startup if it is enabled. Keep it empty in shared/deployed configuration. Apply only after delegated access checks in `auth.js`, never inside `verifyToken()` or app-only publisher authentication. The Entra shell reads effective roles from `/api/me`, not ID-token roles; disabling the flag must restore token roles even with existing sessions. See `auth/entraDevRoles.js` and `test/entraAuth.test.js`.
- Update tests for changed behavior and docs/examples for changed routes, env vars, Compose services, manifest contracts, or developer commands. If conventions conflict, inspect multiple examples and state the uncertainty rather than imposing a new rule.

## Verification before completion

- `scripts/test-all.ps1` must use frontend `npm test` to include host and Flowable suites, retain all six business remotes including UAM, and build/check Cases. Opt-in database tests default to Workbench search-db host port 5435 and accept `-LocalDatabaseUrl` for a test database override. `deployment/deploy-local.ps1` includes UAM in default/allowed services, port 5179 handling, selected manifest probes and cleanup readiness; verify the branch before LAN setup can write generated configuration.

- Run the changed package's available build and relevant backend `node --test` tests; run the DB integration test when its store is in scope and available. For Compose changes, validate the Compose configuration and the affected service(s) if Docker is available.
- Check `git diff --check` and `git status --short`; confirm no accidental `dist/`, `node_modules/`, `.env`, PIF data, or other generated/sensitive files were introduced.
- Confirm `/api` paths, auth/owner checks, module registry paths, remote mount props, and result-row account-ID linkage still agree across consumers. Note any check that could not run; do not report nonexistent lint/type checks as passing.

## Key reference files

- `README.md` — local setup, architecture, modules, rebuild guidance.
- `docker-compose.yml` — local dependencies, ports, volumes, runtime environment overrides.
- `backend/src/{app.js,server.js,gateway/index.js}`, `backend/src/config/{modules.json,microservices.json}` — app/process boundaries, gateway ordering and registries.
- `backend/src/auth/auth.js`, `frontend/src/auth/apiClient.js` — identity/session boundary and authenticated browser calls.
- `frontend/src/pages/ModulePage.jsx`, `frontend/src/modules/FederatedModule.jsx`, `mfe-pif/src/entry.jsx` — route-to-remote contract.
- `backend/src/data/postgresClient.js`, `backend/sql/migrate-client-data.js`, `backend/sql/pdpa_postgres.sql` — runtime roles/pools, one-time CARS import, repeatable gold sync and current DDL.
- `backend/src/redshift/masterSearchRepository.js`, `backend/src/services/masterSearchPreferencesStore.js` — separate gold-result and workbench saved-search database paths.
- `docs/federated-module-integration.md`, `mfe-pif/buildspec.yml`, `deploy/rosa/` — federation guide and limited deployment examples; cross-check against source.

## Workflow/Email SPA and Cases shared-source exception (2026-10-08)

The user-approved structure in this checkout is frontend/flowable/workflow-platform/src, frontend/flowable/email-template-editor/src, mfe-cases/src and frontend/flowable-shared-components/src. Workflow and Email are local pages compiled into the Workbench SPA. Cases remains an independent custom manifest MFE; do not convert it to a local page or introduce runtime federation for Workflow/Email.

frontend/package.json and package-lock.json own all new feature/shared dependencies. flowable/ and flowable-shared-components/ have no independent package/build/server. mfe-cases/package.json is a convenience wrapper without a separate lockfile/dependencies. Cases sits at the repository root beside frontend/. Its CI/Docker build context is the repository root; include frontend/package*.json, tsconfig, styles tooling and flowable-shared-components/ so it can compile shared source. Keep the Dockerfile-specific allowlist and exclude installed dependencies, output and local .env files. This explicitly overrides the package-local-source/dependency rules above ONLY for Cases. The five original root business MFEs retain their existing ownership and builds.

Read README.md, AGENTS.md, HANDOFF.md, docs/architecture.md, docs/workflow-spa-integration.md and docs/decisions/ADR-001-workflow-email-spa-and-cases-mfe.md before altering this composition. Preserve the latest destination auth/session/roles, backend createApp/server.js startup, notifications, application APIs and original root MFEs. Imported donor source is traceable in docs/workflow-source-provenance.json; this is not permission to overwrite the donor or its pending work.

Use Node 26.9.x. In frontend/: npm ci; npm test; npm run build; npm run build:cases; npm run check:cases. The SPA emits dist/; Cases emits mfe-cases/dist/ plus a generated v1 manifest and verified CSS. Verify Cases lifecycle/cancellation and SHA-384 after changing its entry/style pipeline. Never hand-edit build output. Shared source changes rebuild the consuming artifacts, not a published package.

WorkbenchLayout owns the persistent actual navbar/sidebar and authenticated Axios client. /api/modules provides the same backend role-filtered registry to all routes; /api/me supplies effective roles. ModulePage must retain longest-path matching and reject local pages missing from that allowed registry. Scoped Workflow styles must not change unrelated screens. Cases receives plain host props, uses its separate React root/Shadow DOM, and aborts pending requests on unmount; it must not import shell context.

The existing gateway proxies workflow-platform, workflow-platform-cases and workflow-platform-notifications before express.json(). Preserve raw XML/body streams, verified identity/header stripping, auth/rate limits/correlation/breaker and recovery guards. Never accept browser-supplied actor/internal recovery keys as identity. Keys stay server-side in configured mounted files. /ui/cases proxies public static assets without bearer/cookies; data APIs remain authenticated. Existing /api/workflow Flowable examples remain separate from the imported application APIs.

Update README, AGENTS, HANDOFF and affected guides/ADR when these permanent boundaries/commands change. This task changes only frontend composition and gateway integration; it does not migrate Java/API services, data or the separately owned Notification repository. Production hosting needs built SPA assets, deep-link fallback and /api plus /ui/cases proxy ordering. Compose frontend serves compiled SPA assets with nginx; direct npm run dev remains available.

## Safe local deployment (2026-10-08)

- Current local target is `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on `dev`, including pending changes. Use `deployment/deploy-local.ps1`; read `deployment/README.md` first. It checks the branch before build and cutover, validates Compose and uses `--no-deps --no-build` after successful builds. It replaces application services only, never infrastructure or data volumes.
- Verify ignored `deployment/local.env` from its example. `deployment/compose.local.yml` connects backend to the existing external Source network and mounts existing recovery/DLQ credential files read-only. Do not print credentials or place them in tracked deployment files. The three Spring upstream registrations probe `/actuator/health`.
- Workbench databases publish 5436 (Flowable) and 5435 (search), matching existing runtime and avoiding separately owned Source 5433/Notification 5434. Keep the existing `workbench_appshell` project/volume names. Do not run broad orphan/prune/volume removal; obsolete UI cleanup is an explicit project/service allowlist and waits for replacement checks.
- `frontend/Dockerfile` compiles the combined SPA once and serves it with `frontend/nginx.conf`; preserve deep-link fallback, `/api/` and `/ui/cases/` proxies, correct JS/CSS types and immutable hashed-asset caching. Runtime `VITE_*` changes require a frontend rebuild. Keep Cases independently built.
- Run backend-image regressions with `docker run --rm --network none --entrypoint node workbench_appshell-backend --test`, not inside the live gateway: inherited auth/store/Redis settings can alter fixture behavior and leave connections open. Opt-in database acceptance tests require dedicated test configuration.
- The older running Keycloak realm lacks Reporting's dedicated M2M client. Do not overwrite/re-import the realm or alter clients/users during ordinary deployment. Provision only the missing client after explicit authorization and verify token issuance. `/ready` probes reachability, not M2M authorization or real Entra login.

## Signed-in actor attribution (2026-10-08)

- Workflow/Cases/Email feature clients must use the host's authenticated fetch capability without configuring or sending an actor. `backend/src/gateway/identity.js` derives the audit actor from verified identity; dispatcher strips spoofed headers and fails unsupported identities before writes.
- Persist Entra actors as lowercase `entra-<tid>-<oid>`, matching the Workflow directory. Never fall back to mutable names, email/UPN or a generic actor for an authenticated mutation. Supported Keycloak/local-bypass actors stay provider-qualified and within the 120-character owning-service column limit; bypass remains explicitly development-only.
- Preserve display-name identity headers and task assignee/approval semantics. Attribution does not replace business/task authorization. Do not rewrite historical audit rows to infer users.
- Directory lookup failure must expose the stored actor ID in Workflow/Case/Email read-only views. Saving must not depend on directory lookup. Existing shared source is compiled into both consumers, so rebuild SPA and Cases for shared changes.
- Scope excludes shared Notification Service, delivery/replay actors, Java services and database migrations. Email still uses its existing template API with the gateway-supplied actor. See ADR-002 and the integration guide; run signed-user gateway fixtures, frontend regressions and both build/artifact checks.

## Case interaction inbox boundary (2026-10-08)

Read docs/case-interaction-notifications.md and ADR-003 before modifying alerts.
Source Workflow Service owns task-event capture, CASE root correlation and
background assignee-first/candidate-group recipient expansion. Workbench owns
durable inbox/receipts and authenticated SSE snapshots. Preserve receipt rows on
Clear all, reject missing server keys/cross-tenant recipients, and never expose
publisher credentials to the browser. Stream connections must require an existing
same-account session, preserve stable ownership after token refresh, never touch
idle activity or recreate revoked sessions, and abort on account change/unmount.
Shared Notification Service and email/reminder behavior stay separately owned.
Case alerts do not grant RBAC or candidate claim authority. Keep the dedicated
read-only publisher key mount when deploying the local gateway. New backend and
host stream regressions are explicit .gitignore exceptions and must be versioned.


## LAN deployment boundary (2026-10-08)

Read deployment/LAN-ACCESS.md before changing network hosting. The opt-in deployment/compose.lan.yml adds TLS on 5443 bound to the configured LAN IP. setup-lan.ps1 (PowerShell 7) generates ignored local TLS/registry/lan.env files; deploy-local.ps1 automatically retains this override and refreshes the registry on subsequent deployments. Keep private keys out of Git/images, preserve localhost and existing auth, and keep business MFE assets behind the fixed nginx same-origin allowlist. The origin redirect build override requires each exact HTTPS origin registered as an Entra SPA redirect. Entra registration, client root trust and administrator firewall configuration are separate acceptance prerequisites; never claim remote login based on host HTTP probes. Do not enable bypass, overwrite tracked .env files or restart domain services to configure UI hosting.

## Workflow incident module (2026-10-12)

The supervisor-only `admin-dead-letters` registry entry is labelled Workflow
Incidents and retains `/workflow/dead-letters` for existing navigation. Its default
list must call Workflow Service `/api/v1/incidents` without status/category filters
so resolved incidents and failures without a process/job remain visible. Preserve
server pagination, safe diagnostics and read-only occurrence history. Recovery
links go to the existing task execution/Execution Monitor; notification incidents
go to `/workflow/dead-letters/notifications`, which retains the separate shared
Notification API and recovery guards. Do not treat RabbitMQ captures as engine
incidents, blindly restart tasks, clear history or infer delivery success from
queueing. Java APIs, schemas, SSE and service ownership are unchanged. Shared
client/link changes require SPA and Cases builds; registry changes require backend
deployment. See docs/workflow-incidents.md.
