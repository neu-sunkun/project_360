# mastersearch_service

Build baseline: Java 21 and Spring Boot 4.1.2. HTTP startup tests preserve public
liveness and private-channel rejection; JSON compatibility tests pin stored
payload bytes and receipt hashes across the framework upgrade.

The folder uses `_service`; runtime/DNS/Maven/deployment identifiers remain `mastersearch-service`.

Independent mastersearch API extracted from Workbench. The browser still calls the gateway's existing /api URLs.
Feature protocol v2 accepts short-lived, destination/method/path-bound ES256 assertions. Only the gateway may assert a user; worker peers have explicit service permissions. Legacy common-key and unsigned identity headers are rejected. Use TLS/network policy outside local Docker.

## Build and run
Use Java21: ./mvnw test (Windows: run .\mvnw.cmd test), or Docker: docker compose build.
After the operator provisions ignored .env.local and .local/feature-auth/signing.jwk and .local/feature-auth/trust.json: docker compose up -d --no-deps --wait.
Stop only this app: docker compose stop. Do not use down -v or remove shared infrastructure.
Local /health: http://localhost:4012/health; /ready verifies the private key,
the sole mastersearch pool and a read through gold.dim_account.

## Single database and read-only gold access

The application connects only to `mastersearch` through `MASTERSEARCH_DATABASE_URL`.
Search, EAM, totals and exports read local `gold.dim_account`, `gold.dim_customer` and `gold.dim_dealer`.
The copy Job refreshes these tables and `app_meta.source_sync` after a verified Gold publication.
Favourites and history stay in the mastersearch schema. The service rejects a direct Gold connection.

For the current local Docker installation, as the existing database owner:

```powershell
.\database\provision-local.ps1
```

Use the [copy CLI](../../database/README.md#gold-copies-instead-of-postgres_fdw) for the first fill.

For owner-only local parity checks, `database/verify-local.ps1` supports Capture
and Compare modes with a private baseline path. It records hashes/counts only and
does not save searches, mutate consents or enqueue live export jobs.

Each repository is self-contained. Keep existing database/schema ownership, IDs and endpoint contracts. No database migration/copy is required by this extraction.
Client 360 owns the production account-scope SQL, served over the private `/internal/account-scope` endpoint. Start Client 360 first; restart Master Search after changing the shared scope. The test-only predicate is not packaged.
Local orchestration, private-key provisioning and rollback are documented in the Workbench gateway's docs/service-extraction.md.

## Independent cloud deployment

The chart builds the password-free URL from the Aurora endpoint and selects the prefixed `mastersearch_role` IAM login. See [EKS setup](EKS-SETUP.md). Check that the Gold copy Job has completed and that the Client 360 account-scope endpoint and feature keys are ready before rollout.

```bash
kubectl -n dev rollout restart deployment/mastersearch-service
kubectl -n dev rollout status deployment/mastersearch-service --timeout=180s
```
Preserve existing favourites and history. Readiness verifies the local copies.

Read-only operator diagnostics (share error text/key names only, not secrets):

```bash
kubectl -n dev get pods -l app.kubernetes.io/name=mastersearch-service
kubectl -n dev describe deployment mastersearch-service
kubectl -n dev logs deployment/mastersearch-service --tail=100
kubectl -n dev get serviceaccount mastersearch-service
```

## Feature authentication rollout (C02)

Provision `FEATURE_SERVICE_ID`, `FEATURE_SIGNING_KEY_FILE` and `FEATURE_TRUST_FILE`.
Each service must receive a different private P-256 JWK; the public trust registry
must contain exactly `gateway`, `client360`, `mastersearch`, `inhousesystems`, `export`,
`pif-service` (required, but trusted for no operation here) and
no private `d` fields. Never distribute another service's private key or restore the
old common-key fallback. Restart after key changes; credentials are loaded once.
Deploy this build only after pif-service provisioning has added its entry to
`workbench-feature-trust`; a five-member registry fails closed (503).

For local provisioning run the gateway repository's
`scripts/configure-feature-auth.ps1` from the workspace. Build/recreate the five
matching protocol-v2 services together, preserving existing Compose overlays,
database configuration and volumes. For EKS, provision environment-specific
`*-feature-signing` Secrets and the public `workbench-feature-trust` ConfigMap
before the coordinated rollout. Mixed protocol versions cannot authenticate.
The full procedure and permission table are in the gateway repository's
`docs/feature-service-authentication.md`. Database schemas/credentials are unchanged.

## Private PIF directory lookups

Two read-only gold lookups for pif-service mailbox intake. They are under `/internal/pif`, which the gateway never proxies, and return dealer codes only (no names, contacts or client data).

| Route | Response |
| --- | --- |
| `GET /internal/pif/dealers?email=<address>` | `200 {"dealers":[{"code":"T123","kind":"TR","active":true}]}`, or an empty list. Case-insensitive match on `gold.dim_dealer.email`, with the bounded corporate-domain equivalence below. |
| `GET /internal/pif/dealers?trUserId=<id>` | The same minimal dealer response, matched exactly against `gold.dim_dealer.tr_user_id`. Supply either `email` or `trUserId`; both together return `400`. |
| `GET /internal/pif/accounts/{accountNumber}` | `200 {"found":true,"dealerCode":"T123","kind":"TR"}` or `{"found":false}`. `gold.dim_account` joined to `gold.dim_dealer` under the shared `clientdata-eligible` scope. An account number whose eligible accounts have different dealers is ambiguous and returns `found:false`. |

`kind` is `EAM` when the dealer code starts with `E`, else `TR`. Bad input (blank, too long, control characters, not one email address) returns `400`.

`trUserId` is a numeric string of 1–32 characters. Leading zeroes are significant: the synthetic IDs `000007` and `7`
are different. All dealer codes associated with the exact ID are returned, grouped with their existing active status.
The service JWT requirements below apply to both selectors. No user ID, names or contacts are added to responses.

The caller must resolve the TR user ID through an approved identity binding. An Entra object ID, display name,
email local part or arbitrary message-body value is not a TR user ID. This endpoint adds the owner-side lookup;
PIF intake continues its existing email lookup until an authoritative sender-to-TR-user-ID binding is available.

For PIF dealer lookup only, `uobkh.com` and `uobkayhian.com` are equivalent when the entire local part matches
case-insensitively. Both domain variants are grouped by dealer code; a code is active if any matching row is active.
Other domains retain exact matching. Subdomains, domain suffixes, different local parts and plus-tag rewriting are
not equivalent. This lookup rule does not change sender authentication, active-status checks, data or role grants.

Authorisation is the platform service JWT in `X-Service-Authorization: Bearer <token>`. It is minted by the Workbench gateway and verified against its JWKS (`/api/service-auth/jwks.json`). The token needs:
- the configured issuer;
- audience `mastersearch`;
- scope `pif.directory.service`;
- subject equal to the caller's gateway `service` name (`PIF_DIRECTORY_CALLER_SERVICE`, dev `pif-service`);
- a `workload` claim equal to its service account (`PIF_DIRECTORY_CALLER_WORKLOAD`, dev `system:serviceaccount:dev:pif-service`).

The feature-service key is never accepted on these routes. Without complete settings they return `503`, and other routes are unaffected.

Settings come from the environment: `SERVICE_AUTH_ISSUER`, `SERVICE_AUTH_GATEWAY_URL` and `SERVICE_AUTH_TRANSPORT` (`tls` by default, or `mesh`). The dev-only `insecure-http-test` transport also needs `SERVICE_AUTH_HTTP_TEST_NAMESPACE=dev` and `SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS`. The chart sets them from `serviceAuth` in `deployment/dev.yaml`. The gateway must grant pif-service `mastersearch: [pif.directory.service]` in its `serviceAuth.clients`.
