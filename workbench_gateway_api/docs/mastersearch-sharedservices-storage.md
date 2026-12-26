# Master Search and shared-services database ownership

Local cutover completed 29 October 2026. No EKS/RDS change was made.

## Final table ownership

All tables remain in `public`; their IDs, data, indexes and deduplication history
are preserved.

| Database | Table | Only application owner |
| --- | --- | --- |
| mastersearch | master_search_favourites | mastersearch_service |
| mastersearch | master_search_history | mastersearch_service |
| sharedservices | workbench_notifications | shared inbox service |
| sharedservices | workbench_client_notification_receipts | shared inbox service |
| sharedservices | workbench_case_notification_receipts | shared inbox service |
| sharedservices | workbench_workflow_watches | shared inbox service |
| sharedservices | workbench_workflow_review_receipts | shared inbox service |
| sharedservices | workbench_inbox_outbox | shared inbox service |
| sharedservices | export_jobs | shared export service |

The inbox and export services are independent components in `workbench_sharedservices`.
They use separate logins, even though they share one database. This is not a merge
of their builds, transactions, files, notification streams or worker lifecycles.
Database administrators retain their normal administrative access.

## Service connections

- Master Search: `MASTERSEARCH_DATABASE_URL` points to `mastersearch`, using
  `workbench_mastersearch_service`. The application pool is now `mastersearch`;
  readiness checks `gold,mastersearch`. Gold retains its separate read-only URL.
- Export: `EXPORT_STORE_URL` points to `sharedservices`, using
  `workbench_export_service`, which owns only `export_jobs`. Its existing CSV volume
  and report-provider APIs remain unchanged.
- Inbox: `INBOX_DB_URL` points to `sharedservices`; the existing
  `workbench_inbox_service` role owns the other six tables. Its key, routes, broker
  users, queues and durable inbox receipts are preserved.
- Gateway: no Master Search, notification or export storage URL/password is
  present. Shared mode rejects those pools even if stale URLs are supplied. It
  calls owning-service APIs; production Compose supplies a shared inbox URL, and
  Helm now requires the actual deployed shared inbox URL/key Secret. Its old
  workflow-watch schema migration hook has been removed. Remaining gold/RBAC
  settings, Entra/session checks and private channel authorization are unchanged.

Historical gateway SQL implementations remain for isolated compatibility tests;
they are unreachable in shared mode and have no credentials in the deployed app.
Do not deploy a gateway without its shared inbox configuration.

### Notification intake and migrated backlog

Gateway client notification intake calls authenticated shared inbox
`/api/v1/inbox/enqueue-client`. Sharedservices validates the payload, records the
same deterministic event ID and canonical request hash in the moved outbox, and
returns only after committing. The gateway no longer runs that outbox's SQL or
broker publisher. Its shared-mode condition disables the old publisher/repository.

The shared dispatcher claims with `FOR UPDATE SKIP LOCKED`, respects unexpired
leases, recovers expired leases and retries failures. It delivers through the
existing inbox operation/receipt transaction and then marks the outbox row
published. Lost acknowledgements repeat the same ID; conflicting reuse returns
409. Clearing notifications retains receipts and published outbox identities, so
retries cannot resurrect dismissed notifications. Existing RabbitMQ intake from
other producers remains active; this change does not alter queue identities.

## Local backups, runtime and acceptance

Private material is in `workbench_backend/.local/workbench-split-20261029/`:
the full original Workbench archive, two destination archives, SHA-256 archive
checksums, frozen per-table counts/two row-value fingerprints, original workload
definitions, new role credentials and exact-runtime Compose overrides. These files
contain secrets or user data; do not commit/share the directory.

The old database is retained as `workbench_pre_split_20261029` with connections
disabled. There is no active `workbench` database. Keep it until rollback retention
is approved; do not restart clients against it. Gold and inhousesystems were not
migrated or renamed by this operation; gold refresh scheduling is unchanged.

Verified before and after restart: 4 favourites, 46 history rows, 18 notifications,
9 client receipts, 7 intake-outbox rows; the other receipt/watch tables and export
queue were empty. All nine full-table value fingerprints matched. Empty active
tables were migrated too; they were not deemed redundant. All four components are
healthy and all 21 existing private read-only service checks passed.

The new roles are non-superusers without CREATEDB/CREATEROLE. PUBLIC database and
schema privileges were revoked at the targets. Master Search cannot connect to
sharedservices; inbox/export cannot connect to mastersearch. PDPA/RWS/gold reader
roles cannot connect to either target. Inbox cannot SELECT export_jobs and export
cannot SELECT inbox tables. Live sessions belong only to the expected owners.
Gateway's inherited historical env-file storage values were explicitly blanked.

Local runtime overrides preserve the prior auth/UI/volumes/broker settings while
changing only selected images and storage settings. Compose labels record their
paths. Keep them for normal restart until the next coordinated release reconciles
any unrelated pending source settings; never blindly deploy unrelated changes.

## EKS/RDS administrator handoff (not executed)

Do not push to `dev` expecting an automatic database migration: its pipeline can
deploy code, but it does not perform this data/role migration. Coordinate a window.

1. Inventory all actual source tables/constraints/consumers and pending jobs.
   Confirm exactly the intended nine tables, and that the new target names are
   unused. Capture source ownership/ACLs, workload replica counts and Secret
   versions. Take an RDS recovery point and verified private logical backups.
2. Pause gateway, Master Search, export and inbox writers/consumers (including
   legacy replicas and any reconcilers that would restart them). Keep brokers,
   queues, files and other business databases intact. Drain or stop active exports
   without resetting their jobs/leases. Take final frozen backups/fingerprints.
3. Create `mastersearch` and `sharedservices` on the intended instance. Create
   dedicated restricted Master Search/export roles with credentials in the secret
   manager; reuse the existing inbox role/password. Do not copy local passwords.
4. Use `pg_dump -Fc` with explicit `--table=public.<name>` selections for each
   target. Restore to empty destinations using `pg_restore --single-transaction
   --exit-on-error`; if restoring without owners/ACLs, explicitly reassign them as
   listed above. Review dependent objects and restore version compatibility.
5. Revoke PUBLIC CONNECT and schema privileges. Grant only the intended roles
   CONNECT/USAGE; give Master Search ownership of its two tables and export
   ownership of export_jobs (its startup ALTERs require ownership). These two
   services need public-schema CREATE for their existing initialization code.
   Give inbox ownership of its six tables. No gateway or domain-service grants.
   Preserve database-admin access for operations. Verify actual cross-role denials.
6. Compare every destination table's counts and full value fingerprints against
   the frozen source, including empty tables, receipts, job/principal metadata and
   outbox lease state. Use the same time zone for source/destination comparisons.
   Preserve pending events and export files. Do not fabricate business writes.
7. Update private deployment settings, preserving host/port/TLS/key values:
   - `mastersearch-service-config`: add `MASTERSEARCH_DATABASE_URL` for the new
     restricted role/database; retain GOLD_DATABASE_URL and remove the old store URL.
   - Export values now use database.name `sharedservices`, database.user
     `workbench_export_service`, Secret `sharedservices-db-credentials`, key
     `EXPORT_DB_PASSWORD`. If the deployment uses configSecretName instead, update
     its EXPORT_STORE_URL directly. Do not rotate unrelated credentials.
   - Shared inbox: INBOX_DB_URL targets sharedservices, with its existing role and
     password file. Apply both `db/V1__inbox.sql` and `db/V2__client_outbox.sql` as
     owner before starting the new jar; applying to restored tables is additive.
   - Gateway: set `sharedInbox.url`, `sharedInbox.secretName`, `sharedInbox.secretKey`
     in its deployment values. They must identify the deployed shared inbox API and
     its existing private gateway key (not an assumed feature-service key). Keep
     TLS/private routing policy and matching key mounts. No database credentials
     for the moved stores may remain, including envFrom/old env-file overrides.
8. The gateway descriptor now uses `database.endpointOnly=true`; its local pipeline
   understands this as host/port lookup from rds-admin only, with no Workbench
   database/login provisioning. Update any independent external deployment helper
   to understand that descriptor, or inject database.host/port explicitly through
   the approved Helm process. Never let a first-deploy helper recreate Workbench.
9. With the old gateway dispatcher stopped, start the new inbox against the moved
   tables, then Master Search/export, then the new gateway. Restore original
   replica counts. Verify private readiness, API reads/preferences/history,
   reports, inbox summary/watch/read/clear permissions, queue age and duplicate
   receipt behaviour. Check sessions/role privileges match the new ownership.
10. Once accepted, archive the source database offline rather than leaving another
    active write target. Refresh monitoring, dashboards, connection inventories and
    backup coverage for both new databases. Watch job leases and consumer backlog.

Rollback requires pausing all affected writers again and reconciling any new
target writes with the source snapshot before switching back. Do not blindly
restore older data or run old/new consumers concurrently. Source backups and
receiver deduplication receipts must stay together. Do not drop the original
database or backups without owner approval.
