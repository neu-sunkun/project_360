# Daily Processing

Open **Administration → Daily Processing**. Entra administrators can view recent runs, error diagnostics and freshness. Superadmins can request a manual run. The gateway applies these permissions to every endpoint and records the verified actor on accepted requests.

## Local Windows

Run `scripts/Register-DailyProcessingMonitor.ps1` as the same signed-in Windows user who owns **Workbench Gold Refresh (Local)**. Add `compose/compose.daily-processing.yml` last to the current gateway Compose files, keeping the existing overlays and authentication. Replace the gateway and the Workbench shell. The monitor runs when that user is signed in. It uses the existing local runner configuration, with read-only connections for status checks. The gateway sees only two dedicated mounts, a write-only-in-purpose request directory and a read-only status directory. It has no access to the Docker socket, private operator settings or working logs.

The original weekday schedule still starts the Gold chain at 10:00 Singapore time. RWS and CDB run after Gold and PDPA runs after CDB. A manual Gold request runs the same chain or resumes an unfinished same-day chain. Individual manual runs use the existing RWS, CDB or PDPA job for the current eligible publication, with the same SQL guards and exclusive lock. CDB includes its outbound stage. The monitor sends no automatic refresh requests.

The page shows the latest eight runs per job. Older local entries are reconstructed from existing runner logs and may show an unknown outcome. **View log** explains the recorded diagnostic codes and shows the failure stage when available. Expand **Recorded messages** to see the original safe codes, exit results and routine names. Raw logs stay in `.local/gold-refresh-logs` on the operator host. An expired request needs to be submitted again.

The local monitor takes a Windows named-pipe lock before publishing status or claiming requests. A duplicate launch exits and Windows releases the lock when the owner exits. The CDB and PDPA runners retry temporary connection failures up to two times before they call a database procedure. An execution failure is recorded for recovery against the verified publication.

## Recover missed processing

An Entra superadmin can open the recovery preview on a failed, interrupted or exception run. The preview shows the missed run time, the verified current Gold publication and any later successful run. Confirmation uses that publication. Request a fresh preview if it changes before submission. The workers recheck it when they start and use the normal database locks.

Gold recovery refreshes only Gold when the prior successful publication precedes the missed run. RWS uses unconsumed events up to the missed publication's business date and leaves accounts with newer source events for normal processing. CDB checks the missed window, skips accounts already decided by a later batch and records independent recovery results. PDPA uses the pending-event ledger and current CDB prerequisite. A consent updated after the missed run requires review before PDPA recovery proceeds. An already covered recovery performs no business writes. The run history records recovery at its actual execution time.

Recovery is for database processing. An original RWS or CDB delivery needs its original prepared artifacts and delivery receipts. A current export cannot represent a missed historical file.

Install `database/rws/daily-processing/025_recover_missed.sql`, `database/cdb/daily-processing/009_recover_missed.sql` and `database/pdpa/daily-processing/006_recover_missed.sql` after the earlier daily processing migrations. Locally, restart the idle Windows monitor after updating its script. In EKS service mode, the owning service workers run these procedures. The previous Job-based mode uses package images containing `recover.cjs`.

## EKS service-owned processing

Use the [UAT deployment runbook](../../services/shared_services/daily_processing/README.md) to install the run
ledger and deploy the workers with Client 360, CDB, Inhouse Systems and Master Search. Set the Gateway's
`dailyProcessing.enabled` and `dailyProcessing.allowRuns` to `true` with `dailyProcessing.mode: service`.
**Run now**, history, logs and recovery use the service ledger. The Gateway does not need access to Kubernetes Jobs.
The optional scheduler can be added after manual acceptance.
To receive failure-stage diagnostics from new service runs, release the matching worker, Gateway and frontend images.

**Recover missed processing** in service mode uses the failed, interrupted, or warning run's original start time
from that ledger. Pre-cutover Kubernetes Job history remains with the previous Job-based deployment.

## Legacy EKS rollback

Deploy the four existing CronJob templates and their runner prerequisites using the [Gold refresh package](../deployment/gold-refresh/README.md). If this is the first rollout with the page, build the Gold runner with this revision so its diagnostic marker can identify a successful publication before any downstream Job exists. Previously deployed runners can use a retained downstream Job's pinned checkpoint instead.

Deploy the gateway and Workbench shell with the following Helm settings:

```yaml
dailyProcessing:
  enabled: true
  mode: eks
  jobsNamespace: YOUR_BATCH_NAMESPACE
  allowRuns: true
```

Use the namespace that hosts the four jobs. The Helm Role binds the gateway ServiceAccount in that namespace. Keep the batch workloads in a dedicated namespace where possible. Job creation and Pod-log permissions are scoped by namespace in Kubernetes RBAC. Use `allowRuns: false` for read-only access. The API uses a projected token and the Kubernetes CA, and submits only Jobs copied from the four named CronJob templates. A downstream run must match a completed Gold checkpoint. PDPA also requires a completed CDB Job for that checkpoint. The existing database locks and publication checks remain authoritative if an automatic run races a manual request.

Job logs are read from retained Pods belonging to the selected Job. The UI shows Kubernetes reasons and recognized runner error codes. Configure Job retention in the CronJob templates to match the required UI history. There is no additional credential to deliver to the browser.

## Freshness interpretation

Local Gold, Master Search, RWS, CDB and PDPA read their last committed data markers. In EKS, the Gold and downstream cells use completed Jobs and the pinned Gold publication. Master Search checks its own Gold view and Entra uses its directory sync status. Sources without a trustworthy refresh marker display **No marker**. A current database can coexist with a job warning or an outbound delivery error, since the batch may already have committed its data.
