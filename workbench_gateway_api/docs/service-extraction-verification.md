# Service extraction and consolidation verification

## PDPA/RWS consolidation — 28 October 2026

- Confirmed both source POMs use Java21/Spring Boot4.1.2; the combined running
  application also reports Boot4.1.2.
- Renamed the PDPA repository to `inhousesystems_service`, preserving its Git
  history/private connections. Copied all 11 RWS-specific domain/resource/test
  files unchanged, added explicit report-type dispatch, and retained separate
  PDPA/RWS transactions and restricted pools.
- Java tests: combined service20, targeted gateway routing/identity/JSON4,
  full shared-export suite11. Total35; zero failures/errors/skips. Database
  writes occurred only in generated disposable PostgreSQL fixtures.
- Helm checks passed for one deployment/service, both pools, retained existing
  per-domain Secret connections and an optional combined config Secret.
  Updated PowerShell orchestration/configuration/probe helpers parse successfully.
- The new combined Compose container is healthy. Four live account-list/lookup
  response fingerprints match their pre-consolidation versions exactly.
  The updated private read-only verification helper passed21 checks, including
  Client360 list/account/profile, Master Search and both regulatory domains.
- All six PDPA/RWS report actions and Master Search completed asynchronous CSV
  generation/download against the combined real HTTP services and an isolated
  export store using no-match criteria. Nonempty/formula-safe CSVs, cancellation,
  ownership and notification retries are covered by the disposable worker fixture.
  No business records/history or real notifications were written for validation.
- Removed the retired local RWS checkout only after those checks. Verified RWS
  history bundle and private rollback settings are retained under workspace
  `.local/inhousesystems-consolidation-20261028/`. The former PDPA Git remote and
  remote Bitbucket repositories were not changed or deleted.
- The gateway and export caller changes compile and pass their tests. Their
  existing running containers remain compatible through the combined service's
  old PDPA/RWS Docker DNS aliases and legacy report-action dispatch; no gateway,
  inbox, UI, database, broker or live export container was replaced.
- Workspace mappings and operating docs now use the combined checkout. Temporary
  fixture containers/volume/env files were removed. No commit/push or EKS rollout
  was performed. Cloud cutover order is in `docs/service-extraction.md`.

## Historical extraction verification — 26 October 2026

The following records describe the original separate-service layout, before
the consolidation above.

## Automated tests

Java21 Docker/Maven runs, with `JAVA_TEST_DATABASE_URL` pointing to a temporary,
isolated PostgreSQL15 test container. All generated fixture databases were removed
by the tests; the temporary container/anonymous volume were removed afterwards.

| Owning build | Tests | Failures/errors/skips |
|---|---:|---:|
| workbench_backend | 67 | 0 |
| client360-service | 9 | 0 |
| mastersearch-service | 13 | 0 |
| pdpa-service | 7 | 0 |
| rws-service | 7 | 0 |
| workbench_sharedservices/export | 7 | 0 |
| Total | 110 | 0 |

Coverage includes gateway startup/authentication/Graph/RBAC/session/notification
tests; private-key and verified-identity checks; spoofed-header stripping; HTTP
body/CSV/Range forwarding; account scope across groups/statuses; EAM dealer matching;
owner-isolated favourites/history; PDPA family CRUD/revision/audit rollback/date
rules; RWS CRUD/report rows; CSV queue ownership/cancel/progress/formula escaping,
expiry and HTTP metadata/row streaming. A 2,103-row remote export fixture checks
the streamed worker path, download HEAD/ranges, completed-download notification
delivery and truncated-stream failure. Callback tests reuse the unchanged gateway
notification classes; no live inbox notifications were injected by these tests.

## Running local services

- All six application images built successfully; gateway and five extracted services
  are running and healthy on the existing Docker network.
- `scripts/verify-feature-services.ps1` passed 22 private, read-only HTTP/database
  checks: readiness; Client 360 list/categories/account/profile; Master Search
  columns/definition/count/EAM; PDPA list/groups/existing consent/audit/report
  preview; RWS list/channels/report preview; export report catalogue.
- Public gateway paths still reject absent/forged browser identity with HTTP401.
  Private callbacks reject calls lacking the server key.
- No active CSV jobs existed at cutover. The old gateway worker was stopped before
  the extracted worker started. The original CSV/PIF named volume identities were
  retained, along with database storage and existing infrastructure containers.
- SHA256 comparison confirmed all 124 source/configuration files in the protected
  gateway notification package and sharedservices/notifications tree are unchanged.
- All six Helm charts rendered successfully using placeholder deployment values;
  the export render supplied a placeholder persistent claim. Nothing was deployed
  to Kubernetes. Local secret files and rollback configuration are Git-ignored.

## Limits of verification

Live PDPA/RWS writes were not used as probes; writes/audit/rollback are covered by
disposable fixtures. Real Microsoft Entra interactive sign-in and EKS traffic were
not exercised. Cloud release requires the new independent services, restricted
configuration/channel Secrets, verified database TLS and persistent CSV storage
described in `service-extraction.md`.
