# EKS daily refresh and outbound delivery

For current UAT deployments use the [service-owned daily processing runbook](../../../services/shared_services/daily_processing/README.md).
The `database-jobs` Helm release now contains optional HTTP schedulers. The SQL and shared runtime in this folder
still apply. The previous Job-based manifests, commands and staged packages below are for rollback reference.

| CronJob | Trigger | Work |
| --- | --- | --- |
| `gold-daily-refresh` | 10:00 a.m. Singapore time, Monday–Friday | Imports Redshift and publishes GOLD and its change history. With children enabled, the scheduled Job creates a Gold worker and uses `kubectl wait` before starting RWS and CDB. |
| `inhousesystems-daily-processing` | Gold worker `Complete` and its RDS checkpoint verified | Runs RWS in `inhousesystems`, imports the dated UTRADE file when present, and publishes both RWS files to S3. |
| `cdb-daily-processing` | Gold worker `Complete` and its RDS checkpoint verified | Runs the CDB batch and publishes the Third Party CSV to S3. |
| `pdpa-daily-processing` | Gold coordinator observes CDB Job `Complete` and rechecks the Gold checkpoint | Processes the same GOLD publication in `inhousesystems` using the committed CDB batch and its holder references. |
| `client360-daily-processing` | Verified Gold publication | Refreshes the local `centralised_address` copies |
| `mastersearch-daily-processing` | Verified Gold publication | Refreshes the local `mastersearch` copies |

All six templates start suspended. Enable only Gold after acceptance.

## 1. Prepare the data-plane dependencies

Inventory the current RDS schema versions, FDW definitions, installed batch roles and open batches. Back up the affected databases before owner changes. For a fresh or partially installed environment, work through this order and apply only the missing migrations. The application databases and base domain schemas must already be provisioned.

1. In **gold**, verify `app_meta.source_sync`, the GOLD delta trigger and the `gold_changes` read contract. Use [GOLD delta migrations](../../../database/gold-delta/README.md) and [GOLD client source access](../../../database/gold-client-sources/README.md) for missing prerequisites. Apply `database/gold-client-sources/004_subs8_mirror_columns.sql` and `database/gold-delta/008_subs8_specind2.sql` where the target requires those upgrades. Render and apply `001_job_checkpoint.sql` with the target prefix. Every Job reads Gold as the prefixed `gold_role`. Check the Redshift reader can select the seven GOLD source tables and the four `silver.subs8_*` inputs.
2. Follow [database provisioning and FDW retirement](../../../database/README.md) for each consumer. Verify that the Job can reach each required cluster endpoint and assume its mapped IAM login.
3. In **inhousesystems**, install or verify the [RWS processing package](../../../database/rws/daily-processing/README.md). Follow the [SUBS8 cutover order](../../../database/rws/daily-processing/SUBS8.md) for `021_inhousesystems_subs8.sql` and `022_subs8_identity_evidence.sql`, batch baseline and backlog preview. Apply `002_inhousesystems_gate.sql` and `rws-migrations/023_utrade_import.sql` and `024_outbound.sql` after their prerequisite RWS objects. Apply `026_gold_reference_retention.sql` and follow the [reference retention instructions](../../../database/rws/daily-processing/README.md#monitoring-and-retention) for an existing install. Review the preview, expected business date and empty-feed evidence before enabling RWS.
4. In **gold**, apply `database/cdb/daily-processing/000_gold_read_contract.sql` to expose `customer_category_code` to CDB. In **cdb**, follow the [CDB package](../../../database/cdb/daily-processing/README.md). For a new install, apply `001_install.sql` and `007_third_party_outbound.sql`. For an existing install, bring the risk classifier and outbound functions up to `006` and `007` where needed, then apply `008_customer_category.sql` for the daily batch and Third Party CSV mapping. Verify the chosen projection-version-2 starting checkpoint, recent feed coverage, and expected CDB audit results before enabling CDB.
5. In **cdb**, apply `database/pdpa/daily-processing/001_cdb_reference.sql`. In **inhousesystems**, follow the [PDPA package](../../../database/pdpa/daily-processing/README.md) for `002_install.sql`, the CDB reference copies, read-only preview and approved cutoff/enablement. Verify the Job can read the committed CDB publication. Roll out the Inhouse Systems application for the joint-holder display after the database prerequisites if that release is also in scope.

If this environment has never published the SUBS8 mirrors, the updated importer creates them with the current columns. In that case skip the mirror column upgrade. If a compatible GOLD publication is needed before the RWS/CDB/PDPA owner work can finish, use the **Gold-only bootstrap** in step 3. An existing deployment with compatible publications can proceed directly to coordinated validation.

## 2. Build and deploy

For a Job-based rollback, use the previous batch Helm revision and its matching image. Set cluster endpoints, IRSA
roles, the CA ConfigMap, Redshift Secret and S3 destinations. Use the verified EKS context and namespace for
`$ctx` and `$ns` below.

Confirm EKS admission, registry access, `batch/v1` CronJob time zone support, API/STS/S3/RDS/Redshift networking, private endpoints and Pod/storage capacity before acceptance. The renderer writes only local files. Its output suspends all four CronJobs, so merge the approved Gold enabled state into deployment-managed values before routine reapplication. [Kubernetes CronJob documentation](https://kubernetes.io/docs/concepts/workloads/controllers/cron-jobs/)

## 3. Validate the rollout

### Gold-only bootstrap, when needed

Use this one-time command with the suspended manifest after the GOLD database prerequisites. It publishes a real GOLD snapshot. CDB, RWS and PDPA business processing wait for a later coordinated run. Keep `GOLD_IMPORT_ONLY` scoped to this Job.

```powershell
$seed='gold-bootstrap-'+(Get-Date -Format 'yyyyMMddHHmmss')
kubectl --context $ctx -n $ns create job $seed --from=cronjob/gold-daily-refresh --dry-run=client -o json |
  kubectl set env --local -f - GOLD_IMPORT_ONLY=true -o json |
  kubectl --context $ctx -n $ns create -f -
kubectl --context $ctx -n $ns logs "job/$seed" --follow
```

Confirm the GOLD publication marker and the projection-version-2 run before approving database previews and enabling the downstream controls.

### Coordinated acceptance

Run after the database owner has reviewed and enabled the intended processing. The manual Job can change business data and deliver external files. Keep the existing Gold schedule and any legacy `workbench-gold-refresh` schedule suspended during the handoff. Check for active Jobs from both designs before running.

```powershell
$goldJob='gold-refresh-check-'+(Get-Date -Format 'yyyyMMddHHmmss')
kubectl --context $ctx -n $ns create job $goldJob --from=cronjob/gold-daily-refresh
kubectl --context $ctx -n $ns logs "job/$goldJob" -c coordinator --follow
kubectl --context $ctx -n $ns get jobs -l "batch.workbench/coordinator-job=$goldJob"
$worker='GOLD_WORKER_JOB_NAME_FROM_THE_LIST'
kubectl --context $ctx -n $ns logs "job/$worker" -c refresh
kubectl --context $ctx -n $ns get jobs -l "batch.workbench/gold-job=$worker"
```

- **Gold** publishes three dimensions, account market information, three curated client facts, and four SUBS8 mirrors. The importer checks table counts and fingerprints, and commits all eleven tables, the delta capture and `app_meta.gold_refresh_job` in the same transaction. Verify the DATEPF date separately from the Singapore publication date, and reconcile the three per-day SUBS8 counts and `rws_subs8_contract`.
- **RWS** verifies the named publication before calling its guarded SQL procedure. Review `rws_processing.daily_status`, exceptions and audit. It checks only the exact `inbound/RWS/UTRADE_EIP.csv.YYYYMMDD` key for the Singapore publication date. A confirmed absent file is logged as `NO_FILE`. Verify `outbound/RWS/EIP_clients.csv`, `outbound/RWS/USG_ERPT_FEIPFLG_YYYYMMDD` and receipt `outbound/RWS/_runs/YYYY-MM-DD/published.json`.
- **CDB** runs using the same exact publication. Review `cdb_daily.batch`, held items and audit. A `SOURCE_COVERAGE_UNVERIFIED` result requires review of the latest DATEPF plus CLIADD, CLICHG and CLIDEL coverage. Verify the 54-column UTF-8 file `outbound/CDB/ThirdParty_AllClients_YYYYMMDD.csv` and its receipt `outbound/CDB/_runs/YYYY-MM-DD/published.json`. Its filename uses the Singapore publication date. The receipt captures the separate source business date, run ID and file checksum.
- **PDPA** independently verifies the committed CDB batch for that publication. Check `pdpa_daily.batch`, joint-applicant exceptions and CARS audit. See [PDPA deployment details](PDPA.md).
- **Client 360 and Master Search** each record the verified publication in their own `gold_copy.state`. Confirm both copy Jobs succeed before opening the services to users.

The Gold worker reaches Kubernetes `Complete` before RWS or CDB is created. With PDPA enabled, the scheduled coordinator waits for all of CDB to complete, including S3 CSV delivery. A failed or timed-out CDB Job prevents PDPA creation. The coordinator finishes after it has created the enabled Jobs. Check RWS and PDPA results separately. `WITH_EXCEPTIONS` is a completed SQL batch requiring review. For a Gold-only render, read the scheduled Job's `refresh` container directly.

Then enable Gold only. The five downstream CronJobs stay suspended permanently.

```powershell
kubectl --context $ctx -n $ns patch cronjob gold-daily-refresh --type=merge --patch '{"spec":{"suspend":false}}'
```

## 4. Retries and rollback

- A retry of the same coordinator Job reuses the same Gold worker, checks its terminal state and reads the worker's saved checkpoint. Deterministic child Job IDs avoid duplicate dispatch after a lost API response. An older expected publication is refused when a newer GOLD publication is current.
- Child Job retries reuse the exact Gold namespace, Job identity, microsecond timestamp and Singapore publication date. RWS and CDB SQL receipts protect committed work from duplicate application, and their S3 stages resume from their prepared receipt. A different snapshot targeting an already prepared or delivered publication date requires operator reconciliation. Retrying a failed child manually requires the failed Job's four `EXPECTED_GOLD_*` values and a unique retry Job name. Confirm the exact publication is still current. When recovering PDPA after a manual CDB retry, verify that the retried CDB Job reached `Complete` for that publication before creating PDPA.
- The scheduled Gold Job has a 15-minute starting deadline and allows two retries across four hours, or five hours when PDPA is enabled. The Gold worker has a 165-minute active deadline and a 175-minute wait timeout. The coordinator waits up to 100 minutes for CDB. Both waits watch for a `Failed` condition. Each business child allows two retries within 95 minutes. Monitor worker, coordinator, children, held rows, file receipts and retry Pods. Keep checkpoints and logs through the retry window. Job retention is seven days, with CronJob history settings of three successes and five failures.
- Suspend Gold to stop future dispatch. Identify any active Jobs before switching between batch versions. Inspect committed SQL batches and S3 receipts before cancelling or reversing work. Use the respective owner runbook for guarded reversals and retain checkpoint and delivery evidence. S3 receipts should be kept while a delivery can be retried.

## Offline verification

From this folder, run the renderer tests and the Node tests after installing the locked operator dependencies in `workbench_backend/tools/data-import`:

```powershell
./tests/Render.Tests.ps1
node --test ./tests/kubernetes.test.cjs ./tests/rws-files.test.cjs ./tests/cdb-outbound.test.cjs
```

`tests/integration.cjs` uses a disposable PostgreSQL fixture. Start `postgres:15` under a unique container name with fixture-only credentials `fixture` / `fixture-only`, a dynamically mapped loopback port and `-c cluster_name=gold-rws-fixture`. Pass that port as the only argument to `node ./tests/integration.cjs`.

`tests/Test-GoldWaitCheckpoint.ps1` runs the Gold image and its coordinator in a disposable kind cluster named `gold-wait-handoff`. Load the Gold test image and `postgres:15` into the cluster, then pass its explicit local kubeconfig and the Gold image tag. It publishes synthetic source data through the real importer, verifies the exact committed checkpoint received by RWS, CDB and PDPA, and verifies that a failed CDB Job blocks PDPA. The child fixtures verify the handoff without running production business procedures or S3 delivery. Cluster admission, real credentials and FDWs, S3 permissions, and file publishing are verified during EKS acceptance.
