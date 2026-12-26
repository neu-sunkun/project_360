# Daily processing deployment

Deploy the owning services and Gateway for manual UAT. The scheduler release can follow manual acceptance.

| Owner chart | Worker function | RDS databases |
| --- | --- | --- |
| `services/client360_service` | Gold import from Redshift and Client 360 Gold copy | `gold`, `centralised_address` |
| `services/cdb_service` | CDB copy, daily batch and optional Third Party CSV | `gold`, `cdb` |
| `services/inhousesystems_service` | RWS copy, batch, UTRADE and exports. PDPA copy and batch. | `gold`, `inhousesystems`, `cdb` PDPA reference views |
| `services/mastersearch_service` | Master Search Gold copy | `gold`, `mastersearch` |

## Database and platform prerequisites

1. Use the environment logins and owner-run migrations in the [database guide](../../../database/README.md) and
   [batch SQL inventory](../../../workbench_gateway_api/deployment/gold-refresh/DEPLOYMENT-INVENTORY.md). For UAT use
   `uat_<database>_role` IAM logins and the existing batch and reader role memberships.
2. In `gold`, as `uat_gold_role`, apply `workbench_gateway_api/deployment/gold-refresh/001_job_checkpoint.sql`
   if needed, then `database/daily-processing/001_service_runs.sql`. The first supplies
   `app_meta.gold_refresh_job`. The new migration adds `app_meta.processing_run` and `app_meta.processing_worker`.
   Gold imports still update `app_meta.source_sync`, `gold` tables and `gold_changes`. Workers refresh their
   local copies with `gold_copy.state`: `ca` in `centralised_address`, `gold` and publication metadata in
   `mastersearch`, `gold`/`cdb_daily` in `cdb`, and `gold`/`gold_delta`/`rws_processing`/`pdpa_daily`
   in `inhousesystems`. PDPA reads CDB's `pdpa_reference.completed_publication` and
   `pdpa_reference.joint_holder`, then applies the existing routines to CARS and its audit tables.
3. Update the owner ServiceAccounts' IRSA policies to allow `rds-db:connect` for each database in the table above,
   using its cluster resource ID and prefixed login. Permit workers to reach those database writer endpoints and STS,
   Client 360 to reach Redshift, and Inhouse Systems to reach its RWS S3 bucket. If CDB file delivery is enabled,
   add the existing scoped CDB S3 policy.
4. In each worker namespace provision ConfigMap **`database-ca`**, key **`ca-bundle.pem`**, for verified RDS/Redshift
   TLS. In the Client 360 namespace provision Secret **`gold-refresh-credentials`** with
   `REDSHIFT_HOST`, `REDSHIFT_DATABASE`, `REDSHIFT_USERNAME`, `REDSHIFT_PASSWORD`. The chart defaults to port
   `5439`. Keep each existing API feature signing Secret and trust ConfigMap. RDS authentication uses IAM.

## Manual UAT without schedules

From the project root, build and publish the service worker image through the approved registry pipeline.

```bash
docker build -f services/shared_services/daily_processing/Dockerfile -t YOUR_REGISTRY/workbench-processing:YOUR_VERSION .
```

Build the regular Java service images and the Gateway image for this revision. In each owner chart set
`processing.enabled: true`, `processing.image` to the published worker image (prefer its digest),
`processing.goldHost` to the Gold writer endpoint, and the existing `database.host`, `database.port` and
`rolePrefix` to the environment values. Set `processing.cdbReferenceHost` and `processing.rws.bucket` on
Inhouse Systems. RWS uses `inbound/RWS` and `outbound/RWS`. CDB Third Party CSV defaults to off.
To enable it, include the export definition and SQL in `services/cdb_service/processing/outbound`,
set `processing.outbound.enabled: true` and `processing.outbound.bucket`, and provision the `outbound/CDB` policy.

Suspend the previous batch schedules and check that Jobs from the previous release have finished before switching
the trigger. Deploy the owning services first. Deploy the Gateway with its existing service destinations and feature
trust plus these values.

```yaml
dailyProcessing:
  enabled: true
  mode: service
  allowRuns: true
```

In **Administration → Daily Processing**, an Entra superadmin can run **Gold → Run now**. It publishes Gold,
queues RWS, CDB and both Gold-copy operations, then runs PDPA after successful CDB completion for that publication.
Confirm the four dashboard outcomes, both copy publication markers, and configured file receipts. An individual run
pins the current Gold checkpoint. PDPA requires CDB completion for that checkpoint. Failed, interrupted, and warning
runs in the service ledger are eligible for a recovery preview. Deploy the existing `025_recover_missed.sql` (RWS),
`009_recover_missed.sql` (CDB), and `006_recover_missed.sql` (PDPA) owner migrations. Recovery passes the original run
time and verified current publication to those procedures. Gold recovery publishes Gold on its own.

The dashboard shows new service runs after cutover. Keep old Job logs for pre-cutover history. Workers hold
database locks during execution. A replacement worker records an interruption if its predecessor stopped before
recording a result. The active-chain guard and the existing publication and business locks apply to both trigger types.

## Add automatic scheduling

The optional [scheduler chart](../../database_jobs/README.md) uses a dedicated, pod-bound Kubernetes ServiceAccount
token for each configured schedule. Configure `dailyProcessing.schedulerNamespace` on the Gateway, keep the existing
`serviceAuth.enabled` workload token review, and match the chart's workload audience. The scheduler uses an HTTPS
Gateway origin and accepts a ConfigMap with key `ca.crt` for a private CA. Enable the Gold schedule after acceptance.
Add separate RWS, CDB or PDPA schedules when a separate cadence is intended. Their service functions apply the
same publication and dependency rules as manual runs. Scheduler Job success means the service accepted the request.
Follow processing completion in the dashboard.
