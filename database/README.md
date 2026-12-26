# Database roles and owner-run SQL

| Path | Contents |
| --- | --- |
| `rds-accounts.tsv` | The RDS accounts table: each database's schemas, owners and NOLOGIN roles |
| `roles.txt` | Canonical database role names |
| `rds-check.cjs` | Generate per-database provisioning SQL, a read-only check, or a schema ownership script for DBA review |
| `render-roles.sh` | Gives owner-run SQL an environment's role names |
| `retire-gold-fdw.sql` | Removes postgres_fdw from a database installed with foreign tables |
| `cutover-sql.sh` | Historical: renamed dev's roles to prefixed names before IAM |
| `gold-delta/`, `gold-client-sources/` | GOLD change history and read checks |
| `rws/`, `cdb/`, `pdpa/` `daily-processing/` | Daily-processing packages (see `services/database_jobs`) |

## RDS IAM authentication: one login per database

UAT and production use one Aurora PostgreSQL cluster per database and **RDS IAM database authentication**. The deployed applications and jobs use no stored Aurora passwords. Redshift retains its own Secret.

- **Each database has exactly one login, `<prefix><database>_role`** (Neusoft's role list), e.g. `uat_gold_role`,
  `uat_inhousesystems_role`. It has `rds_iam`, so it signs in only with a 15-minute token that a pod generates from its
  IRSA role (`rds-db:connect` on `arn:aws:rds-db:<region>:<account>:dbuser:<cluster-resource-id>/<login>`).
- **The login owns its database's schemas** (the first row for each database in `rds-accounts.tsv`), so migrations
  and DDL run as it and new objects belong to it.
- **Every other role is NOLOGIN and granted to the login**: the batch owners (`inhousesystems_batch_role`,
  `cdb_batch_role`) and the privilege roles that used to be separate password logins (`workbench_rbac_manager`,
  `rws_batch_runner`, `cdb_service_reader`, ...). A session that needs a narrower identity selects it with `SET ROLE`,
  so the existing grants, `current_user` checks and triggers keep working:

| Database | Login | Sessions `SET ROLE` to |
| --- | --- | --- |
| entra_access | `entra_access_role` | `workbench_entra_sync` (entra-service), `workbench_rbac_manager` (gateway) |
| centralised_address | `centralised_address_role` | `workbench_ca_reader` (client360-service) |
| inhousesystems | `inhousesystems_role` | `workbench_pdpa_writer`, `workbench_rws_writer` (inhousesystems-service); `rws_batch_runner`, `pdpa_batch_runner` (daily jobs) |
| cdb | `cdb_role` | `cdb_service_reader`, `cdb_service_writer` (cdb-service); `cdb_batch_runner` (daily job) |
| notification_email | `notification_email_role` | `notification` (the service at runtime; migrations run as the login) |
| notification_inbox | `notification_inbox_role` | `workbench_inbox_service` |
| workflow, case_api, pif, exports, mastersearch, gold | `<database>_role` | none: they run as the owner |

Both CDB, and RWS with PDPA on Inhouse Systems, share their database's login: the processing role a session selects
is what separates them.

### EKS applications

Set each chart's `database.host` to the Aurora cluster endpoint and `serviceAccount.roleArn` to its IRSA role.
UAT uses EKS Pod Identity instead: `serviceAccount.podIdentity: true`, with `serviceAccount.name` (the gateway:
`serviceAuth.serviceAccountName`) set to the platform-owned account `uobkh-sg-uat-360portal-<database>-app`, which is associated with
`uobkh-sg-uat-360portal-<database>-eks-app`. The charts then create no account, and migration Jobs share the runtime account. The gateway
and shared-entra share one account. The daily jobs need their own accounts (`services/database_jobs/README.md`).

With IRSA, email derives its ARN from the ECR account and `notification.aws.roleName`. Keep the existing SES, S3, Bedrock
and broker permissions. Configure the role trust policy for the namespace and the exact service account subjects.
With IRSA, the following releases also use a dedicated pre-install/pre-upgrade ServiceAccount, created before the Job.
The IRSA trust policy must allow both subjects for a release.

| Runtime ServiceAccount | Migration ServiceAccount |
| --- | --- |
| workbench-api (or the configured gateway account) | workbench-api-migrate |
| shared-entra | shared-entra-migrate |
| notification | notification-migrate |
| workflow-service | workflow-service-migrate |
| case-api | case-api-migrate |
| pif-service | pif-service-migrate |

For the gateway with service authentication disabled and daily processing enabled, the runtime account is `workbench-api-daily-processing`.

The charts set `DATABASE_AUTH=iam`, the prefix and AWS region. The Java pools use the AWS JDBC wrapper
with verified TLS and the bundled RDS CA. Local development retains password authentication when IAM is unset.
The IAM login owns the schema. Selecting a restricted role controls the normal session identity but the same
login can reset that role. This design does not enforce isolation between workloads sharing the login.

After provisioning, run the migrations and the initial copy Jobs, confirm the expected publication in each
consumer's `gold_copy.state`, and verify readiness and a new connection after token expiry. Stop dispatch and
investigate failed copies before enabling the schedule. Retire obsolete credentials separately after verifying
that no remaining workloads use them.

### Provision a database

For each database, on its cluster:

1. **Create the login** from Neusoft's role list (`CREATE ROLE uat_<database>_role LOGIN`), with no password.
2. **Grant `rds_iam`, create the NOLOGIN roles and grant them to the login.** Generate the SQL, review it and apply it as
   the master user:

   ```sh
   node database/rds-check.cjs uat_ inhousesystems roles | psql -X "$MASTER_URL"
   ```

   It is idempotent. It removes any password from the NOLOGIN roles and grants the login CONNECT and CREATE on its
   database. CDB's writer is created only when CDB edits are enabled.
3. **Create the schemas under their owners** from `rds-accounts.tsv`, then run the owner-run installers as the login.
   Leave the batch schemas and `pdpa_reference` to their installers.
4. **Verify:**

   ```sh
   node database/rds-check.cjs uat_ inhousesystems | psql -X "$LOGIN_URL"
   ```

   The check verifies the login (LOGIN, CONNECT, `rds_iam`), that every other role is NOLOGIN and granted to the login,
   schema owners, and that no other environment role can log in. It rejects unlisted environment roles, unexpected
   application-owned schemas and any `local_gold`/`pdpa_cdb` foreign server. For existing schemas with the wrong
   owner, `node database/rds-check.cjs uat_ <database> owners > owners.sql` produces a transfer script for review.

Use `prod_` for production. Dev can share an instance across the listed databases.

## Gold copies instead of postgres_fdw

Consuming databases no longer read Gold or CDB through postgres_fdw. The
daily jobs keep **local copies** with the same schema, table and column names the foreign tables had, so the business
SQL and the services' queries are unchanged. After each verified Gold publication, each child Job refreshes its
database's copies before its own batch (`workbench_gateway_api/deployment/gold-refresh/gold-copies.cjs`):

| Database | Copies | Refreshed by |
| --- | --- | --- |
| inhousesystems | `gold.dim_account`, `dim_customer`, `dim_dealer`, `dim_account_marketinfo`, `fact_client_*`; `gold_delta.runs`, `account_deltas`, `field_deltas`; `rws_processing.subs8_*`; `pdpa_daily.gold_runs`, `gold_deletes`, `cdb_publication`, `cdb_joint_holder` | RWS and PDPA Jobs (PDPA reads CDB's two reference views as `cdb_role`) |
| cdb | `gold.dim_account`, `dim_customer`, `dim_dealer`, `source_publication`; `cdb_daily.gold_runs`, `gold_fields`, `gold_accounts`, `cliadd`, `clichg`, `clidel` | CDB Job |
| centralised_address | `ca.dim_account`, `dim_customer`, `dim_dealer`, `subs8_datepf`, `source_sync`, `account_deltas` | Client 360 copy Job |
| mastersearch | `gold.dim_account`, `dim_customer`, `dim_dealer`, `app_meta.source_sync` | Master Search copy Job |

- Dimensions and other tables are replaced in full within one transaction: readers see the previous rows until it
  commits. The change history (`account_deltas`, `field_deltas`) is appended by `run_id`.
- A copy the daily-processing installer created keeps its own columns; one the Job creates mirrors Gold's columns and
  indexes. Copies belong to their schema's owner and are granted to the roles that read them.
- `gold_copy.state` in each database records the publication last copied; RWS and PDPA share the inhousesystems set.
- To fill copies outside a Job (first fill, local development):
  `GOLD_COPY_SOURCE_URL=... GOLD_COPY_TARGET_URL=... node workbench_gateway_api/deployment/gold-refresh/gold-copies.cjs <set>...`
  with `DATABASE_AUTH=iam` and `AWS_REGION` on AWS. Sets: `inhousesystems`, `rws`, `pdpa`, `pdpa-cdb` (needs
  `GOLD_COPY_CDB_URL`), `cdb`, `client360`, `mastersearch`.

### Retire postgres_fdw on an existing installation

Fresh installations create no foreign tables. A database installed earlier with foreign tables (inhousesystems, cdb,
centralised_address, mastersearch) is converted once, in a maintenance window with its services and daily jobs stopped:

1. Back up the database.
2. `./database/render-roles.sh uat_ < database/retire-gold-fdw.sql | psql -X "$LOGIN_URL"`. It drops both foreign servers
   and every user mapping with its stored password; turns the batch schemas' foreign tables into empty tables with the
   same columns; recreates functions typed on them (`pdpa_daily.publication`) with their grants; and drops the other
   foreign tables and the views over them, which the copies replace.
3. Fill the copies (the database's daily Job, or `gold-copies.cjs` above), then restart the services.
4. `node database/rds-check.cjs uat_ <database>` confirms no foreign server remains.

## Role names

Every role carries its environment's prefix: `dev_`, `uat_` or `prod_`, e.g. `uat_gold_role`.
Code and SQL keep the canonical names in `roles.txt`. Each environment supplies its prefix once:

- **Charts:** `rolePrefix` in `dev.yaml`, `uat.yaml` and `prod.yaml`. It prefixes every database username and role the
  chart renders.
- **Runtime code:** `DATABASE_ROLE_PREFIX`, set by the charts. It covers CDB login validation, the shared-entra bootstrap
  and the daily jobs.
- **Owner-run SQL:** `render-roles.sh <prefix>` before applying.

`notification` is also a schema name, so `render-roles.sh` never rewrites it; the email chart prefixes it.

## Applying owner-run SQL

Render each included SQL file as well as its entry point, then apply as the database login. For example, render the RWS installation together.

```bash
cat database/rws/daily-processing/00[1-5]_*.sql | ./database/render-roles.sh uat_ | psql "$LOGIN_URL" -v ON_ERROR_STOP=1
```

- **Inbox scripts:** `services/notification_inbox_service/src/main/resources/db/V*.sql` install into the session's schema. Run
  `SET search_path = notification_inbox` first in each environment.
- Render and run `workbench_gateway_api/deployment/gold-refresh/001_job_checkpoint.sql` in Gold, as `gold_role`.
- For the service-owned daily processing release, also apply `database/daily-processing/001_service_runs.sql`
  in Gold as the same owner. See the [service processing deployment](../services/shared_services/daily_processing/README.md).
- Before switching endpoints, migrate existing Inbox, Email, Export and Master Search records and verify counts,
  grants, pending work and rollback backups.

## Dev cutover to `dev_` names (historical)

Dev was renamed to prefixed roles before RDS IAM authentication with `cutover-sql.sh`; that one-off rename is kept for
reference only. Dev moves to the one-login model above like any other environment: provision each database with
`rds-check.cjs ... roles`, retire postgres_fdw, then redeploy.

## Tests

| Script | Needs | Checks |
| --- | --- | --- |
| `test-table-roles.sh` | bash | `roles.txt` matches the RDS accounts table, without exceptions |
| `test-render-roles.sh` | perl | Rendering, and that every role in the repository's owner-run SQL is canonical |
| `test-chart-roles.sh` | helm, node | Every chart's database logins are prefixed and canonical in dev, uat and prod |
| `test-uat-schemas.sh` | helm, node | Dev, UAT and production use the databases and schemas in the RDS accounts table |
| `test-batch-install-roles.sh` | docker, node, perl | Pre-provisioned roles and schema creation by non-admin logins |
| `test-retire-gold-fdw.sh` | docker | `retire-gold-fdw.sql` on an installation with foreign tables, run twice |
| `test-cutover-sql.sh` | docker (optional) | The historical rename cutover, against PostgreSQL 16 |

The Gold copies are tested in `workbench_gateway_api/deployment/gold-refresh/tests/gold-copies.integration.cjs`.
