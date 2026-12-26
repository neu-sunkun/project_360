# CDB service

Risk editor catalogues expose only active risk types within the existing AML/tax
and subject scopes. Historical inactive assignments retain their native IDs and
are described separately in `recordedReferences`; remarks edits do not reassign
or clear them. Individual and Joint detail responses expose the stored nullable
account-level `youngInvestor` declaration without deriving an age-based value.

Independent Java21 / SpringBoot4.1.2 application for Centralised Database.
The matching frontend is `workbench_appshell/mfe-cdb`. Browsers use only the
authenticated `workbench_backend` gateway:

`mfe-cdb → /api/cdb/* → gateway → cdb-service:8080 → PostgreSQL CDB/GOLD`

The current phase supports LIVE_OPERATIONS when the separate writer is configured.
Without it the contract remains LIVE_READ_ONLY and create/edit stay disabled.
The owning service supplies server-filtered,
paged account lists, native account/person detail, ID-derived Multiple accounts,
audit History and report previews, plus audited account/associated-record create/edit.
The reusable export service owns report jobs and CSV downloads. CDB provides only
the private read protocol; runtime performs no jobs, DDL or source-link rewrites.

GET /api/cdb/{workspace,accounts,history,reports} and exact account detail/related
paths, editor/lookup/preview/command-status GETs and exact account-create/change
POSTs require gateway v2 ES256 assertions with verified user, cdb audience,
method/path/query binding and a maximum 60-second lifetime. No browser identity
headers establish trust. No general write/import/DELETE channel grant exists.

Local development uses the ignored .env.local. On EKS, the chart builds CDB_DATABASE_URL from
`database.host` and the prefixed `cdb_role` login. The reader selects `cdb_service_reader`,
and the optional writer selects `cdb_service_writer`. Reader transactions are read-only, repeatable-read
and always rolled back. Statements are bound and timeout-limited. Static fields
come from GOLD or approved existing associated-person/DA fallback views; manual
clears stay cleared. Native UUIDs remain the linkage keys, IDs retain leading zeros.

History retains native before/after snapshots, actors, operation IDs and kinds.
Migration/maintenance events are never counted as ordinary business amendments.
Report date boundaries use inclusive Singapore calendar days. No history is invented.

Report previews return canonical filters and a database timestamp cutoff.
Report previews group the matching events by native account ID and display one row
per account number. Pagination and totals count accounts, so an account's events
are never split across pages. The selected event/subject/date criteria still apply
before grouping. Account summaries include
risk additions/removals/replacements, linked-person changes, business-field
before/after values, audit notes, actors, timestamps and original audit references.
Deleted people are resolved from scoped historical snapshots; names available only
through GOLD are explicitly marked current GOLD. No static copies are written.
The History Log requests `/history?grouped=true`, using the same account grouping
with an optional stable paging cutoff. Each described change retains its original
before/after snapshots, audit/operation references, actor and source dates. The
default `/history` response remains event-based for existing consumers.
`cdb-history` export uses the same grouping, descriptions and preview cutoff. It
streams all matching account groups through a cursor, independent of preview paging.
The export service alone
owns queueing, cancellation, CSV escaping, storage, expiry and download authorization.
Exact POST `/internal/reports/{validate,columns,cutoff,count,rows}` endpoints accept
only its service-only, cdb-audience assertions. The separate CDB public trust file
may add the existing export public key alongside gateway/cdb; do not rotate keys
or alter the global five-peer registry. NDJSON streams require a completion marker.

Editor lookups require three trimmed characters and match literal prefixes on
account number, ID/name or dealer code/name. Numeric account-picker input matches
account-number prefixes only. The ordinary account-list text search is unchanged.

Create lookups optionally include `type`. Individual, Joint and Corporate accounts
are filtered by GOLD's exact normalized account categories before paging; typed
account previews reject mismatches as well. Other account families keep their
unrestricted lookup scope. Preview responses include display-only GOLD member
details and the root section's allowed effective static fields. No preview writes
or copies GOLD fields into CDB. The approved mapping014 supersedes mapping013:
corporate registered address resolves from GOLD mailing_address/mailing_postal_code/
mailing_state/mailing_country because company-address data is absent. Address
continuation lines and address type stay empty when
GOLD has no equivalent. Manual overrides, including clears, retain priority;
legacy fallback remains when GOLD has no mailing address. Incorporation country
is not inferred from any address or ID-issuing country.

Apply `database/cdb/014_mailing_registered_address.sql` through the local operator
`database/cdb/apply_company_registered_address.py --migration 014`: it takes a private custom
backup, verifies the previous resolver checksum, compares all local business/audit
table fingerprints in the same transaction and retains function ownership/grants.
Only resolver metadata and the migration ledger change; no data backfill or runtime
DDL is required. The already deployed service/UI read the updated projection.
The previous mapping013 remains in the migration ledger unchanged.

Client 360 reads `/api/cdb/clients/{clientId}/accounts` through the gateway with
verified user context. This bounded projection joins GOLD customer/account keys
to existing CDB roots and returns recorded AML/tax flags and native assignments,
plus GOLD accounts missing their primary CDB profile. It never matches clients by
name or ID text and does not infer trading-account membership from DA numbers.
Existing shared account classifications override GOLD category hints for creation,
including estates. Unconfirmed types stay unconfirmed. No profile or audit writes
occur during card reads; creation remains the ordinary audited CDB editor flow.

Operational writes use CDB_WRITER_DATABASE_URL and the separately granted cdb_service_writer login. GOLD is SELECT-only; audit tables are append-only.
Guard migration012 must be installed by an operator before enabling the writer.
Every save runs SERIALIZABLE with an aggregate revision check, bounded locks,
same-transaction BUSINESS operation, verified actor/reason and GOLD reference fingerprint.
The command UUID is an idempotency key; replay of identical content returns the
existing receipt, while reuse for different content is rejected. Failed validation
rolls back both domain rows and audit entries. Identity/GOLD links are immutable
on ordinary edits; primary creates require a verified existing GOLD account.
Approved associated-person/DA fallback fields require explicit manual intent,
including clears; Use GOLD removes an override without storing a GOLD copy.
The fixed operations-model.json allowlist controls writable columns and references.
No native row deletion is offered for accounts or people. Ancillary assignment
removals retain their before snapshot in audit history.

Use database/cdb/enable_local_operations.py for a private full backup, content
fingerprints, checksum-verified guards and restricted local writer provisioning.
In the cloud, enable the writer by adding the commented `CDB_WRITER_DATABASE_URL` entry to `database.connections`
once the DBA has granted the NOLOGIN `cdb_service_writer` role to the `cdb_role` login. It signs in with an IAM token
like the reader and runs as `SET ROLE cdb_service_writer`; there is no password. Cloud rollout remains operator-owned.
For CI coverage, run the operations suites with a temporary PostgreSQL container:

```bash
python3 scripts/test-operations.py --schema cdb-schema.sql --gold-schema gold-tables.sql --references reference-data.sql
```

Provide a `pg_dump --schema-only --no-owner --no-privileges` export of
`app_meta`, `audit`, `shared`, `individual`, `joint`, `corporate`, `third_party`,
`estate_trustee`, `da_sub` and `ref` from a CDB schema with the operations guards
and registered-address migrations installed. The Gold file should define local
`gold.dim_account`, `gold.dim_account_marketinfo`, `gold.dim_customer`,
`gold.dim_dealer` and `gold.source_publication` tables. The reference file is a
`pg_dump --data-only --no-owner --no-privileges` export of the lookup tables
listed in the script. Supply schema definitions and lookup catalogues only.

The runner creates a `cdb_ops_test_*` database, seeds synthetic account and Gold
rows, and sets `CDB_OPERATIONS_TEST` with separate fixture-only
`CDB_DATABASE_URL` and `CDB_WRITER_DATABASE_URL` logins. It stops the container
after Maven exits. Import `target/site/jacoco/jacoco.xml` into SonarQube.
The live-read checks and loopback browser harness remain separately opt-in via
`CDB_LIVE_READ_TEST` and `CDB_UI_FIXTURE`.

/health is liveness; /ready validates channel pins and SELECT 1 database readiness.
Local Compose uses the existing external Workbench network and loopback4014.
The new private key and public pins live in ignored `.local/feature-auth`.

Build/test with Java21 using `mvnw.cmd test` / `mvnw.cmd package` or the existing
Maven3.9.9/Temurin21 Docker image. Provision once using the packaged
`com.workbench.tools.ProvisionCdbIdentity` operator tool with the existing gateway
public trust JSON and a new CDB identity directory. Existing mismatched or partial
material is rejected rather than rotated. Never log private keys or copy gateway
database/session credentials into this service. Compose fails if pins are absent.

Cloud descriptors follow the independent owning-service chart pattern. The CDB
public trust ConfigMap is separate from the existing five-peer registry. Cloud
deployment and secret provisioning remain operator-owned; no cloud rollout is
part of local deployment.

Use `deployment/dev-deploy.json` to build the CDB image and release it through Neusoft's AWS CodePipeline setup.
Set `database.host`, and `serviceAccount.roleArn` for IRSA or `serviceAccount.name` with `podIdentity: true` for EKS Pod Identity (UAT). Verify the CDB Gold copies, the
`cdb-service-feature-signing` Secret and the `cdb-feature-trust` ConfigMap.
Verify `/ready` after the release.

### EKS workspace readiness

The workspace metadata endpoint requires a signed gateway request and a reachable
CDB service. Its handler does not query the database, but Kubernetes serves
traffic only after CDB's `/ready` probe validates the feature identity, reader
connection and configured writer. The daily-processing CronJob runs independently.

Check the CDB pod and its Service endpoints from the cluster:
```sh
kubectl -n dev get pods -l app.kubernetes.io/name=cdb-service
kubectl -n dev get endpointslice -l kubernetes.io/service-name=cdb-service
kubectl -n dev logs deployment/cdb-service --tail=80
```

- If the pod is running but unready, port-forward the pod to inspect its exact
  readiness response (`kubectl -n dev port-forward pod/<cdb-pod> 18080:8080`,
  then `curl -i http://127.0.0.1:18080/ready`). Confirm the CDB signing key
  matches the `cdb` public pin and the CDB registry trusts the deployed Workbench
  gateway key. For connection errors, check that the Secret uses the CDB-only
  roles and that guard migration 012 is present if the writer is configured.
- For RDS, the chart builds each URL from the RDS endpoint (`database.host`, set by the
  pipeline) with `sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem`. This service image includes the AWS global RDS CA bundle at that path.
  Validate that the deployed image contains the bundle before diagnosing roles
  or database permissions. Keep database passwords and signing keys in their Secrets.
  See [AWS PostgreSQL TLS configuration](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/PostgreSQL.Concepts.General.SSL.html).
- If CDB is ready, check the gateway deploy's `CDB_SERVICE_URL` and the response
  body from the signed-in `/api/cdb/workspace` request. In the shared `dev`
  namespace the chart uses `http://cdb-service:8080`. A proxy connection failure
  can appear as `Service temporarily unavailable` in the browser.

