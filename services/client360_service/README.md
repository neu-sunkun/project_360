# client360_service

Build baseline: Java 21 and Spring Boot 4.1.2. HTTP startup tests preserve public
liveness and private-channel rejection; JSON compatibility tests pin stored
payload bytes and receipt hashes across the framework upgrade.

The folder uses `_service`; runtime/DNS/Maven/deployment identifiers remain `client360-service`.

Independent client360 API extracted from Workbench. The browser still calls the gateway's existing /api URLs.
Feature protocol v2 accepts short-lived, destination/method/path-bound ES256 assertions. Only the gateway may assert a user; worker peers have explicit service permissions. Legacy common-key and unsigned identity headers are rejected. Use TLS/network policy outside local Docker.

## Build and run
Use Java21: ./mvnw test (Windows: run .\mvnw.cmd test), or Docker: docker compose build.
For CI coverage, set `JAVA_TEST_DATABASE_URL` to a disposable PostgreSQL instance
with a fixture user that can create and drop databases. The account, history and
contact integration tests create their own databases and seed synthetic
`ca` and Gold records. SonarQube imports `target/site/jacoco/jacoco.xml` from that run.
After the operator provisions ignored .env.local and .local/feature-auth/signing.jwk and .local/feature-auth/trust.json: docker compose up -d --no-deps --wait.
Stop only this app: docker compose stop. Do not use down -v or remove shared infrastructure.
Local /health: http://localhost:4011/health; /ready additionally verifies the private key and centralised_address pool.

Each repository is self-contained. Keep existing database/schema ownership, IDs and endpoint contracts. No database migration/copy is required by this extraction.
Local orchestration, private-key provisioning and rollback are documented in the Workbench gateway's docs/service-extraction.md.

## Independent cloud deployment

Use deployment/dev-deploy.json and deployment/chart with deployment/dev.yaml. Build context is this folder only. The pipeline sets `database.host` (the RDS endpoint) and the chart builds the centralised_address URL from it; set `serviceAccount.roleArn` (IRSA), or `serviceAccount.name` with `podIdentity: true` (EKS Pod Identity, UAT), for the prefixed `centralised_address_role` IAM login. Fill the local Gold copies in `ca`, then provision client360-service-feature-signing (signing.jwk) and the public workbench-feature-trust ConfigMap (trust.json) through your secret manager. The chart exposes only a ClusterIP Service. Do not expose internal endpoints or server keys to the browser; use private networking/TLS. See the gateway docs/service-extraction.md for cutover order and configuration.

## Feature authentication rollout (C02)

Provision `FEATURE_SERVICE_ID`, `FEATURE_SIGNING_KEY_FILE` and `FEATURE_TRUST_FILE`.
Each service must receive a different private P-256 JWK; the public trust registry
must contain exactly `gateway`, `client360`, `mastersearch`, `inhousesystems`, `export`
and `pif-service`, with no private `d` fields. Never distribute another service's private key or restore the
old common-key fallback. Restart after key changes; credentials are loaded once.

For local provisioning run the gateway repository's
`scripts/configure-feature-auth.ps1` from the workspace. Build/recreate the
matching protocol-v2 services together, preserving existing Compose overlays,
database configuration and volumes. For EKS, provision environment-specific
`*-feature-signing` Secrets and the public `workbench-feature-trust` ConfigMap
before the coordinated rollout. Mixed protocol versions cannot authenticate.
The full procedure and permission table are in the gateway repository's
`docs/feature-service-authentication.md`. Database schemas/credentials are unchanged.

### pif-service in the shared trust registry

Provision the `pif-service` public key in the shared `workbench-feature-trust` ConfigMap
(`trust.json`) before deploying this build. The pipeline preflight and runtime loader
require the same six entries. `/ready` and authenticated routes return `503` when the
registry is missing a required entry or contains an unexpected entry.

## Private account contact lookup

`GET /internal/accounts/{accountNumber}/contact` is a service-only route in `AccountScopeController`, next to
`/internal/account-scope`; the gateway never proxies it. It returns
`200 {"found":true,"accountNumber":"000123","clientName":"...","email":"..."}` (`email` may be `null`) or
`{"found":false}`.

- **Number:** the account number (`ca.dim_account.account_number`) is trimmed and then matched exactly, so leading
  zeroes count. Blank, longer than 80 characters or containing control characters returns
  `400 {"error":"Enter an account number of 1 to 80 characters"}`.
- **Query:** `ClientRepository.contact` reuses the account detail query (`clientdata-detail_select.sql`) under the
  shared `clientdata-eligible` scope, so `clientName = coalesce(c.name, a.account_name)` and
  `email = coalesce(c.email, a.email)`.
- **Ambiguity:** rows that disagree on customer, name or email return `found:false`.
- **Fields:** nothing else is returned.

The route is authorised over feature protocol v2. The only permission for it is `pif-service` → `client360`,
`GET /internal/accounts/{accountNumber}/contact` (one path segment), and the assertion carries no user.
