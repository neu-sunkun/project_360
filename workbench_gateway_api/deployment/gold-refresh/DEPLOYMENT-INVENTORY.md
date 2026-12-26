# UAT daily processing deployment inventory

The current handoff is in `outputs/uat-cronjob-handoff-20261223/` under TROP. Extract each archive into its own directory and open its `START-HERE.md`.

| Current archive | Contents | Deployment order |
| --- | --- | --- |
| `01-uat-service-processing.zip` | Processing worker build, Client 360, Master Search, Inhouse Systems, CDB and Gateway API builds and charts, owner SQL, and IAM policy templates | First. Accept manual UAT from Daily Processing before adding a schedule. |
| `02-uat-optional-scheduler.zip` | Authenticated Gateway caller image, Helm chart and UAT settings | Optional. Deploy after manual acceptance. |

Generate the handoff using `services/database_jobs/deployment/Build-UatPackages.ps1 -OutputDirectory <existing-directory>` from the project checkout. Use the [service-owned deployment instructions](../../../services/shared_services/daily_processing/README.md) for platform dependencies and runtime settings.

## Database prerequisites

| Owner | Source in the processing archive |
| --- | --- |
| Gold publication and service ledger | `database/gold-delta/`, `database/gold-client-sources/`, `workbench_gateway_api/deployment/gold-refresh/001_job_checkpoint.sql`, and `database/daily-processing/001_service_runs.sql` |
| RWS and UTRADE | `database/rws/daily-processing/`, the Inhouse Systems Gold gate, and `workbench_gateway_api/deployment/gold-refresh/rws-migrations/` |
| CDB and optional Third Party export | `database/cdb/daily-processing/`, including the customer-category read contract and recovery migration |
| PDPA and CDB references | `database/pdpa/daily-processing/` |

The one-time conversion of three existing CDB profiles has a separate database-owner review and is outside the daily processing handoff. The Workbench frontend and other platform services use their regular release pipelines.

The earlier Job-based packaging source remains available for rollback reference. Current UAT packages use service-owned workers and the optional scheduler chart.
