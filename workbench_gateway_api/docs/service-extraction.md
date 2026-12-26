# Independent client APIs and shared exports

## Ownership and request flow

```text
workbench_appshell (shell + existing MFEs)
  -> same-origin /api -> workbench_backend (Entra/RBAC/session verification)
                         |-> client360_service -> gold + centralised_address
                         |-> mastersearch_service -> mastersearch (read-only gold foreign tables + local presets/history)
                         |-> inhousesystems_service
                         |      |-> PDPA: pdpa/CARS (+ gold foreign tables)
                         |      `-> RWS: rws (+ gold foreign tables)
                         `-> services/export_service -> workbench + CSV volume
                                |-> Master Search / PDPA / RWS private report streams
                                `-> unchanged gateway notification facade -> existing inbox/SSE
```

Each service has its own Maven Wrapper/POM, Java21/Boot4.1.2 entry point
`src/main/java/com/workbench/ServiceApplication.java`, Dockerfile, Compose file,
tests and Helm release descriptor. Build contexts never reach into sibling repos.
The three domain folders are separate local Git repositories; export belongs to the
existing sharedservices repository. Remote repositories/commits are operator-owned.
`360trop-workspace.code-workspace` displays all repositories together.

Repository folders use `_service`. Docker Compose project/service names, network
aliases, Maven artifact IDs and Kubernetes names retain `-service`. Compose pins
its project name explicitly, so renaming the checkout does not create duplicate
application containers. Folder names are not API hostnames.

Public paths, JSON shapes, owner keys, account IDs, verified action-name stamps,
Singapore business dates, PDPA family/applicant/CLOSED rules, audit transactions,
CSV leases/progress/cancellation/expiry and existing notification links are retained.
Gold/CA are read-only. Extraction does not migrate, import, reset or regrant data.

## Where to edit

| Feature | Java package under owning service `src/main/java/com/workbench/` | SQL in `src/main/resources/sql/` |
|---|---|---|
| Client 360 | `client360` | `clientdata-*` |
| Master Search/EAM/presets/history | `mastersearch` | `mastersearch-*`; preset/history DDL remains in `Preferences.java` |
| PDPA/consent/audit/report preview | `pdpa` | `pdpa-*`, `pdpaaudit-*` |
| RWS/acknowledgments/reports | `rws` | `rws-*` |
| CSV queue/files/downloads | `export` in sharedservices/export | `export-schema.json` |

The gateway's `servicebridge/FeatureProxyController.java` maps browser paths to
fixed server URL settings. It forwards bodies/streams and status/download headers,
including Range/HEAD; it does not forward browser identity, bearer tokens, cookies
or service keys. `ServiceChannel` supplies the verified user context and a private
key. Domain services accept no unauthenticated browser calls. Existing Entra/RBAC,
Graph, navigation, workflow, PIF, sample Reporting and notification APIs stay in the
gateway. Sample Reporting retains its existing small synchronous CSV helper.

Common `shared`, `configuration/Database` and `security/User` files in the extracted
services are service-local compatibility snapshots. They are not sibling source
imports. Coordinate changes to the private protocol across the affected services.

Client 360 owns the single production account-scope predicate
`client360_service/src/main/resources/sql/clientdata-eligible.sql`. Master Search
loads it through authenticated `GET /internal/account-scope` during initialization;
its test-only copy is not packaged. Start Client 360 first. Restart Master Search
when changing that shared scope, and test list/categories/search/count/export
together. PDPA and RWS eligibility remain separate domain policies.

## Private configuration

For the existing local installation, run from the gateway repository:

```powershell
.\scripts\configure-feature-services.ps1
```

This reads the running gateway's effective configuration without logging values,
creates an ignored `.local/feature-services/channel.key`, and creates missing
service-local `.env.local` files with only relevant settings. Existing env files
are preserved. It copies the same private key into each service's `.local/service.key`.
After changing credentials/peers, update the owning ignored env files manually;
the provisioning script deliberately does not overwrite them. Compose2.30+ loads
these env files in raw mode. Never publish any of these files to Git/browser builds.

For a fresh checkout, supply these existing restricted connections yourself:

| Service | Required settings |
|---|---|
| Client 360 | `GOLD_DATABASE_URL`, `CENTRALISED_ADDRESS_DATABASE_URL` |
| Master Search | `MASTERSEARCH_DATABASE_URL`, `CLIENT360_SERVICE_URL`; gold is exposed as owner-provisioned read-only foreign tables |
| Regulatory Services (PDPA + RWS) | separate `PDPA_DATABASE_URL`, `RWS_DATABASE_URL`, `WORKBENCH_GATEWAY_URL` |
| Export | `EXPORT_STORE_URL`, `MASTERSEARCH_SERVICE_URL`, `INHOUSESYSTEMS_SERVICE_URL`, `WORKBENCH_GATEWAY_URL`, `EXPORT_OUTPUT_DIR` |
| Gateway | four `*_SERVICE_URL` settings in Compose/Helm and `FEATURE_SERVICE_KEY_FILE` |

Local peer URLs use service DNS on `workbench_appshell_default`; gateway callback
is `http://backend:4000`, domain APIs port8080. Host diagnostic ports are loopback
4011/4012/4013/4015 (PDPA and RWS both use4013). Browser code continues using the gateway on4000 through
the shell; these diagnostic ports are not frontend configuration.

Both notification folders are deliberately unchanged. PDPA inserts the same
`cars.pdpa_notification_outbox` envelope inside its consent/audit transaction;
the inhousesystems-service dispatcher drains it using its own restricted PDPA connection.
It posts the immutable envelope to the private gateway pdpa-notification endpoint;
HTTP failures retry without marking delivery complete. The gateway has no PDPA
database access.
The export worker calls `POST /internal/features/export-notification`; delivery
is acknowledged in its existing queue only after the notification facade accepts
the event. Existing inbox deduplication/receipts preserve retry semantics.

## Build, start and stop locally

The shell, database, Redis, existing inbox/broker and other infrastructure stay
running. These commands manage only the five application services:

```powershell
# From workbench_backend, after configuration is present:
.\scripts\workbench-services.ps1 -Action Build
.\scripts\workbench-services.ps1 -Action Start
.\scripts\workbench-services.ps1 -Action Status
.\scripts\verify-feature-services.ps1
.\scripts\workbench-services.ps1 -Action Stop
```

Startup order: Client 360, Master Search, Regulatory Services, gateway, export. Stop reverses
that order. Supply `-GatewayComposeFiles` if your gateway uses additional LAN/local
overrides; the default preserves this installation's inbox client override.
Stop an existing monolith gateway before the first `Start`: never run its old
export worker alongside the extracted export worker. Drain active exports first.
The CSV named volume remains `workbench_appshell_exportdata`; the queue stays in
the existing Workbench database. Do not remove volumes or start duplicate writers.

For a change to one service, enter its folder and run:

```powershell
.\mvnw.cmd test
docker compose build
docker compose up -d --no-deps --wait
```

Only that service is replaced. Linux Maven command: `./mvnw test`. Java21 is required;
Docker builds use Maven/Temurin21. PostgreSQL integration tests opt in through
`JAVA_TEST_DATABASE_URL` pointing to a disposable test PostgreSQL administrator;
they create/drop generated fixture databases. Without it those tests are skipped.
Do not point them at business data. Live verification uses read-only calls, not
consent writes, export enqueue or search-history writes. Actual Entra browser
sign-in and EKS rollout require separate environment acceptance.

## Reusing shared exports

Browser modules still submit `POST /api/exports` with the existing `reportType`
and `parameters`, then use job status/cancel/download APIs. Public calls require
the normal gateway identity; clients cannot supply SQL, a destination URL or recipient.

The domain implements `reports/DomainReport` and serves private POST actions at
`/internal/reports/{validate,columns,cutoff,count,rows}`. Requests contain
`{reportType,parameters,cutoff}`; metadata responses contain `{value}`. The
combined Regulatory Services application dispatches `pdpa-audit` and `rws-accounts`
to separate domain adapters. Older worker requests without reportType remain
compatible through disjoint PDPA/RWS action values. Rows use NDJSON
`{"row":{...}}` frames and must finish with `{"complete":true}`. The worker fails
truncated streams instead of marking a partial file complete. Register a fixed
report key/URL/version in export's `ReportAdapters`, and add contract/row/CSV tests.
No export component imports another service's repository or database credentials.
Optional export-local `ReportDefinition` beans remain supported.

## Cloud deployment and rollback

Every new service has `deployment/dev-deploy.json`, its own image and Helm chart.
Provision each `<service>-config` Secret with its restricted database URLs and fixed
peer URLs, and the shared `workbench-feature-services` Secret with `channel.key`.
These are ClusterIP-only APIs. Protect the server channel with private networking,
network policy and TLS as appropriate to the deployment; never expose internal
paths/keys through the shell. No secret is generated by Helm.

For RDS, retain verified TLS in database URLs. Set `databaseCaSecretName` to the
Secret containing the CA bundle, mounted under `/run/secrets/database`, and point
`sslrootcert` to that file. Export dev explicitly uses ephemeral CSV storage,
matching the previous gateway; persistent deployments explicitly select persistent
mode with an existing `exportClaimName`. Retain the chosen mode, permissions and
required downloads during cutover.

PDPA and RWS deploy together as `inhousesystems-service`. The chart builds separate database URLs
using the passwords in `inhousesystems-service-db-credentials`. Point both Gateway and Export at
`INHOUSESYSTEMS_SERVICE_URL` and verify RWS requests and reports before retiring any old release.
Only PDPA retains a legacy URL fallback. RWS daily processing runs from the `database-jobs` release.

Release domain services first (Client 360 before Master Search), verify `/ready`,
drain/stop the old gateway export writer, switch the gateway's configured private
URLs/key, then start export against the same queue and CSV storage. The gateway
Helm values/template contain the new peer URLs and private key mount. Notifications,
frontend/MFEs and database grants are independently retained. Do not deploy only
the gateway image without the feature releases and Secrets.

Local rollback image: `workbench-backend:pre-service-extraction-20261026`.
Before rolling back, stop the extracted export worker. Restore that retained image
as `workbench-backend:local`, then recreate only gateway `api` with `--no-build`
and the same existing Compose overrides. Keep all database/CSV/PIF volumes. Stop
the four domain services if rolling back completely. Never run old/new export
writers together. The ignored `.local/service-extraction-originals-20261026`
contains the pre-extraction feature source/tests, including uncommitted work;
`.local/feature-services/pre-cutover-container.json` records the original runtime.
