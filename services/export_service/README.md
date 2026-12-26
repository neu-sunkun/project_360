# export

Build baseline: Java 21 and Spring Boot 4.1.2. HTTP startup tests preserve public
liveness and private-channel rejection; JSON compatibility tests pin stored
payload bytes and receipt hashes across the framework upgrade.

Independent export API extracted from Workbench. The browser still calls the gateway's existing /api URLs.
Feature protocol v2 accepts short-lived, destination/method/path-bound ES256 assertions. Only the gateway may assert a user; worker peers have explicit service permissions. Legacy common-key and unsigned identity headers are rejected. Use TLS/network policy outside local Docker.

## Build and run

Use Java21: ./mvnw test (Windows: run .\mvnw.cmd test), or Docker: docker compose build.
After the operator provisions ignored .env.local and .local/feature-auth/signing.jwk and .local/feature-auth/trust.json: docker compose up -d --no-deps --wait.
Stop only this app: docker compose stop. Do not use down -v or remove shared infrastructure.
Local /health: http://localhost:4015/health; /ready additionally verifies the private key and exports pools.

Each repository is self-contained. Keep existing database/schema ownership, IDs and endpoint contracts. No database migration/copy is required by this extraction.
This service owns the existing leased export queue and CSV volume. Stop the old gateway export worker before starting it. Domain services supply report metadata and NDJSON rows over the private channel; no domain repository/SQL source is imported. Notification delivery uses the unchanged gateway facade.
Local orchestration, private-key provisioning and rollback are documented in the Workbench gateway's docs/service-extraction.md.

The fixed `cdb-history` adapter reads CDB report metadata/count/NDJSON rows from
`CDB_SERVICE_URL` (default `http://cdb-service:8080`). It reuses the preview's
validated filters and cutoff and exports all matching rows. Calls carry only the
export service identity with cdb audience; saved job roles are never forwarded.
CDB's separate public trust file must include the existing export public key.
The shared feature registry and signing keys are independent of CDB. No CDB database
credentials, domain SQL or queue schema changes are needed here.
Preserve the existing export queue and CSV volume on deployment.

New `cdb-history` jobs mark notification delivery pending atomically on successful
completion. The existing signed export-to-gateway callback publishes a CDB report
ready message through the shared inbox service, with the stored job owner and a
typed export download link. Pending delivery retries until acknowledged; the shared
inbox's durable event receipt suppresses duplicate bells, including after dismissal.
Expired CDB jobs are not notified. Master Search and PDPA timing stays unchanged.

New CDB exports are native Excel workbooks. Accounts has one row per account
and links to its entries in Field changes. Field changes lists each before/after
value with its audit note, actor, timestamp and references. Events without field
changes still have a row for their audit details. The streaming writer applies
filters, frozen headings, widths, wrapped text and typed dates/counts. Account numbers and identifiers remain text;
values beginning with formula characters remain literal strings. No descriptions
are reconstructed here: CDB supplies structured audit events and native references.
Legacy CSV downloads and all other export families retain their existing format.

## Independent cloud deployment

Use `deployment/dev-deploy.json`, `deployment/chart` and `deployment/dev.yaml`.
The EKS image uses `deployment/docker/export.Dockerfile`; the local Compose build
continues using `Dockerfile`. Both build from this folder only. The chart exposes
only a ClusterIP Service; keep private endpoints/keys off the browser.

### EKS dev compatibility with the previous backend worker

- `exportStorageMode: ephemeral` uses Kubernetes `emptyDir`, matching the previous
  backend's `/tmp/exports` storage. **Dev does not require a PVC or an
  `EXPORT_CLAIM_NAME` repository variable.** The writable mount is `/app/export-data`.
  CSV files can disappear on pod replacement, just as before; queue metadata stays
  in PostgreSQL. Normal download availability remains one hour.
- Helm creates ConfigMap `export-service-config` from `deployment/dev.yaml` ->
  `config` for service URLs and `database` for the password-free `EXPORT_STORE_URL`.
  The pipeline supplies the Aurora host and port. EKS Pod Identity (UAT) or IRSA grants the pod access to the prefixed
  `exports_role` login in `exports`. Preserve existing jobs before switching stores.
- The EKS image includes the same RDS CA bundle as the backend, and its database
  URL retains `sslmode=verify-full`. Never disable certificate verification.
- The notification callback uses EKS Service `http://workbench-api:4000`, rather
  than local Docker's `backend` alias. Fixed Master Search/PDPA/RWS URLs are in
  the regular values file / ConfigMap. Regulatory reports use the consolidated
  `http://inhousesystems-service:8080`; Master Search uses
  `http://mastersearch-service:8080`. Those services must also be ready.
- `export-service-feature-signing` contains this service's private `signing.jwk`.
  The public `workbench-feature-trust` ConfigMap supplies `trust.json`. Other services
  have different private keys; only the gateway may assert a user. Pipelines do not
  generate a shared feature key. Provision environment-specific keys before rollout.
- Deploy matching protocol-v2 gateway/domain/export builds together, preserving
  database credentials and CSV storage settings. Mixed old/new versions cannot
  authenticate. See the feature-authentication rollout section below.

`configMapName` defaults to `export-service-config`. In EKS the service signs in to `exports` as the database's one
login, `<prefix>exports_role`, with an RDS IAM token from its ServiceAccount's IAM role; the chart references no
database Secret or password. `configSecretName` and `serviceUrls` have been replaced: move ordinary overrides into
`config` in the values file. Local full-URL configuration with a password remains supported.
Optional `EXPORT_MAX_ROWS`, `EXPORT_MAX_BYTES`, `EXPORT_WORKER_DISABLED` and
`CLIENT_DATA_MAX_POOL_SIZE` belong there too. A pod checksum automatically rolls
the worker when public config changes. Passwords, password-bearing URLs and channel keys
are never placed in the ConfigMap. See `../shared_services/EKS-SETUP.md` before the first rollout.
Custom CA mounts remain available via `databaseCaSecretName`;
point a custom database URL's `sslrootcert` to the corresponding mounted file.

### Persistent storage option

For an environment that must retain CSVs across pod replacement, explicitly set
`exportStorageMode: persistent` and `exportClaimName` to a real, pre-provisioned
PVC. This mode still rejects an empty claim. On the EC2 node-group clusters an EBS-backed
(gp3) claim works for one replica, since EBS is ReadWriteOnce and zonal; more than one replica needs
ReadWriteMany storage such as Amazon EFS. Its directory must be
writable by UID `1000680000`, group `0`. The chart never creates/deletes the PVC.
Plan the queue/file migration and stop the previous writer before changing storage.

Validate the chart locally (from this folder; Docker is sufficient):

```powershell
docker run --rm --entrypoint bash -v "${PWD}:/workspace:ro" -w /workspace alpine/helm:3.17.3 deployment/test-chart.sh
```

The private-key bootstrap tests use a fake Kubernetes CLI, not a cluster, and
never access real credentials. From the shared-services repository root, in Bash
with `jq` installed, run:

```bash
bash deployment/test-feature-channel.sh
```

See the gateway's `docs/service-extraction.md` for cutover order and rollback.

## Feature authentication rollout (C02)

Provision `FEATURE_SERVICE_ID`, `FEATURE_SIGNING_KEY_FILE` and `FEATURE_TRUST_FILE`.
Each service must receive a different private P-256 JWK; the public trust registry
must have exactly six entries, `gateway`, `client360`, `mastersearch`,
`inhousesystems`, `export` and `pif-service`, each with a distinct public P-256 key.
An extra or missing entry fails closed. Valid pif-service assertions receive 403
on export routes. Publish the pif-service public key to `workbench-feature-trust`
before deploying this build. The deploy preflight in `services/shared_services/deployment/preflight.sh` also
requires all six peers. Never distribute another service's private key or restore
the old common-key fallback. Restart after key changes because credentials are loaded once.

For local provisioning run the gateway repository's
`scripts/configure-feature-auth.ps1` from the workspace. Build/recreate the
matching protocol-v2 services together, preserving existing Compose overlays,
database configuration and volumes. For EKS, provision environment-specific
`*-feature-signing` Secrets and the public `workbench-feature-trust` ConfigMap
before the coordinated rollout. Mixed protocol versions cannot authenticate.
The full procedure and permission table are in the gateway repository's
`docs/feature-service-authentication.md`. Database schemas/credentials are unchanged.
