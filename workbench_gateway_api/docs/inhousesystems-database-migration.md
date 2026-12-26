# In-house systems PostgreSQL consolidation

Requested 28 October 2026. Local migration is authorised; EKS/RDS migration is an
administrator handoff only. Do not apply the new gateway Helm URL to RDS before
its database migration is complete.

## Target layout and connections

| Database | Schema | Purpose / role |
| --- | --- | --- |
| inhousesystems | cars | Existing PDPA consent, audit, outbox; workbench_pdpa_writer |
| inhousesystems | rws | All RWS tables, audit, channel mappings and outbox; workbench_rws_writer |
| inhousesystems | gold | Existing SELECT-only foreign tables to the unchanged gold database |
| inhousesystems | app_meta | Existing PDPA import metadata, preserved without inventing sync times |

The public `/api/inhouse-systems/pdpa/**` and `/api/inhouse-systems/rws/**` routes,
domain/pool identifiers `pdpa,rws`, role names and passwords remain unchanged.
Do not merge the domain transactions or change audit/notification identities.
Gold remains a separate database; its refresh job and connection are unchanged.

Both `PDPA_DATABASE_URL` and `RWS_DATABASE_URL` must explicitly end in
`/inhousesystems` before any TLS query string. Keep each original restricted role.
Do not rely on legacy default `/pdpa` database-name derivation. As of the 29 October
outbox ownership fix, only inhousesystems-service holds these domain URLs. The
gateway no longer needs or accepts PDPA/RWS database pools. See
[outbox ownership](pdpa-outbox-ownership.md); historical cutover steps below describe
the original 28 October migration and are superseded for gateway connectivity.

## Local execution and rollback material

The active runtime was inspected: Docker Compose on `workbench_appshell_default`,
PostgreSQL `workbench_appshell-search-db-1`, port 5435. The local kubeconfig has no
active kind context; older kind notes do not describe the observed runtime.

Migration pauses only the gateway and inhousesystems-service, takes full custom
format backups of PDPA and RWS plus an RWS-schema archive, and compares exact row
counts plus two order-independent row-value fingerprints for every physical
table. No audit rows are regenerated and no consent/RWS records are reimported
from Redshift. Schema ownership, indexes, constraints and grants are restored.

Private backup/configuration/verification material is under
`.local/inhousesystems-migration-20261028/` in this repository. It includes sensitive
database dumps and container/env backups: do not commit or share this directory.
The old RWS database is retained as `rws_pre_inhousesystems_20261028` with database
connections disabled, for rollback. It is not a live writer or application target.
No source database is dropped by this migration.

Local configuration changes:

- `inhousesystems_service/.env.local`: both restricted database URLs retargeted.
- Gateway `.env.rws.local`: RWS URL retargeted and explicit PDPA URL supplied.
  The historical filename remains for existing Compose compatibility.
- Existing service images are recreated without rebuilding unrelated user changes;
  Compose volumes, LAN/auth settings, external services and credentials are kept.

The checkout contained unrelated pending gateway environment changes, so the
actual cutover also uses private `gateway-runtime.override.yml` and
`inhouse-runtime.override.yml` in the backup directory. These preserve the exact
pre-migration runtime environment except the two database URLs. Docker Compose
labels record these files as part of the active launch configuration. Keep them
for restarts/rollback; review unrelated pending source changes separately before
the next normal release. They contain credentials and must not be shared.

Local acceptance: both containers healthy; 21 private read-only HTTP/database
checks passed, including domain reads/audit/report previews. Full table counts
and both value fingerprints matched before and after restart. RWS client rows:
318,479; RWS audit: 508,794; channel mappings: 4; RWS outbox: 0. PDPA consent rows:
52,112; audit: 16; outbox: 5; source-sync metadata: 1. Verification normalized RWS
timestamp rendering to Asia/Singapore in both databases, because the source RWS
database had a Singapore default and PDPA had UTC; stored timestamps were not
rewritten. Separate role access and absence of cross-domain/gold UPDATE grants
were verified. No business writes were fabricated for acceptance.

Before rolling back, pause writers and back up any new inhousesystems writes.
The offline RWS database and pre-change PDPA dump represent cutover-time data;
blindly switching back after new writes would lose those later changes. Restore
under a temporary name, reconcile any post-cutover data, then restore old URLs and
database names during a coordinated maintenance window. Do not run old and new
writers together. Do not remove backup databases/dumps without owner approval.

## EKS/RDS administrator procedure (not executed here)

1. Inventory the exact RDS instance, source database names/owners/ACLs, all clients
   (including pgAdmin, legacy PDPA/RWS releases, gateway outbox workers and scheduled
   jobs), schema dependencies, server/user mappings and active sessions. Confirm
   `inhousesystems` and the destination `rws` schema do not already exist. Confirm
   the instance/parameter policy permits the planned owner-level operations.
2. Prepare an RDS recovery point and verified `pg_dump -Fc` backups of both
   databases, with private handling of FDW mapping credentials. Capture original
   deployment replica counts, Secret versions and connection options. Pause all
   relevant writers and their automatic restarts/reconcilers, drain transactions,
   terminate remaining old sessions as appropriate, then take final backups.
3. Dump `rws` schema from the RWS database using `pg_dump -Fc --schema=rws`.
   Restore into **pdpa** with `pg_restore --single-transaction --exit-on-error`.
   Restore using a role permitted to preserve source ownership and ACLs. If RDS
   requires `--no-owner`, review and explicitly restore ownership/least-privilege
   grants; do not silently substitute superuser privileges. Include any objects
   outside the schema on which it depends; review the archive before restoration.
4. Preserve PDPA's existing gold foreign server and foreign tables. Add only the
   RWS role's required gold user mapping/server/schema usage and SELECT grants,
   copying its approved source mapping privately. Do not overwrite the PDPA
   mapping, grant gold writes, or expose gold passwords. Grant the RWS role CONNECT
   to the consolidated database. Verify its RWS table permissions match the source.
5. While writers remain paused, compare every source/destination RWS table's full
   row counts and value fingerprints, indexes/constraints/ACLs, plus unchanged
   PDPA consent/audit/outbox/metadata. Check restricted-role gold reads. Reconcile
   any mismatch before proceeding.
6. From another database such as `postgres`, with no active PDPA sessions, execute
   `ALTER DATABASE pdpa RENAME TO inhousesystems;`. Archive/disable the old RWS
   database rather than leaving a second active write target. Preserve its backup.
   Do not drop the source immediately.
7. Configure the Inhouse Systems chart to use the `inhousesystems` endpoint and the existing
   `PDPA_WRITER_PASSWORD` and `RWS_WRITER_PASSWORD` keys in `inhousesystems-service-db-credentials`.
   Verify both generated database URLs target `/inhousesystems` with separate logins and verified TLS.
   Keep secret values out of command history and documentation.
8. Apply the subsequent [outbox ownership fix](pdpa-outbox-ownership.md) in its
   documented order: new gateway callback first, then the service-owned dispatcher.
   The gateway chart no longer injects PDPA credentials or a PDPA URL. Restart/reload
   inhousesystems-service and other actual domain clients so their pools use the
   new database name; preserve original replicas, auth mode and release gates.
9. Check readiness for both domain pools, paged PDPA/RWS reads, gold enrichment,
   audit history, report previews and outbox dispatch access. Do not create fake
   business records to test migration. Resume original writers after acceptance;
   monitor errors, permissions and any stale `/pdpa` or `/rws` connections.

Do not change the gold refresh tool's `--gold` action or `CLIENT_DATA_ADMIN_URL`.
Its archived `--pdpa`/`--link-gold` setup/import actions refer to the historical
layout and must not be run against the consolidated store. They are not part of
routine refresh or this migration. Existing RWS initial-provisioning SQL/scripts
are historical setup material, not a way to provision a second live RWS database.

This handoff deliberately requires an administrator to verify source state and
permissions rather than blindly running a destructive cloud migration script.
No RDS, EKS, password, role-name or public API change is implied by local success.
