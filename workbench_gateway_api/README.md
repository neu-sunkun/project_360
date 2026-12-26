# Workbench Java Backend

Local runtime (2026-10-27): Gateway runs in JWT mode in the
`workflow-jwt-local` kind cluster with Source Workflow/Case API. Existing
port4000/backend routing, sessions, PIF/export volumes and LAN/UI configuration
are preserved. Source `docs/runbooks/local-workflow-cases-jwt.md` records status,
gates and rollback. The legacy Compose helper refuses the active JWT bridge;
do not restart retained Node/PIF or Java writers alongside the pods.

## Independent client services (current layout)

Client 360, Master Search/EAM, Regulatory Services and the asynchronous CSV worker
build and deploy separately. PDPA and RWS share `inhousesystems_service`.
The gateway preserves the existing browser `/api` URLs and
continues to verify Entra, RBAC and sessions before forwarding a trusted identity.
No frontend/MFE API URL changes are required.

| Owner | Sibling repository/folder | Public gateway prefix | Database |
|---|---|---|---|
| Client 360 | `../services/client360_service` | `/api/client-information` | read-only gold + centralised_address |
| Master Search/EAM | `../services/mastersearch_service` | `/api/master-search` | mastersearch only: read-only local Gold copies + local presets/history |
| Regulatory Services: PDPA | `../services/inhousesystems_service` | `/api/inhouse-systems/pdpa` | separate pdpa/CARS pool, with read-only local Gold copies |
| Regulatory Services: RWS | `../services/inhousesystems_service` | `/api/inhouse-systems/rws` | separate RWS pool, with read-only local Gold copies |
| Shared CSV exports | `../services/export_service` | `/api/exports` | existing workbench queue + persistent CSV volume |

SQL and owning-service tests moved with each feature. Both existing notification
source folders remain unchanged. The gateway still drains the PDPA notification
outbox to preserve that boundary; CSV notifications call its private facade.

Start/stop/build instructions, required private configuration, cloud release order
and rollback: [Service extraction guide](docs/service-extraction.md). From this
repository, use `./scripts/workbench-services.ps1 -Action Start` to start the five
application services after their images/configuration exist. A gateway-only
`docker compose up` does not start the separately owned services.

The historical sections below describe the original monolith unless stated
otherwise. For extracted feature source/test/SQL paths, use the ownership table
and guide above.

## EAM scanning

Authenticated `GET /api/master-search/eam?accountNumber=<complete-number>` performs
a read-only, parameterized gold lookup. It shares Client 360/Master Search account
scope, joins `dim_account.dealer_code` to `dim_dealer.dealer_code`, and requires
the assigned dealer code to match `E%`. Leading zeros are retained. A match returns
`{matched:true,items:[{account,dealer}],message:null}`; all matching account rows
are retained if the number is not unique. Otherwise the response is HTTP200 with
`matched:false`, empty `items` and `No EAM found for this Account Number`.
Database/auth failures remain errors, not false no-match results. Missing or
invalid input returns HTTP400. This endpoint does not create search history,
exports, notifications or database writes. SQL: `src/main/resources/sql/mastersearch-eam.sql`.

The independently built Master Search MFE adds an EAM Scanning tab with a 500ms
typing debounce, explicit Scan/Reset actions and cancellation of obsolete reads.
Deploy this API before `mfe-mastersearch`; no shell rebuild or schema migration is
required. Validate with `mvnw.cmd -Dtest=EamRepositoryTest,EamPostgresTest test`;
the PostgreSQL test uses only its opt-in disposable fixture database.

## Workflow/Cases and inbox integration

Private Workflow lookup case-session now supports Case API V10 stable browsing.
It reads exact persisted session owner/idle/absolute expiry/revocation without
touching session activity. Case snapshots end with the session; Source owns DB
projection/cleanup and current-scope checks. No new cache, configuration or schema.

Private case-results intake now accepts durable Case API creator-result events
using existing gateway-key trust, validates result/tenant/identity and constructs
fixed safe personal inbox text/link. Shared inbox receipts deduplicate retries
and retain Clear-all dismissal. Deploy this gateway before Source Case API V9;
no UI/shared service replacement. See docs/client-notifications.md and Source ADR-023.

Bell summaries are event-driven: initial connection, recipient changes, successful
shared Inbox feed reconnection and explicit requests. The 20-second browser SSE
heartbeat checks connection/session health without summary queries. No 2-second
summary loop. Active LOCAL approval choices also require enabled members; saved
references remain compatible. Gateway-only release; no platform/schema/config change.

Workflow approval-group choices use active LOCAL-source RBAC groups, managed in
Access Rights. The filter applies before search/paging; direct resolution of saved
Entra IDs stays compatible. General group management and role grants are unchanged.
No platform impact or schema migration; release API before the editor/Cases UI.

Access Rights deployment includes the public same-origin `/ui/admin` manifest and
hashed-JS proxy, with no user credential forwarding. `UI_ADMIN_BASE_URL` points
to existing `mfe-admin:80` locally and the frontend's `/modules/access` in dev.
The active LAN registry must use the federated access entry; the bundled registry
already defines admin/superadmin visibility. Dev MFE_KEYS now includes access.
RBAC API authorization and database configuration remain required. See
[deployment notes](docs/rbac-management.md#access-rights-page-deployment-2026-10-22).

Workflow/Cases integration (2026-10-22) adds a private read-only RBAC service
lookup and authenticated streaming proxy routes. It does not grant roles from
headers, change shared Notification code or replace PIF/PDPA features. The approved
local rollout is healthy. Explicit -WorkflowCasesOnly -InboxRabbit defers only the
PDPA permission gate; normal deployments retain it. Common gates and PIF backup/
cutover checks remain. Legacy PIF is retained stopped; Java owns its routes. See
[RBAC integration](docs/rbac-management.md).

Local RBAC setup (2026-10-21): `entra_access` exists on search-db at
localhost:5435 with its seven-table schema and restricted manager login. The
user-supplied directory/policy dump has now been imported into its formerly
empty tables; Workbench received only search favourites/history in empty tables.
Populated notification tables were preserved. The ignored connection sidecar is
prepared, but the running API has not been recreated. See [import status](docs/rbac-management.md#local-empty-table-data-import-2026-10-21).

DEV/EKS delegation now forwards the signed-in user's Entra access token to
Workflow Service for independent validation. DELEGATION_AUTH_MODE=entra no longer
requires the recovery Secret for delegation; existing recovery operations retain
their server key checks. Helm still gates the watch-table migration before
replacement. See docs/delegation-eks-trust.md and Source ADR-018.

Delegation navigation is under Administration (order 49); /my/availability and staff roles remain unchanged. This is registry metadata only, with no platform impact or service replacement.

## PIF mailbox webhooks (2026-11-10)

Microsoft Graph posts pif-service's mailbox change and lifecycle notifications to two public routes, `POST /api/pif-mailbox/notifications` and `POST /api/pif-mailbox/lifecycle`. They are the only unauthenticated `/api/pif-mailbox` paths; every other path or method needs sign-in. `PifMailboxWebhookController` forwards only the body, `Content-Type` and `validationToken` to `PIF_SERVICE_URL` `/api/v1/mailbox/notifications` (or `/lifecycle`) with the legacy PIF key (`PIF_SERVICE_KEY_FILE`) and no user identity, then relays pif-service's status, `Content-Type` and body. The handshake reply is pif-service's 200 `text/plain` token echo. pif-service checks Graph's `clientState`. Limits are 256 KB body, 2,048-character query and an 8-second upstream timeout. Bodies and tokens are never logged.

`deployment/dev.yaml` also grants `system:serviceaccount:dev:pif-service` service JWTs for `case-api` (`case.create.service`), `entra` (`directory.lookup.service`, the shared Entra service's email lookup), `mastersearch` (`pif.directory.service`) and `workflow-service` (`workflow.task.complete.service`, completing its delegated `pif_order` tasks). The hand-applied TokenReview RBAC must accept pif-service's projected tokens. See [docs/pif-mailbox-webhooks.md](docs/pif-mailbox-webhooks.md).

## Availability and delegation integration (2026-10-16)

Independent mfe-delegation mounts /my/availability; registry key delegation and same-origin assets /ui/delegation/manifest.json. Asset proxy defaults to http://mfe-delegation:8080 and permits only manifest and hashed JS/CSS, without forwarding user credentials. Source Workflow Service owns dates/policy/transfers/audit; gateway derives verified Entra actor/roles and supplies X-Delegation-Key from the existing execution-recovery private key mount for delegation and covered task commands. Never trust browser actor/role/key headers. Keep normal task behavior compatible when the key is unconfigured.

Private POST /api/notifications/internal/delegation uses the existing case publisher credential/channel, validates canonical UUID/tenant recipient and bounded safe text, persists personal inbox rows and source-prefixed receipts transactionally, and retains receipts on Clear all. Browsers cannot publish or choose recipients. It adds no shared Notification/email dependency and no new database migration. Group/dept matching policy remains in Source, not in the module registry or gateway RBAC.

Runtime impact: gateway-to-mfe-delegation internal HTTP dependency, asset route/module registration and existing private key/publisher mounts; no new host port or browser origin. Cloud installation must supply the new static service/network routing and backend feature/migration config. First local install also updates the mounted LAN registry by adding only the new entry, preserving other modules and TLS. Future MFE UI releases do not rebuild API/Cases/shell. No cloud rollout or signed-in acceptance is implied. See Source docs/availability-delegation.md and ADR-017, plus DEV Workbench docs/availability-delegation.md. Full gateway suite includes disposable PostgreSQL alert-isolation/retry/Clear-all coverage.


## Workflow watch alerts (2026-10-15)

Authenticated `GET/PUT /api/notifications/workflow-watches/{UUID}` manages only the current user's optional subscription. Current workflow-module permission is required; watching grants no ownership/access. The separate private `POST /api/notifications/internal/workflows` uses the existing dedicated server publisher key, resolves watchers and transactionally deduplicates personal inbox alerts. Workflow-review inbox reads are permission-filtered and Clear all retains receipts. No email/shared Notification change.

The API deploy helper runs `com.workbench.tools.MigrateWorkflowWatches` from the built image as a separate gate before replacement. Only watch/receipt tables are added on the notifications store; HTTP handlers never migrate them. Existing branch, writer/backup, LAN, session and credential guards remain. See [contract](docs/workflow-watches.md).

Independent Java 21 / Spring Boot 4.1.2 API for the 360 Platform. This repository builds without the frontend repository, Node API source, or TODP. The frontend and MFEs use HTTP contracts, not shared server code. Node is needed only for optional operator/import and cross-repository browser tools.

## Architecture and ownership

```text
Browser: React shell + independently released MFEs
                       |
                 /api and /ui/cases
                       |
            Workbench Java API :4000
             |          |           |
      PostgreSQL      Redis     External services
      workbench       sessions  Workflow / Case / Notification
      gold (read)               Identity JWKS
      pdpa (CARS writes)
      centralised_address (read)
             |
      PostgreSQL export queue -> in-process Java worker -> CSV volume
```

Gold is a read-only PostgreSQL copy, refreshed explicitly from Redshift. PDPA uses local Gold copies and owns CARS consent/audit writes. No runtime client endpoint queries Redshift. Existing database schemas, account-ID links, ownership keys (`provider:oid`), Redis sessions, export files and PIF JSON storage remain compatible.

Client 360's account list/category options and Master Search preview/count/CSV export
share one base account scope: `src/main/resources/sql/clientdata-eligible.sql`.
It includes every gold account group/type/status but excludes null account-group
codes, matching the current list rule. Change this shared predicate when account
eligibility changes; do not add a separate Master Search group allowlist. Individual
search criteria, category filters and default 50-row previews remain unchanged.
PDPA retains its separate consent/family eligibility rules.

PIF is a single-writer JSON-file prototype with simulated email, not a production mail/database service. Reporting uses the existing synthetic dataset. The export worker remains inside this API; it was not moved into another module or process.

## Layout

```text
src/main/java/com/workbench/
  security/         Entra/Keycloak verification, Redis sessions, request guards
  gateway/          Raw HTTP proxies, identity, recovery guards, M2M, probes/metrics
  navigation/       Role-filtered registry and auth/session APIs
  graph/            Read-only Microsoft Graph group catalogue (backend only)
  configuration/    Separate JDBC/Hikari database pools and transaction helpers
  client360/        Client/account/dealer/segregation reads
  mastersearch/     Allowlisted queries, hidden account IDs, favourites/history
  pdpa/             Consent families, optimistic revisions, atomic audit, reports
  export/           Report contract, PostgreSQL job queue, bounded CSV worker
  notification/     Personal inbox, dedup receipts, publishers and SSE
  pif/ reporting/ uam/            Other compatible feature APIs
  shared/ tools/    JSON/errors/GMT+8 utilities and read-only operator check
src/main/resources/config/       Runtime module and upstream registries
src/main/resources/sql/          Query fragments / store schemas
src/test/java/                   JUnit and opt-in PostgreSQL fixtures
infrastructure/                  Existing local DB/Redis/Flowable/Keycloak composition
compose/                         Optional local Docker Compose overlays (credentials, networks, LAN)
tools/data-import/               Explicit operator-only Node import/refresh tools
scripts/ .vscode/                Native local launch and verification
```

## Local Java cutover (2026-10-14)

Current checkout: `C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api`
on `dev`; frontend: `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell`.
The API retains port4000, Docker alias backend, existing Workbench/Source networks,
PostgreSQL/Redis stores, PIF/export volumes, and read-only credential/LAN registry
mounts. It does not rebuild UI or reset infrastructure/identity. Source Phase1/2,
Case API and shared Notification ownership are unchanged.

SMTP retry is restricted to POST /api/v1/deliveries/{id}/retry by a verified
supervisor, using X-Notification-Recovery-Key and the server-only
NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE. The old key-file environment name remains
an alias; browser-supplied new/old recovery headers are never forwarded. Retired
RabbitMQ replay paths receive no recovery credential. Native Flowable recovery
remains protected by its separate credential. The default registry already keeps
Cases as top-level Workbench (stable key cases); the saved LAN registry is reused
without rewriting it. See [local cutover ADR](docs/decisions/ADR-001-local-java-gateway-cutover.md).

For an ordinary API rebuild in PowerShell7:

```powershell
& ./scripts/deploy-local.ps1 -FrontendRepository 'C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell'
```

The first Node cutover additionally requires -CutoverFromNode and an existing
private -BackupDirectory, after recording the exact Node rollback image and a
Workbench database backup. Build completes before Node/PIF stop; the final PIF
volume snapshot is captured after both writers stop. A failed startup/probe stops
Java and restores the retained old writers. Never start Node/PIF and Java together.
The old reporting-service is read-only/synthetic and can remain unchanged.

Local verification uses Docker JDK21 because host java is JDK17. The Java suite
passed 37 tests, one skip for absent live client databases; disposable PostgreSQL
fixtures passed. Fourteen signed Node/Java parity/function checks passed with
isolated PIF data. Five client/PDPA paths retain the same unavailable HTTP status:
the current search-db contains workbench only, not gold/pdpa/centralised_address.
No client import, role provisioning or business-data reset is part of cutover.
Local compose/compose.local.yml leaves optional HR/Finance disabled, matching the
original Node installation, unless explicitly enabled through operator settings.
Real interactive Entra/LAN/browser acceptance and EKS parity are separate checks.

## Existing infrastructure

The API composition deliberately references **existing external** `workbench_appshell_*` volumes and `workbench_appshell_default` network. It cannot silently create an empty replacement database. Stop the old Node backend before starting Java on port 4000; never run two PIF writers or API workers on the same volumes.

```powershell
cd C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api
& ./scripts/deploy-local.ps1 -FrontendRepository 'C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell'
docker compose -p workbench_gateway_api logs --tail=100 api
./scripts/verify-data.ps1
```

Create the ignored `.env.local` from `.env.example` and configure credentials for your environment. Compose supplies container DNS (`search-db`, `redis`, `keycloak`) and keeps the API network alias `backend`, so existing frontend nginx/Vite routing stays valid. Environment variables override `.env.local`.

For an **existing** stopped installation, start the retained containers without recreating them:

```powershell
docker start workbench_appshell-postgres-1 workbench_appshell-search-db-1 workbench_appshell-redis-1 workbench_appshell-keycloak-1
```

Do not run this for an ordinary API rebuild. The original Keycloak import-file path is retained as a local compatibility file because the running container binds it; its authoritative new-repo copy is in `infrastructure/keycloak/`. Do not recreate the existing dev Keycloak container to change that mount without migrating/backing up its embedded realm/users first. The infrastructure Compose is for deliberate provisioning/recovery, not an automatic cutover of existing containers. Do not use `down -v`, prune, reimport the realm or rerun initial CARS imports. A fresh installation must deliberately provision the existing-volume names and databases.

For separately running Source services, configure `compose/compose.local.yml` with the existing external network and read-only credential paths. Its API service is `api`, not the old `backend`. For LAN, add `compose/compose.lan.yml` using the frontend-generated `lan.env`; recreate the API separately from the frontend. These opt-in environments require their own acceptance checks.

## Run/debug Java directly

Install JDK 21+ and set `JAVA_HOME`. The committed Maven wrapper downloads Maven 3.9.9; no global Maven installation is required.

```powershell
./mvnw.cmd test
./mvnw.cmd package
./scripts/run-local.ps1
# Already built:
./scripts/run-local.ps1 -SkipBuild
```

Keep the Docker API stopped while using port 4000 directly. VS Code's Java launch configuration reads `.env.local`. On this Windows host, OpenJDK's AF_UNIX selector pipe fails: local tests/launch use the **absent** `.local/selector-tcp-fallback` path to select the JDK's TCP fallback. Do not create that directory. Linux Docker needs no workaround.

## Query/configuration changes

- Client/account fields: `client360/ClientRepository.java` plus `resources/sql/clientdata-*`.
- Search fields/operators/sort and hidden `__accountId`: `mastersearch/SearchRepository.java`, `resources/sql/mastersearch-*`.
- PDPA matching/multiple-account/write rules: `pdpa/PdpaRepository.java`, `ConsentValues.java`, `resources/sql/pdpa-*`.
- Audit date range/projection: `pdpa/AuditRepository.java`, `resources/sql/pdpaaudit-*`.
- Registry: `resources/config/modules.json`; optional read-only `MODULES_CONFIG_PATH` is read per request.
- Gateway: `resources/config/microservices.json`; optional `MICROSERVICES_CONFIG_PATH`, then authenticated SUP `/api/gateway/reload`.

Paths above are relative to `src/main/java/com/workbench` / `src/main`. Rebuild/recreate **only the API** after compiled Java/resource changes. Do not rebuild MFEs unless their UI/API contract changes.

PDPA create overwrites existing same-identity consents and creates missing eligible relatives; edit updates existing eligible consents only; delete removes existing same-identity consents including closed accounts. Gold is never written. Consent changes and per-account before/after audit commit together. Audits capture the login account name. CARS business timestamps and displayed report dates retain Singapore/GMT+8 semantics; queue/session UTC instants remain instants.

## Reuse asynchronous CSV export

1. Add a Spring bean implementing `export/ReportDefinition.java` with a unique key/version.
2. Validate parameters and permissions in `validate`, return ordered column keys/labels from `columns`, and stream bounded batches through `rows`. Use parameterized repositories, cancellation checks and a consistent snapshot where required. Do not accept SQL or arbitrary table names from callers.
3. The registry discovers the bean. The existing controller/queue/worker handle owner isolation, progress, cancellation, file expiry and CSV escaping; feature code does not implement its own exporter.
4. An MFE declares `/exports` in its allowed API prefixes and calls:

```text
POST /api/exports                 {reportType: "your-key", parameters: {...}}
GET  /api/exports/:id              status/progress
POST /api/exports/:id/cancel        cancellation request
GET  /api/exports/:id/download      ready file (owner only)
```

Inspect `ExportController.java` for the exact request envelope before extending a caller. Master Search and PDPA audit adapters are already registered. CSVs remain available for **one hour** and periodic cleanup removes expired files. The queue is PostgreSQL, batches are 2,000 rows, default limits are 500,000 rows / 500 MB, and there is one worker per API process. The existing PIF file store still constrains deployment to a single writer; do not scale the whole API indiscriminately.

## Reuse notifications

[Shared inbox notifications](docs/inbox-rabbitmq.md) are owned by the independent
`services/notification_inbox_service` API, inbox-table storage and consumer. This backend retains producer outboxes,
publish-only RabbitMQ credentials, a private HTTP client and authenticated browser SSE. Its base
local Compose configuration now retains shared ownership on ordinary API releases; initialize the
shared service and credential mounts first. Existing private Workflow HTTP routes delegate to that
service. Workflow's independent RabbitMQ producer cutover remains separately deployable.

Native Java features use the shared `Notifications` inbox with validated recipient/source/event/dedup/preview/target-path data. Client confirmations use durable delivery: PDPA captures a CARS outbox intent in the consent/audit transaction; completed exports and full PDPA report downloads retain pending delivery on their export jobs. Client receipts survive Clear all and inbox commits immediately wake the recipient's connected SSE streams. The former client fire-and-forget path is removed. See [client delivery, migration and tests](docs/client-notifications.md). External publishers retain the authenticated internal endpoint with an allowlisted service token; Case intake retains its server-only shared-key file and durable receipts. Never send publisher keys to an MFE.

Personal REST summary/list/read/clear and `/api/notifications/stream` remain unchanged. SSE requires an existing same-account session and sends recipient-scoped `notifications` snapshots on inbox changes. Two-second reconciliation remains for cross-instance/external writers and recovery, without touching idle time. Clear preserves Case and client dedup receipts. Shell bell behaviour is frontend-owned.

## Microsoft Graph: retrieve Entra groups

This backend integration lists the tenant's groups for future access-policy configuration. It does **not** retrieve the signed-in user's memberships, assign roles or enforce group-based RBAC. Group Object IDs, rather than editable display names, should identify future access mappings.

The independent `workbench_appshell/mfe-admin` Access Rights page consumes `GET /api/entra/groups` through the shell's authenticated client. Registry key `access` retains `/admin/access` and roles `["sup"]`, with federated manifest `/ui/admin/manifest.json` served by the frontend proxy. Only the old Manage Modules registration was removed; Workflow/Email Administration registrations remain unchanged. MFE releases do not rebuild this API unless the registry or API contract changes.

### Configure directory access

1. Ask the Entra administrators for a backend confidential application with approved Microsoft Graph **application** `GroupMember.Read.All` permission and tenant admin consent. An existing application can be used if the administrators approve these additional permissions. The existing Workbench API scope alone does not grant Graph access. See Microsoft's [group-list permissions](https://learn.microsoft.com/en-us/graph/api/group-list?view=graph-rest-1.0) and [client-credentials flow](https://learn.microsoft.com/en-us/entra/identity-platform/v2-oauth2-client-creds-grant-flow).
2. Fill the ignored `.env.graph.local` using `.env.graph.example` as the reference. Set `ENTRA_GRAPH_ENABLED=true`, `ENTRA_GRAPH_CLIENT_ID`, and a **new, securely supplied** `ENTRA_GRAPH_CLIENT_SECRET`. Alternatively set `ENTRA_GRAPH_CLIENT_SECRET_FILE` to a readable secret-file path; never configure both credential sources. No real credential belongs in `.env.graph.example` or frontend configuration.
3. Leave `ENTRA_GRAPH_TENANT_ID` empty to use `ENTRA_TENANT_ID`, or set it to that same tenant. Cross-tenant configuration is rejected. Docker secret-file paths refer to the container and require an explicitly configured read-only mount. Deployed environments should supply server secrets through their secret-management mechanism, not commit a local file.
4. Rebuild/recreate only the API to load changed compiled code or container environment:

```powershell
cd C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api
& ./scripts/deploy-local.ps1 -FrontendRepository 'C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell'
```

For direct Java launches, `Env.loadLocalFile()` reads `.env.local`, then only `ENTRA_GRAPH_*` keys from `.env.graph.local`. Process environment and existing system properties take precedence. Compose loads the optional Graph file after the base file. Keep Graph settings in the Graph file to avoid duplicate-key ambiguity.

### Retrieve and review the catalogue

The operator command obtains an app-only Graph token independently of browser login and writes the complete catalogue to a **new** ignored `.local/entra-groups-*.json` file. It does not start the web server or export worker, or write application/database data.

```powershell
./mvnw.cmd package
./scripts/retrieve-entra-groups.ps1
# Optional explicit destination; existing files are never overwritten:
./scripts/retrieve-entra-groups.ps1 -OutputPath .local/entra-groups-review.json
```

For authenticated API consumers:

```text
GET /api/entra/groups/status  Configuration readiness only; no Graph network request
GET /api/entra/groups         Complete catalogue: items, total, tenantId, fetchedAt,
                             cacheExpiresAt, cached and source
GET /api/entra/groups/:id/users  Group metadata, direct users and directly nested groups
```

These routes require the existing verified **Entra supervisor** identity and normal bearer/session handling. Set `ENTRA_GRAPH_ADMIN_OIDS` to comma-separated verified Entra user Object IDs for an additional restriction. An empty allowlist retains the existing supervisor check; the current development SUP override therefore also applies here. This is not a new production RBAC policy.

The UUID-based membership endpoint returns direct users in `items`/`total`, child groups in `groups`/`groupCount`, and group metadata. The MFE opens `/admin/access/groups/:id` and allows navigation through Nested Groups to further levels. This does not flatten transitive users or change memberships/RBAC. Graph casts exclude devices/applications; Microsoft 365 metadata suppresses its unsupported nested-group cast. Pagination remains bound to the selected group and object type, with no partial results. Membership caching uses the existing five-minute TTL, at most eight group entries by default, and `ENTRA_GRAPH_MAX_MEMBERS` defaults to 10,000 combined users/child groups. `ENTRA_GRAPH_MEMBER_CACHE_GROUPS` adjusts the bounded cache; original tenant-catalogue limits are unchanged.

Missing Application `User.ReadBasic.All` can leave user profile properties null while returning valid member IDs. `limitedProfileCount` and the UI notice preserve these real members rather than report a false empty group. Hidden memberships also require administrator-approved `Member.Read.Hidden`; never bypass Graph restrictions. See [Microsoft's limited-member information guidance](https://learn.microsoft.com/en-us/graph/permissions-overview#limited-information-returned-for-inaccessible-member-objects). Obtain a fresh app token by restarting the API after permission grants. Operator `com.workbench.tools.VerifyEntraGroupUsers` accepts one group Object ID and prints only counts, never member profiles.

Each group contains `id`, `displayName`, `securityEnabled`, `mailEnabled` and `groupTypes`. The client follows Graph pagination, deduplicates IDs and sorts by display name. Catalogue caching defaults to five minutes; token caching is separate. Requests have bounded timeouts, response size, retry and catalogue limits. Failures never return a partial catalogue or an expired cached catalogue. Group-list replication delays and unsupported dynamic distribution groups are Microsoft Graph limitations.

Configuration status does not prove credentials or admin consent are valid: perform a retrieval to verify them. Disabled/missing settings return `GRAPH_NOT_CONFIGURED`; rejected credentials return `GRAPH_AUTHENTICATION_FAILED`; missing consent/permissions return `GRAPH_PERMISSION_DENIED`. Upstream configuration/permission failures use HTTP 503, not an end-user login rejection, and never expose tokens/secrets or raw upstream error bodies.

Implementation: `src/main/java/com/workbench/graph/MicrosoftGraphClient.java`, `GraphDirectoryController.java`, `src/main/java/com/workbench/tools/ListEntraGroups.java` and `scripts/retrieve-entra-groups.ps1`. Tests: `src/test/java/com/workbench/graph/MicrosoftGraphClientTest.java` (mocked Graph and local HTTP transport; no live Entra writes).

**Credential hygiene.** Keep `.env.local`, `.env.graph.local`, and `.local` rollback archives outside version control. Earlier commits still contain the previously tracked files. Rotate exposed credentials and arrange any history cleanup separately. Keep the group catalogue and credential files private.

## Tests and verification

```powershell
./mvnw.cmd test
./mvnw.cmd '-Dtest=GatewayTest,TokenVerifierTest' test
# Explicit opt-in; use a local test administrator that may CREATE/DROP disposable DBs:
$env:JAVA_TEST_DATABASE_URL='postgresql://workbench:workbench_local_only@localhost:5435/workbench'
$env:JAVA_READONLY_STORE_URL=$env:JAVA_TEST_DATABASE_URL
./mvnw.cmd test
```

Without those variables, DB tests skip. Fixtures use synthetic disposable databases and remove only their own databases; live client tests perform read-only queries. Signed issuer/scope/tenant/expiry, gateway/body/M2M/actor/recovery, PDPA family/audit/rollback, export/ownership/cancellation/expiry/CSV, notification receipts and preferences are covered. Optional `scripts/verify-api-parity.mjs` compares signed requests with the frozen Node reference image; optional Playwright checks consume real built MFE bundles. Neither is a runtime/build dependency or proof of Microsoft interactive sign-in.

`/health` is liveness. `/ready` checks configured external upstreams, **not database access or SSO**; offline separately owned Workflow/Case/Notification services produce degraded readiness, as before. `scripts/verify-data.ps1` checks the running Java container's actual restricted PostgreSQL connections without an auth bypass.

## Rollback and production limitations

The local cutover retains the original stopped Node/PIF containers and exact Node image `workbench-backend-rollback:before-java-20261014`. Earlier `.local/legacy-node-backend` / `.local/node-baseline` archives are historical migration material. They are no longer in the repository: use a retained local copy, or restore them from commit `c873f61`. For local rollback, stop Java first, then restart the retained Node container; both use the same volumes. Never start both writers. These are **local** recovery assets, not deployable Java dependencies or a published backup strategy.

Real Entra MFA/SSO, LAN and EKS acceptance require the actual registered origins and external environments. Production needs independent restricted secrets, TLS, private/shared CSV storage, persistent UAM signing keys, reviewed container UID/volume permissions and durable multi-replica PIF storage. Existing dev realm/database defaults are not production credentials. See the [GitHub deployment inputs](../README.md#eks-deployment) for cloud releases.

## Feature-service authentication (C02)

Client360, Master Search, Inhouse Systems and export now authenticate using separate
ES256 signing keys. Only the gateway can forward a user; peers have narrowly scoped
service permissions. The retired common key cannot authenticate these APIs.
See [feature-service authentication](docs/feature-service-authentication.md) for
the permission table, ignored local key provisioning, EKS Secrets/public ConfigMap,
and coordinated rollout/rollback. Browser API contracts and Workflow/Cases auth
are unchanged. The external legacy PIF adapter remains isolated and outbound-only.
