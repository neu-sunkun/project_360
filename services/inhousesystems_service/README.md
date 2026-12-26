# inhousesystems_service

Build baseline: Java 21 and Spring Boot 4.1.2. HTTP startup tests preserve public
liveness and private-channel rejection; JSON compatibility tests pin stored
payload bytes and receipt hashes across the framework upgrade.

PDPA and RWS share one Spring Boot application, repository and deployment.
The folder is `inhousesystems_service`; runtime/DNS/Maven identifiers use
`inhousesystems-service`. This repository retains the former PDPA Git history.

Backend for Regulatory Services in `mfe-inhousesystems`. The browser still calls
`/api/inhouse-systems/pdpa/**` and `/api/inhouse-systems/rws/**` through the gateway.
Feature protocol v2 accepts short-lived, destination/method/path-bound ES256 assertions. Only the gateway may assert a user; worker peers have explicit service permissions. Legacy common-key and unsigned identity headers are rejected. Use TLS/network policy outside local Docker.

## Build and run

Use Java21: ./mvnw test (Windows: run .\mvnw.cmd test), or Docker: docker compose build.
After the operator provisions ignored .env.local and .local/feature-auth/signing.jwk and .local/feature-auth/trust.json: docker compose up -d --no-deps --wait.
Stop only this app: docker compose stop. Do not use down -v or remove shared infrastructure.
Local /health: http://localhost:4013/health; /ready verifies the private key and
both `pdpa` and `rws` pools. Both domains use `inhousesystems-service:8080`.
The RWS daily batch still runs separately through [database jobs](../database_jobs/README.md).

Each repository is self-contained. Keep existing database/schema ownership, IDs and endpoint contracts. No database migration/copy is required by this extraction.
Consent writes, audit and the existing CARS notification outbox insert remain atomic. This service owns the durable outbox dispatcher. It sends committed notification envelopes to the gateway private API; the gateway acknowledges durable inbox-outbox acceptance and never accesses the PDPA database. The local Gold copies remain read-only.
Local orchestration, private-key provisioning and rollback are documented in the Workbench gateway's docs/service-extraction.md.

## Domain boundaries and exports

- `src/main/java/com/workbench/pdpa/` and SQL `pdpa-*` / `pdpaaudit-*` own PDPA.
- `src/main/java/com/workbench/rws/` and SQL `rws-*` own RWS.
- Supply separate `PDPA_DATABASE_URL` and `RWS_DATABASE_URL` restricted connections
  in the ignored `.env.local`. Both target `inhousesystems`: PDPA uses `cars`,
  RWS uses `rws`. Keep their existing restricted roles and independent transactions.
  The explicit local database migration on 28 October 2026 moves the RWS schema
  into the former PDPA database and renames that database; it is separate from
  the earlier service consolidation.
- Shared infrastructure is initialized once. Preserve the Boot4 security exclusions
  and Jackson compatibility configuration.
- The separate shared export worker calls `/internal/reports/{action}` with
  `{reportType,parameters,cutoff}`. Supported report types are `pdpa-audit` and
  `rws-accounts`. Older workers without reportType are routed using the existing
  disjoint action sets; unknown/ambiguous requests fail. Rows remain NDJSON with
  a mandatory completion marker. CSV generation/leases/files stay in sharedservices.
- Gateway and export use `INHOUSESYSTEMS_SERVICE_URL` for RWS. Only PDPA retains a legacy URL fallback.

Run `./mvnw test` with Java21. PostgreSQL integration fixtures opt in using
`JAVA_TEST_DATABASE_URL` and create/drop disposable databases; never point this
at business data. The suite covers both domains' CRUD/audit/revisions/reports,
real Boot4 HTTP report dispatch, streaming, JSON compatibility and private auth.

For the coverage job, run `python3 scripts/test-postgres.py` from this service
directory (Windows: `py -3 scripts/test-postgres.py`). The runner uses Docker
to start a temporary PostgreSQL instance, runs the Maven suite, and verifies
that all four PostgreSQL suites ran and passed. Import the resulting
`target/site/jacoco/jacoco.xml` into SonarQube. A CI runner that already
provisions disposable PostgreSQL can set `JAVA_TEST_DATABASE_URL` and run
`sh ./mvnw -Djacoco.append=false test` instead. The four fixture suites cover PDPA
consent and audit, PDPA notification outbox, RWS acknowledgement, and RWS reports.

## Independent cloud deployment
Use `deployment/dev-deploy.json`, `deployment/chart` and `deployment/dev.yaml`.
The new release/image/ClusterIP name is `inhousesystems-service`.
Helm creates ConfigMap `inhousesystems-service-config` (`WORKBENCH_GATEWAY_URL`) from
`config`. Both URLs use the Aurora endpoint from `database.host` and the prefixed `inhousesystems_role` IAM login.
PDPA selects `workbench_pdpa_writer` and RWS selects `workbench_rws_writer` on separate pools.
Fill the local Gold copies before enabling traffic. Verify
`inhousesystems-service-feature-signing/signing.jwk` and public `workbench-feature-trust/trust.json`. Keep database TLS/CA settings intact.

Cloud cutover: deploy this service and verify both pools/routes first, update and
release gateway/export with `INHOUSESYSTEMS_SERVICE_URL`, then retire the old
PDPA/RWS Helm releases after requests/exports have drained. Existing releases own
their old Service names, so this chart does not try to adopt those objects.
Do not remove database/shared-key Secrets or volumes during retirement.
EKS deployment is operator-owned; local tests do not establish cloud acceptance.

Chart validation:

```powershell
docker run --rm --entrypoint bash -v "${PWD}:/workspace:ro" -w /workspace alpine/helm:3.17.3 deployment/test-chart.sh
```

## Feature authentication rollout (C02)

Provision `FEATURE_SERVICE_ID`, `FEATURE_SIGNING_KEY_FILE` and `FEATURE_TRUST_FILE`.
Each service must receive a different private P-256 JWK; the public trust registry
must contain exactly `gateway`, `client360`, `mastersearch`, `inhousesystems`, `export`,
and `pif-service`, with public keys only. Route permissions are explicit. Inhouse Systems
returns 403 for a valid `pif-service` assertion to its routes. Never distribute another
service's private key or restore the old common-key fallback. Restart after key changes;
credentials are loaded once.

For local provisioning run the gateway repository's
`scripts/configure-feature-auth.ps1` from the workspace. Build/recreate the
matching protocol-v2 services together, preserving existing Compose overlays,
database configuration and volumes. For EKS, provision environment-specific
`*-feature-signing` Secrets and publish all six public keys in `workbench-feature-trust`
before the coordinated rollout. Mixed protocol versions cannot authenticate.
The full procedure and permission table are in the gateway repository's
`docs/feature-service-authentication.md`. Database schemas/credentials are unchanged.
