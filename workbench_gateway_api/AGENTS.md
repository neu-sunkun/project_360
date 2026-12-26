## PIF mailbox webhooks and pif-service grants (2026-11-10)

POST /api/pif-mailbox/notifications and /lifecycle are the only public
/api/pif-mailbox routes (exact paths, POST only, in ApiSecurity's unauthenticated
list). PifMailboxWebhookController forwards just body, Content-Type and
validationToken to PIF_SERVICE_URL /api/v1/mailbox/* over the legacy PIF key (PIF_SERVICE_KEY_FILE)
with no user identity, and relays status/Content-Type/body. pif-service owns the
clientState check. Keep the 256 KB body, 2,048-char query, 64 KB reply and 8 s
timeout caps; never log bodies or tokens; never widen to a prefix match.
dev.yaml serviceAuth.clients grants system:serviceaccount:dev:pif-service
case-api [case.create.service] (opens its configured external case type),
mastersearch [pif.directory.service] and workflow-service
[workflow.task.complete.service] (completes its delegated pif_order tasks through
Workflow Service's generic route; the PIF-specific pif-intake/pif-review scopes
are retired). The hand-applied dev-workbench-api-token-review RBAC must accept
pif-service's projected tokens (audience workbench-service-exchange). See
docs/pif-mailbox-webhooks.md.

## Personal authoring module access (2026-11-02)

2026-11-04: Decision Tables now accept decision-editor/decision-publisher rather
than workflow roles; Workflow Editor retains workflow-editor/workflow-publisher.
Normalize both default and mounted registries, removing the other domain's role
pair while retaining administrative roles/URLs and unrelated modules. Source
independently enforces kind-specific roles. Explicit database/decision-authoring-roles.sql
creates two audited definitions for one existing tenant with no assignments or
schema changes. User/group grants remain a separate Access Rights action.
Release gated Workflow before Gateway, then frontend; preserve all active JWT/TLS,
session/RBAC checks and pod settings. No new platform resource/config/timer.

Workflow Editor navigation accepts workflow-editor/workflow-publisher, while
Decision Tables accepts decision-editor/decision-publisher, including mounted LAN
registries. Retain existing admin navigation and unrelated module roles. Role
definitions are provisioned explicitly; never grant users automatically. Workflow independently verifies
Entra, exact active session and current RBAC for personal draft commands; no
superadmin bypass or browser-supplied owner/role authority. All frontend calls,
including XML export, use the existing gateway proxy to owning APIs. Existing
watch/inbox/signal contracts are reused without a new credential/host/timer.
Source docs/personal-authoring.md documents gated V25/V26/V27 and coordinated
Gateway/Workflow/DEV frontend release. Preserve active kind templates/Secrets/TLS/
projections/storage, branch checks, backups and the single-writer gate.
## Local deployment is part of completion (2026-11-23)

After implementing and validating an authorized change, deploy the affected local
services unless the user explicitly specifies otherwise. Do not stop at source
changes or successful builds. Inspect the active runtime's Compose labels and
retain its exact environment, mounts and overlays; replace only affected services.
Save rollback images and back up databases before required owner migrations.
Apply migrations before replacing the API, then release affected MFEs/shell and
verify the served application. Local deployment does not authorize an EKS release,
commit or push. This supersedes historical assumptions about the active local
runtime: discover what is running rather than relying on dated runtime notes.

## Master Search/sharedservices storage split (2026-10-29)

Favourites/history belong to mastersearch_service/mastersearch DB. Inbox, receipts,
watches, client intake outbox and export queue belong to sharedservices DB with
independent inbox/export roles. Gateway uses InboxServiceClient (enqueue-client)
and owning-service APIs, has no storage URLs, and rejects storage pools in shared
mode. Preserve immutable event IDs, receipt deduplication and migrated queue leases.
Old Workbench is retained offline for rollback; never point new clients at it.

## PDPA outbox ownership (2026-10-29)

PDPA capture/claim/retry/delivery belong to inhousesystems_service. Gateway accepts
the existing private channel callback at /internal/features/pdpa-notification and
persists only its own notification delivery outbox. No pdpa/rws database pools,
domain credentials or PDPA grant checks. Preserve original events and inbox receipts.
See docs/pdpa-outbox-ownership.md for ordered rollout/rollback.

## Spring Boot source baseline (2026-10-28)

Build with Java 21 and Spring Boot 4.1.2. Keep the explicitly configured custom
Entra/session/service-channel request filters; Boot 4's separate default servlet
security auto-configuration must not replace them. Jackson 2 remains explicit
for stored payloads and receipt hashes; the HTTP Jackson 3 mapper uses Jackson 2
defaults and the datetime property namespace. Do not change auth policy to make
tests pass. Source docs/spring-boot-4.1.2-upgrade-report.md contains validation
and release status. The current local preflight found retained legacy writers
running alongside kind on shared data volumes; coordinate single-writer/backup
gates before any release. This supersedes older stopped-container assumptions.

## EKS development HTTP JWT testing (2026-10-28)

The user authorised an explicit insecure-http-test transport for development and
testing. Existing deployment/dev.yaml now selects it directly; other configs
default to TLS. The test mode requires actual pod namespace dev and exact HTTP origins.
At the user's request there is no
owner or HTTP-profile deadline; disable the mode manually when testing ends. Preserve
Kubernetes API pinned-CA HTTPS, real ServiceAccount TokenReview, ES256 and all
Entra/session/RBAC/Case/task authority checks. Plaintext exposes tokens and permits
JWKS substitution; see Source ADR-025 and its HTTP-test runbook. Existing dev values
contain the transport and allowed origins. No additional overlay, pipeline helper
or Bitbucket enablement variable is used. Restore TLS by editing the same values.
Transport code/tests and Helm helpers are folded into the existing files.
JWT token expiry, Entra token/session expiry and authorization checks remain active.
The active local kind TLS runtime is unchanged; EKS remains operator-owned.

## Active local JWT deployment (2026-10-27)

Gateway runs as workbench-api in kind-workflow-jwt-local / workflow-jwt-local,
alongside Source Workflow/Case API in JWT mode. Actual ServiceAccount projections,
TokenReview and TLS are active; all 18 local machine/routing checks passed and the
user confirmed Cases loads successfully. EKS remains operator-owned and untouched.
Existing sessions, PIF/export volumes, localhost4000/backend alias, UI/LAN registry,
both brokers and unrelated containers were retained. Old Java/Node/PIF containers
stay stopped; never restart duplicate PIF writers. The legacy local deploy helper
refuses an active workflow_jwt_local_proxy bridge before changes.
Use Source docs/runbooks/local-workflow-cases-jwt.md / ADR-026 for updates, gates,
data backups and coordinated rollback. Preserve current pod templates, signing
Secret, reviewer/API audience, independent credentials and non-root volume owner.
Private runtime manifests/material/backups live in Source .local/service-jwt-full.

## Opt-in workload service JWT authentication (2026-10-26)

EKS dev preparation selects service issuer workbench-eks-dev consistently with
Source. Actual EKS API audience and protected internal origins remain pending;
at user request on 2026-10-27 the three dev values select enabled=true. EKS is
unchanged; complete Source docs/eks-service-jwt-settings-checklist.md before deployment.
Existing explicit shared-key compatibility remains available. Follow
Source docs/runbooks/eks-workflow-cases-jwt.md before coordinated cloud cutover.
JWT chart rendering rejects invalid transport, plaintext Workflow/Case targets in
TLS mode and bypassAuth. This is configuration validation, not TLS provisioning.

SERVICE_AUTH_MODE=jwt enables private /api/service-auth/token and /jwks.json;
exact bound Kubernetes ServiceAccount identities are validated by TokenReview
against configured API/CA/audience before registry-scoped ES256 60s JWT issuance.
Keep Entra user/session/current RBAC guards independent. JWT private RBAC/session
and Case-result endpoints accept X-Service-Authorization and never fall back to
shared keys. Recovery asserts verified user/session/token hash/method/path/query;
backends recheck current operator rights/session. UAM signing remains separate.
Only Gateway holds the dedicated private key; previous public keys support bounded
rotation overlap. Additional microservices require explicit subject/service/grants
registration and endpoint permission checks; no wildcard privilege or generic inbox
access. Built-in grants include Case-to-Workflow user/service permissions and
Workflow-to-Case case.creator.read. No case.recover.service grant exists. JWT-mode
Source peer calls use no case-api.key or gateway.key; shared-key compatibility
retains rollback keys. The isolated Source kind authentication lab uses real
TokenReview and verified TLS without application databases.
The EKS dev values select serviceAuth.enabled=true; cluster audience, protected
transport, signing Secret and TokenReview/network policy must still be provisioned.
Gateway's dedicated ServiceAccount uses a projected API-audience reviewer token;
the chart also mounts the default token (platform request, 2026-12-22); optional RBAC grants create tokenreviews only.
Legacy Compose definitions remain shared-key. No schema/background timer/public
port or AWS SDK; preserve all existing deployment gates and independently owned
services. Source docs/workflow-cases-service-jwt-consumer-guide.md is the consumer
and operator contract. This opt-in path supersedes older shared-key-only notes.

## EKS Workflow/Cases shared-key setup (2026-10-23)

EKS dev executionRecovery.required=true makes workflow-execution-recovery/gateway.key
a required read-only mount for private RBAC/session lookup, Case result intake and
recovery. Retain Entra login, active session/current RBAC and existing keys; the
unfinished Entra service-token replacement is excluded. Source Workflow/Case dev
values enable existing integration and use workflow-cases-credentials for
WORKFLOW_RABBIT_PASSWORD, CASE_EVENTS_RABBIT_PASSWORD and shared case-api.key.
Existing per-service DB Secrets retain DB_PASSWORD. Require the actual in-app
broker endpoint before Helm rendering. Preserve all existing DB/Graph/LAN/TLS/publisher settings and migration
gates. No application-code/schema/dependency/new Entra role change. Release Gateway
before gated Source services; see docs/eks-workflow-cases-checklist.md here and in
Source. No cluster access or successful EKS rollout is implied.

## Case snapshot session verification (2026-10-23)

Existing key-authenticated private Workflow lookup action case-session reads
persisted gateway session by canonical UUID and exact tenant/actor owner. Return
validity/absolute expiry only; never call authenticate/save or touch idle activity.
Source V10 snapshots bind this exact session and recheck current Case scope.
Expired/revoked/wrong-owner sessions return invalid; user headers grant no trust.
No new route/key/config/Redis cache/schema/timer here. Release gateway before
gated Case API V10 and DEV mfe-cases, retaining existing scoped guards/overlays.

## Private creator result intake (2026-10-23)

POST /api/notifications/internal/case-results requires existing execution gateway
key via X-Workflow-Service-Key before validating UUID/Case ID/result/canonical
creator. Entra tenant must match; unknown/default identity fails closed. Source
Case API V9 derives original owner transactionally; browser actor/role headers do
not authorize publication. Construct fixed text/link with source cases, event type
case-result and prefixed UUID receipt. Reuse Notifications.cases/shared batch so
lost acknowledgements/restarts/Clear all do not duplicate alerts. No shared inbox,
Notification, UI, schema, credential or timer change here. Deploy gateway first
through existing -WorkflowCasesOnly -InboxRabbit helper and common/PIF guards,
then gated Source Case API only, retaining overlays/LAN/TLS/rollback images.

## Event-driven bell and nonempty approval choices (2026-10-22)

Bell summaries load on first connection, recipient changes, successful private
Inbox feed connection/reconnection and explicit requests. No recurring summary
poll. Subscribe before the initial read, retain concurrent invalidations, coalesce
inflight signals and preserve HTTP errors/cleanup on initial failure. Reconnection
signals currently connected owners only; never replay or fabricate notifications.
Browser bell SSE heartbeat is20 seconds (below existing45s proxy timeout), checking
session/token validity without fetching summaries or touching idle activity. Check
authorization before/after event summary reads; close/unsubscribe on expiry/error.
The private feed's existing reconnect guard and shared service heartbeat remain.
No shared service/schema/config/port/polling addition; gateway-only release with
saved overlays and approved common gates/PDPA deferral. No platform impact.

LOCAL approval choices must also have memberCount>0, counting enabled,
non-suspended/non-deleted users once via lateral SQL before search/paging. Direct
saved group resolution and runtime creator/eligibility/threshold checks remain.

## LOCAL approval-group catalogue (2026-10-22)

Workflow private groups lookup returns only active, non-deleted LOCAL-source
groups for the configured active tenant, filtering before search/order/LIMIT/OFFSET.
Do not narrow direct group-ID resolution: saved Entra/legacy workflows retain
compatibility and runtime eligibility checks. General RBAC/Access Rights group
lists and role/membership policy remain unchanged. No schema, grant, purpose flag,
new env/network/background work. Release gateway then DEV frontend+mfe-cases,
retaining all current overlays and the approved PDPA deferral/common gates.

## Workflow/Cases RBAC and SSE integration (2026-10-22)

Private POST /api/rbac/internal/workflow requires the existing server-only
execution gateway key before reading tenant-scoped RBAC. Identity mode verifies
the original Entra token; current enabled roles determine superadmin. Group search
and membership are read-only and bounded. Never expose the key or accept browser
actor/role headers as authority. Streaming Workflow /api/v1/changes and Case
/api/v1/cases/changes proxy incrementally, retain session/token validation and
never touch idle activity. Source owns case scope/delegation policy; shared inbox
owns persistence/consumer. No shared Notification or unrelated feature edits.
Default deploy-local.ps1 PDPA/PIF guards remain. The user approved a local scoped
rollout on 2026-10-22: -WorkflowCasesOnly requires -InboxRabbit and defers only the
PDPA permission check, retaining common inbox/export and PIF cutover/backup gates.
Unknown migration arguments fail closed. Legacy PIF is retained stopped after a
PIF-only backup; never restart it alongside Java's writer. No PDPA DB/code change.
See Source docs/workflow-cases-live-rbac.md.

## Delegation Entra authentication (2026-10-19)

DELEGATION_AUTH_MODE=entra in DEV/EKS and compose/compose.local.yml forwards the
session-verified user's delegated token; do not attach X-Delegation-Key. Reject
bypass/non-Entra users and missing tokens. Workflow Service independently validates
signature/issuer/tenant/audience/version/user/scope/caller and derives roles/actor.
Never trust browser actor/role/key headers or downgrade a failed JWT to key mode.
Recovery checks and local publisher/recovery mounts remain. EKS recovery Secret
mount is optional; the pipeline no longer preflights it for delegation. The
explicit default gateway-key mode remains for compatibility. Mirror non-secret
Entra registration settings and remove development supervisor overrides for UAT.
See docs/delegation-eks-trust.md and Source ADR-018; migration gates are unchanged.

# Agent guide — Workbench Java API

Delegation navigation is under Administration (order 49); /my/availability and staff roles remain unchanged. This is registry metadata only, with no platform impact or service replacement.

## Availability and delegation integration (2026-10-16)

Independent mfe-delegation mounts /my/availability; registry key delegation and same-origin assets /ui/delegation/manifest.json. Asset proxy defaults to http://mfe-delegation:8080 and permits only manifest and hashed JS/CSS, without forwarding user credentials. Source Workflow Service owns dates/policy/transfers/audit; gateway derives verified Entra actor/roles and supplies X-Delegation-Key from the existing execution-recovery private key mount for delegation and covered task commands. Never trust browser actor/role/key headers. Keep normal task behavior compatible when the key is unconfigured.

Private POST /api/notifications/internal/delegation uses the existing case publisher credential/channel, validates canonical UUID/tenant recipient and bounded safe text, persists personal inbox rows and source-prefixed receipts transactionally, and retains receipts on Clear all. Browsers cannot publish or choose recipients. It adds no shared Notification/email dependency and no new database migration. Group/dept matching policy remains in Source, not in the module registry or gateway RBAC.

Runtime impact: gateway-to-mfe-delegation internal HTTP dependency, asset route/module registration and existing private key/publisher mounts; no new host port or browser origin. Cloud installation must supply the new static service/network routing and backend feature/migration config. First local install also updates the mounted LAN registry by adding only the new entry, preserving other modules and TLS. Future MFE UI releases do not rebuild API/Cases/shell. No cloud rollout or signed-in acceptance is implied. See Source docs/availability-delegation.md and ADR-017, plus DEV Workbench docs/availability-delegation.md. Full gateway suite includes disposable PostgreSQL alert-isolation/retry/Clear-all coverage.


## Workflow watches (2026-10-15)

- Personal workflow-watch GET/PUT derives the current authenticated session identity and checks the runtime workflow-module role. It grants no ownership/authority. Workflow-review inbox reads/summary/single-item marking are permission-filtered; preserve other-source behavior and session/SSE isolation.
- Separate internal/workflows intake reuses CASE_NOTIFICATIONS_KEY_FILE/X-Case-Notification-Key private publisher channel. Accept safe workflow/version metadata only; resolve watchers server-side. Persist receipts and fanout atomically. Never recreate cleared alerts or alert watchers subscribed after the event. Shared Notification/email/Case intents remain unchanged.
- tools.MigrateWorkflowWatches creates only watch/receipt tables in a gated deployment command, never serving startup/requests. scripts/deploy-local.ps1 runs it after build and before replacement; preserve branch/backup/writer/overlay guards. Additive schema permits rollback. Disposable PostgreSQL tests cover isolation, denied roles, unwatch, delayed/repeated events and receipts after Clear all.

- Native Java21/SpringBoot4.1.2. No frontend/TODP/archived Node runtime/build imports; optional operator/parity Node tools are separate.
- Inspect controller/repository/SQL/HTTP consumers. Preserve casing/routes/status/ownership/session/SSE. Use controller → service/repository and shared Env/Json/BusinessTime/Database.
- Entra v1/v2 require signature/issuer/audience/tenant/version/scope/caller checks. App-only publishers are separate; no browser actor/role/key authority. SUP override is development-only.
- Graph directory access is opt-in, read-only app credentials in ignored .env.graph.local or a mounted secret file. Preserve fixed Microsoft endpoints, safe pagination, bounded requests/cache and Entra SUP/optional OID guards. Group catalogue is not user membership/RBAC; do not use browser tokens or silently change roles. Env files and .local archives are untracked; older commits still hold them, so history cleanup and rotation stay separate.
- Gateway preserves raw streams, verified actor, spoof stripping, role/recovery/method/rate/timeout/breaker/M2M. Domain services stay separately owned.
- Gold/CA read-only. CARS writes/audit one PDPA transaction. Preserve family/applicant/CLOSED/revision/scope/confirmation/date rules. No runtime Redshift import/query.
- Client domain code lives in sibling client360_service/mastersearch_service/inhousesystems_service repositories; PDPA and RWS share the latter with separate database pools. Shared exports live in services/export_service. Gateway servicebridge preserves public paths/verified identity and uses INHOUSESYSTEMS_SERVICE_URL for both regulatory domains (only PDPA retains a fallback URL). Never reintroduce sibling source imports. See docs/service-extraction.md.
- Client 360 owns client360_service/src/main/resources/sql/clientdata-eligible.sql. Master Search loads it through the private account-scope API; restart it after policy changes. List/category/search/count/export stay aligned; no independent account-group allowlist. PDPA eligibility remains separate.
- Preserve stores/Case receipts; SSE needs existing same-account sessions, no idle touches/revoked resurrection.
- Shared export service owns CSV PG leases/cancel/snapshots/HTTP row streams/formula safety/one-hour files. Domain reports expose private metadata/rows; no caller SQL/table names. Stop the old export writer before starting the extracted one. Both existing notification source trees remain untouched.
- PIF file store single-writer/email simulated; Reporting synthetic. Do not silently scale writers or claim production durability.
- No env/key/JWT/SQL-bound-data/records/CSV/PIF logs/commits. .local archives are rollback, not dependencies. target/cache/output generated; wrapper jar committed.
- Run mvnw.cmd test/package (Unix ./mvnw). Opt-in JAVA_TEST_DATABASE_URL fixtures use synthetic disposable DBs; JAVA_READONLY_STORE_URL only SELECT. Never mutate live CARS/gold for testing.
- Windows local launch/tests use absent selector-tcp-fallback directory for JDK TCP fallback; never create it. LinuxDockerJava21 needs no flag.
- Preserve external network/volumes. Rebuild API only; no realm reset/prune/orphans/down-v/import. Never run rollback Node and Java simultaneously on shared PIF/export volumes.
- Local Compose is not EKS/SSO proof. Real origins/secrets/UID/storage/external acceptance separate. No established CI/lint; readable Java/package-local JUnit.
- Finish with tests/build/Compose/scoped read-only DB, diff/status, no secrets/generated accidents, compatible contracts/docs and explicit untested areas. README has paths/commands/rollback.

## Local gateway cutover (2026-10-14)

- Local API checkout is DEV/Workbench_API/workbench_gateway_api on dev, Compose project workbench_gateway_api. Frontend remains DEV/Workbench/workbench_appshell; both share backend:4000 without source imports.
- scripts/deploy-local.ps1 requires the existing FrontendRepository to read unchanged local/LAN operator env; first cutover additionally requires CutoverFromNode and a private BackupDirectory. Build precedes stopping verified Workbench Node/PIF writers; final PIF backup precedes Java startup; failed probes restore retained old containers. Never reset/prune/delete volumes or recreate Source/Notification/UI/infrastructure.
- SMTP retry only uses POST deliveries/{id}/retry, verified supervisor identity and the server recovery key. New key-file setting/header are NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE / X-Notification-Recovery-Key; legacy key-file name remains a fallback. Spoofed browser keys are stripped. Retired RabbitMQ replay paths get no recovery credential; Flowable recovery remains separate.
- Preserve current LAN registry bytes, top-level cases/Workbench identity, inbox receipts, sessions and both named application volumes. Java registry parity is present. No schema migration/import/role provisioning is authorized by cutover.
- This local search-db has workbench only: gold/pdpa/centralised_address are absent, so existing client/PDPA unavailable behavior remains. Do not claim client-data retrieval passed; LiveReadOnlyTest is skipped, disposable database tests and signed available-API parity pass.
- Host JDK17 cannot build this Java21 module; use Docker Maven/Temurin21 for tests/build. No cloud rollout or real Entra interactive acceptance is implied by local checks.
- Local runtime config impact is the renamed recovery mount with legacy host-variable fallback in compose/compose.local.yml. No new network/port/secret/dependency/schema or cloud manifest. Shared Notification must support the new server header before any independent cloud rollout.

- Local optional MS_HR_BASE_URL/MS_FINANCE_BASE_URL default empty in compose/compose.local.yml to match Node; readiness is never bypassed. Enable them explicitly only with reachable owning services.

## RBAC maintenance (2026-10-21)

- Current local setup: `entra_access` exists on search-db with the base schema, both existing RBAC migrations and restricted manager login/ignored sidecar. The user-supplied dump was imported into all seven formerly empty tables; its tenant/policy/history and freshness=false were preserved exactly. Workbench imported only empty favourites/history; populated inbox/receipt tables were preserved and missing tables skipped. Do not fabricate identities, grants or sync timestamps or rerun the login initializer. The running API was not recreated or connected as part of this data import. See docs/rbac-management.md for evidence and the remaining activation step.

- `/api/rbac` is tenant-scoped management over the seven-table `entra_access.rbac` schema. Use only the explicit restricted ENTRA_ACCESS_DATABASE_URL pool; no runtime DDL or directory writes. Its connections use Asia/Singapore.
- Re-authorize inside serialized policy transactions. Preserve admin/superadmin boundaries, protected targets, last-superadmin and optimistic-version guards, verified audit actor and a mandatory nonblank Audit Note, and read-only Entra memberships. Bulk assignments/memberships are atomic and validate every target. The supervisor bootstrap is retired; no token/default/session role may bypass RBAC. Live Graph keeps its optional OID restriction.
- Interactive Workbench requests resolve all application roles from PostgreSQL after Entra verification, before session/handler execution. `/me`, `/auth/session`, module filtering and API guards use that principal. Legacy module restrictions map to superadmin; active role catalogue comes from RBAC. Existing external domain ownership/approval rules remain separately owned.
- Role resolution/catalogue use a fixed five-minute bounded server-memory cache, keyed by verified tenant/OID. Owner-run rbac-access-cache.sql installs statement-level commit notifications on the six policy/directory tables. Preserve direct transactional authorization for RBAC maintenance, scheduled permission/freshness deadlines, generation fencing and direct-read fallback while the dedicated listener is unavailable. Cache/session lifetimes are separate; no token/session-role fallback or runtime DDL.
- The separately approved local manager login/ignored .env.rbac.local are operator-owned; never log credentials or rotate/reprovision implicitly. Only policy-version updates are allowed on sync_state; the API cannot extend directory freshness.

- Local test policy (2026-10-21): `sync_state.enforce_directory_freshness=false` disables directory-age access blocking for the local tenant. Preserve freshness monitoring and all identity/tenant/grant checks; other/new tenants default true. Owner-only policy changes must not falsify successful-sync timestamps or grant the service login freshness-policy update rights.

## Shared inbox ownership (2026-10-21)

- `services/notification_inbox_service` owns notification APIs, persistence, receipts, subscriptions and the RabbitMQ consumer. Backend owns business outboxes, publisher connection, verified-user HTTP facade and browser SSE only. Do not reintroduce a gateway queue consumer or direct inbox-table access in shared mode. At the user's explicit request the physical source remains search-db/workbench/public; other backend tables/outboxes remain there too.
- Local base Compose retains `INBOX_SERVICE_URL` and private client mounts so ordinary API releases do not silently disable notifications. Sharedservices owns broker/API deployment independently and uses its restricted login on the existing source. Keep broker volume, node name, queue/message identities and credentials through ownership changes.
- In shared mode, never fall back to direct inbox SQL on remote failures. Legacy direct-SQL code remains only for explicit rollback and isolated tests; the original public-schema tables are actively owned by the shared service. Clear all retains service receipts; session/RBAC and owner checks remain gateway-owned.

## Access Rights deployment integration (2026-10-22)

The user explicitly included the existing Access Rights page in deployment scope.
GET /ui/admin accepts only manifest.json and hashed mount JS, forwards only cache
validation and uses a 15s timeout. Never forward browser tokens/cookies/session or
role headers to static assets. UI_ADMIN_BASE_URL is mfe-admin:80 in local Compose,
and the existing workbench-frontend:8080/modules/access in dev values. Cloud
MFE_KEYS includes access, matching frontend mfes.access/init-copy delivery.
Initial LAN activation replaces only the access entry with the bundled federated
admin/superadmin registration; keep exact backup and other navigation/TLS. Existing
RBAC API/DB authorization remains unchanged. No schema, new origin/port, secret,
polling or shared Notification change. Local API release retains all saved overlays
and the approved -WorkflowCasesOnly -InboxRabbit gate mode while PDPA is deferred.

## Feature channel v2 (C02)

- Client360, MasterSearch, InhouseSystems and export use independent ES256 signing keys and a public pinned trust registry. Only gateway-signed assertions supply user context; peers have explicit method/path permissions. No common-key/unsigned-identity fallback. See `docs/feature-service-authentication.md` for local/EKS provisioning and coordinated rollout. Workflow/Cases workload JWTs and both notification implementation trees are separate and unchanged. The external legacy PIF test adapter is outbound-only with `PIF_SERVICE_KEY_FILE`; that credential must never authenticate feature APIs.

## Case Configuration and Email Template authoring

The two modules have independent role pairs in default and mounted registries.
`database/configuration-authoring-roles.sql` provisions definitions for one
existing tenant without assignments. `POST /api/rbac/authoring-access` verifies
the supplied delegated Entra token and exact existing session, then resolves
current database roles for the requested configuration domain. It does not
accept an actor selector or create a session. Owning APIs enforce draft access
and independent publication. Use the existing Gateway API port and service
prefixes. Email Notification Service needs approved network access to Gateway.


## Portal authentication boundary

Gateway owns confidential PIF TR/EAM browser authentication using fixed route-to-app
mappings and isolated cookies; portal guests never enter Workbench RBAC or sessions.
Keep Workbench authentication and API authority unchanged. Verify portal tokens
independently, enforce each configured origin and CSRF, reject ambiguous paths,
and forward only verified minimal portal identity in a Gateway-signed feature-v2
assertion bound to method/path/query and application, audience pif-service. Reject
legacy portal key/identity headers; keep non-portal PIF legacy routes separate.
Gateway and the feature peers require all six entries in the shared `workbench-feature-trust`
registry. Provision PIF's public entry before releasing any six-entry build. PIF's portal
verifier pins Gateway's public key. The PIF signing Secret serves its outbound Client 360
account contact call. Preserve the existing peers' keys.
PIF owns current tenant/object-ID mapping and business authorization. Tokens and
browser credentials never reach PIF or browser responses. Keep Workflow commands
disabled until their separate JWT/session integration is verified. Configuration
and coordinated registry/Gateway/PIF/portal release gates are documented in
`docs/shared-entra-service.md`.

## RDS IAM database authentication (2026-12-18)

In EKS (`DATABASE_AUTH=iam`) this service signs in as its database's one login, `<prefix>entra_access_role`, with a
15-minute RDS IAM token (AWS Advanced JDBC Wrapper, `iam` plugin); no database password exists in Secrets, values or
env. Sessions run as `SET ROLE <prefix>workbench_rbac_manager` (pool and the RBAC LISTEN connection); the module-access
migration Job runs as the login. `IamDatabase` refuses to start on any other login, database, prefix, TLS setting or session role.
Unset `DATABASE_AUTH` keeps password authentication for local development only.
Platform needs: the pod's IAM role allows `rds-db:connect` on `dbuser:<cluster-resource-id>/<prefix>entra_access_role`, and the pod has
egress to the database cluster. UAT uses EKS Pod Identity (`serviceAccount.podIdentity: true`): the platform owns the account, and an
AWS association links the namespace and account name to the role. Dev and prod use IRSA: `serviceAccount.roleArn` is set, the role's
trust policy names the service account and the hook account `workbench-api-migrate`, and the pod reaches the regional STS endpoint.
In UAT the API and the migration Job run as `serviceAuth.serviceAccountName`, an account shared with shared-entra. `serviceAuth.clients`,
`workflowServiceAccount` and `caseApiServiceAccount` must name the accounts PIF, Workflow and Case API run as. The DBA provisions the login and roles (`database/README.md`, `node database/rds-check.cjs`).
This supersedes earlier notes that database Secrets retain `DB_PASSWORD` or that migrations use the `rds-admin` owner.
