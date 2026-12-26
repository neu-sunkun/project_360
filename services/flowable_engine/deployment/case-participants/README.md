# Case participant backfill

Apply Workflow Service V35 and Case API V20. Workflow Service uses its
existing Case API `case.status.service` workload JWT to deliver each batch.
Case API verifies the recorded workflow association again before applying it.
Coordinate both releases. Mixed versions can deny case-scoped reads or
actions until both services speak the new binding protocol. Stop the old
Workflow writers and dispatchers before starting any v4 Workflow pod. For
pre-V33 upgrades, stop the old pods before V33 to include their final outbox
writes in the migration. Start the new Workflow pods, then replace the
Case API replicas with v4 peers before replaying. The dispatcher waits for
the authenticated v4 capability check and uses a v4-specific delivery
route. Missing or pre-v3 snapshot versions receive HTTP 409. A cached v3
writer gets HTTP 400 and rechecks its own capability endpoint.
V20 keeps historic bindings
and stops revocation on rebind. Run the full rebuild below as a required
upgrade step for every environment that ran Case API V19. EKS never ran
V19. Retain both rollback images and database dumps.

1. From the Case API PostgreSQL database, run
   `psql -Xq -v ON_ERROR_STOP=1 -f bindings.sql > case-participant-bindings.csv`.
2. From the Workflow Service PostgreSQL database, run
   `psql -X -v ON_ERROR_STOP=1 -f backfill.sql` in the directory containing that
   CSV. Keep the CSV with the restricted database run evidence.

On EKS use the existing approved migration-owner roles and CA bundles for
both databases. Workflow replay reads Flowable history and reads, inserts,
and updates participant intents. A full rebuild on Case API also locks
case rows and resets legacy task watermarks.

In local kind both schemas live in `workflow_platform` in the
`workflow-platform-services-workflow-postgres-1` container. Use
`docker exec -i` with `psql` to export the CSV from that database, then copy
the CSV and backfill script into one directory in the container. Use
`docker exec -w <that directory>` to run the second command.

Check queued and retried Workflow deliveries:

```sql
SELECT status, last_error, count(*) FROM application.case_participant_intent
GROUP BY status, last_error ORDER BY status, last_error;
```

After the queue drains, verify Case API rows:

```sql
SELECT role, active, count(*) FROM case_application.case_participant
GROUP BY role, active ORDER BY role, active;
```

The script reports unconfirmed CASE roots and legacy completions omitted per
case. Open tasks use current assignments and candidate links. Closed tasks
use the final historic assignee and named candidates, recorded candidate
groups and the original owner of a delegation. A delegate retains a
completion grant only when a verified canonical actor completed the task.
Backfill uses Flowable's recorded canonical completer on successful
completions. For service-delegated completions, replay also requires a V34
command receipt that verified the actor was the assignee, a named
candidate, or a current group member at completion. Older service receipts
cannot prove that eligibility. Already-delivered permanent grants are
retained by rebuild, so any disputed historical grant requires its own
review. Group membership is checked on each request. Explicit reassignment
hides named and group candidates while retaining Flowable candidate links.
An ordinary claim leaves them visible. An engine release clears the
marker, which otherwise preserves the latest assignee through task end
and history cleanup. The
marker tracks explicit reassignments from this release onward.
A normal rerun adds only previously unseen tasks.

### Review historical service completer grants

Before the EKS rollout, export the service completion receipts from the
Workflow database using the restricted migration runner:

```sql
\copy (SELECT task_id, verified_completer FROM application.delegated_task_command) TO 'service-task-completers.csv' WITH (FORMAT csv)
```

Transfer the CSV to the approved Case API runner. List active permanent
grants from service commands that lack matching V34 eligibility evidence.
This query does not change grants.

```sql
BEGIN;
CREATE TEMP TABLE service_task_completer (task_id varchar(64), verified_completer varchar(80))
    ON COMMIT DROP;
\copy service_task_completer FROM 'service-task-completers.csv' WITH (FORMAT csv)
SELECT p.case_id, p.task_id, p.principal_id
FROM case_application.case_participant p
WHERE p.active AND p.role='COMPLETED_BY'
  AND EXISTS (SELECT 1 FROM service_task_completer d WHERE d.task_id=p.task_id)
  AND NOT EXISTS (SELECT 1 FROM service_task_completer d
                  WHERE d.task_id=p.task_id AND d.verified_completer=p.principal_id)
ORDER BY p.case_id, p.task_id, p.principal_id;
COMMIT;
```

Keep the CSV and query output with restricted evidence. Review listed
grants against task responsibilities and existing service command records.

## Full rebuild

Export fresh bindings and pause history cleanup and other rebuild operators
until delivery drains. To rebuild one case, pass `-v case_id=123` to both
Workflow commands below. Omit it to rebuild all confirmed tasks.

1. In Workflow's database, run
   `psql -X -v ON_ERROR_STOP=1 -v manifest=1 -f backfill.sql` to export the
   inventory of confirmed replay tasks, including known tasks with purged
   engine history, with no outbox changes.
2. Transfer `case-participant-rebuild.csv` to the Case API runner. Run
   `psql -X -v ON_ERROR_STOP=1 -f rebuild-clear.sql` in the same directory.
   This resets legacy V18 watermarks for all confirmed replay tasks,
   including purged tasks. All participant rows are kept so replay can
   reactivate eligible rows and preserve their provenance.
3. In Workflow's database, run
   `psql -X -v ON_ERROR_STOP=1 -v rebuild=1 -f backfill.sql`. Repeat this
   step after a failure. The rebuild requeues reconstructible tasks and
   known tasks with purged engine history. The newer generations reconcile
   existing rows and restore final principals that the old rules deactivated.
4. Wait until PENDING and PROCESSING are empty. Run ordinary backfill again
   and verify it reports `INSERT 0 0` and that participant counts match.

Investigate any SKIPPED count using the status code and case/task/generation
in Workflow's WARN log. Workflow records the Micrometer counter
`case.participant.intents.skipped` once per settled skipped intent. Alert
on any increase through the metrics registry. The Actuator metrics endpoint
can be exposed on a restricted management interface to inspect the counter.
The counter `case.participant.ended.without.history` records delivered
terminal snapshots whose task history was absent. Pause history cleanup
while participant intents are pending so their terminal projections can
be reconstructed.
HTTP 400, case-level 404, and 409 are skipped after eight attempts.
Transport and other errors keep retrying with backoff. HTTP 400, 409, or
a missing v4 delivery route triggers at most one fresh capability check
per dispatch tick. A missing route or unavailable v4 peer retains the
intent for retry without consuming its attempt budget.
Use a targeted rebuild after
correcting the underlying binding or input problem.

Each poll claims up to 32 live tasks first and fills at most eight remaining
slots with backfill tasks. It polls every five seconds and also wakes on
live commits. This lets large historical loads drain in the background.
Retain settled intent rows, which preserve the task generation and
verified completion evidence. V19 cannot reconstruct roots overwritten
before Case API began recording bindings.
