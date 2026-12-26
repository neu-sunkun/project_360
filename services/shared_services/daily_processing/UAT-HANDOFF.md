# UAT service-owned daily processing

Use this archive for manual UAT. It includes the worker build, the five Java application builds and charts that support it, and the DBA scripts. The separate `02-uat-optional-scheduler.zip` is for scheduled requests after manual acceptance.

## Database and platform setup

Use UAT's approved RDS endpoints and the `uat_` role prefix. Follow [database provisioning](database/README.md) for the environment's owner logins and memberships. Allow `rds-db:connect` on the indicated cluster resource IDs and logins in each owning application's IRSA policy.

| Application and ServiceAccount | RDS IAM logins | Worker schemas and records |
| --- | --- | --- |
| `client360-service` | `uat_gold_role`, `uat_centralised_address_role` | `gold`, `gold_changes`, `app_meta.source_sync`, `app_meta.gold_refresh_job`, `app_meta.processing_run`, `app_meta.processing_worker`, `ca`, and `gold_copy.state` |
| `mastersearch-service` | `uat_gold_role`, `uat_mastersearch_role` | Local `gold` and `app_meta.source_sync` copies and `gold_copy.state` |
| `inhousesystems-service` | `uat_gold_role`, `uat_inhousesystems_role`, `uat_cdb_role` | `gold`, `gold_delta`, `rws_processing`, `pdpa_daily`, `cars`, `gold_copy.state`, and the CDB views `pdpa_reference.completed_publication` and `pdpa_reference.joint_holder` |
| `cdb-service` | `uat_gold_role`, `uat_cdb_role` | `gold`, `cdb_daily`, `pdpa_reference`, and `gold_copy.state` |

- In the Client 360 namespace, reference Secret `gold-refresh-credentials` with `REDSHIFT_HOST`, `REDSHIFT_DATABASE`, `REDSHIFT_USERNAME`, and `REDSHIFT_PASSWORD`. The default Redshift port is `5439`. Give its source user read access to the Gold dimensions and event facts and the Silver SUBS8 date, add, change, and delete feeds.
- In each worker namespace, create ConfigMap `database-ca` with `ca-bundle.pem` for RDS and Redshift TLS. Provide the usual application feature-signing Secrets and trust ConfigMaps. Defaults for the five builds are `workbench-api-feature-signing`, `client360-service-feature-signing`, `inhousesystems-service-feature-signing`, `mastersearch-service-feature-signing`, and `cdb-service-feature-signing`. Keep the existing `workbench-feature-trust` and CDB's `cdb-feature-trust` configuration.
- Allow each worker to reach its database endpoints and regional STS. Allow Client 360 to reach Redshift. Give Inhouse Systems access to the approved RWS S3 bucket and its `inbound/RWS` and `outbound/RWS` prefixes. Use the [RWS S3 policy](workbench_gateway_api/deployment/gold-refresh/rws-s3-policy.json) as the permission template. If CDB Third Party CSV is enabled, provision distinct [CDB S3 permissions](workbench_gateway_api/deployment/gold-refresh/cdb-s3-policy.json) for `outbound/CDB`. Adapt policy bucket names to UAT.

### Apply the owner SQL

Review the existing UAT schema versions before applying migrations. Keep `\ir` include paths intact and render the canonical roles with `bash database/render-roles.sh uat_` for each SQL file and its includes. Use the DBA process to apply the required files with `psql -X -v ON_ERROR_STOP=1 -f <file>`.

1. In **Gold**, install or verify the Gold source mirrors and change-history contracts in `database/gold-client-sources/` and `database/gold-delta/`. Apply `workbench_gateway_api/deployment/gold-refresh/001_job_checkpoint.sql` if needed, followed by `database/daily-processing/001_service_runs.sql`, as `uat_gold_role`. Apply `database/cdb/daily-processing/000_gold_read_contract.sql` so the CDB read contract exposes `customer_category_code`.
2. In **Inhouse Systems**, follow the [RWS install guide](database/rws/daily-processing/README.md) and [SUBS8 cutover](database/rws/daily-processing/SUBS8.md). Verify the readiness and SUBS8 baseline, then apply `workbench_gateway_api/deployment/gold-refresh/002_inhousesystems_gate.sql`, the `023_utrade_import.sql` and `024_outbound.sql` migrations under `rws-migrations/`, and `025_recover_missed.sql` and `026_gold_reference_retention.sql` under the RWS daily-processing directory.
3. In **CDB**, verify the [CDB batch prerequisites](database/cdb/daily-processing/README.md). Its owner rollout applies the required install and risk migrations, `007_third_party_outbound.sql`, `008_customer_category.sql`, and `009_recover_missed.sql`. Apply `database/pdpa/daily-processing/001_cdb_reference.sql` in CDB.
4. In **Inhouse Systems**, follow the [PDPA install and preview](database/pdpa/daily-processing/README.md). Apply `002_install.sql` and `006_recover_missed.sql` as appropriate, verify the CDB reference contract, and review the cutoff and enabled state.

The shipped workers refresh local copies over TLS connections. For sites still using the former foreign tables, follow the reviewed cutover in the database guide before enabling these workers.

## Build and deploy for manual acceptance

From the extracted root, build and publish the worker image to the approved registry.

```bash
docker build -f services/shared_services/daily_processing/Dockerfile -t REGISTRY/workbench-processing:VERSION .
```

The CDB outbound feature defaults to off. If it is in scope, copy `definition.json` and `export.sql` from `database/cdb/daily-processing/outbound/` to `services/cdb_service/processing/outbound/` before the worker image build, and set `processing.outbound.enabled: true` and `processing.outbound.bucket` on CDB.

Build the five Java release images from their packaged component roots with Dockerfiles defined in `deployment/dev-deploy.json`. Render with their `deployment/uat.yaml` files and the vendor's environment values. For the Gateway image, supply UAT's actual `PUBLIC_URL` and UAT `imageBuild.MFE_KEYS` to configure the bundled module registry.

1. Suspend any older processing schedules, drain active runs, and retain any historical Job records needed for audit.
2. Deploy the four owners with `processing.enabled: true`, `processing.image` set to the worker image, and `processing.goldHost` set to the Gold writer endpoint. Configure each existing `database.host` and `database.port`. On Inhouse Systems also supply `processing.cdbReferenceHost` and `processing.rws.bucket`. Reuse existing service namespaces and trust settings.
3. Deploy the Gateway with `dailyProcessing.enabled: true`, `dailyProcessing.mode: service`, `dailyProcessing.allowRuns: true`, and the verified owner service URLs. Leave `dailyProcessing.schedulerNamespace` empty during a manual-only deployment.
4. As an Entra superadmin, use **Administration → Daily Processing → Gold → Run now**. Verify Gold, RWS, CDB and PDPA results. Gold also queues the Client 360 and Master Search copies. PDPA waits for CDB for the same publication. Verify the copy receipts and the configured RWS and CDB file deliveries.
5. Test a single service run and a recovery preview. Recovery uses the historical missed time and verified current Gold publication from the service ledger. Where applicable, deploy the matching Workbench frontend release to display the new diagnostics descriptions and stages.

See the [worker deployment reference](services/shared_services/daily_processing/README.md) for the service settings. Add the optional scheduler archive after manual acceptance.
