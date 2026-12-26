# Workflow DLQ recovery and Case status

Phase 1/2 operational extension across Source and the sibling Workbench checkout.
Workflow DLQ recovery uses native Flowable jobs. RabbitMQ notification DLQ replay
and SMTP delivery remain owned by the shared Notification Service.

## Result

- Workbench adds the independent **DLQ recovery** module at
  `/workflow/dead-letters`, asset port 5185. It shows a server-paged list of failed
  steps, their workflow/version, business reference, safe reason, failure count,
  recovery state and Case/Execution links. Filters are Needs attention, Resolved
  and All records. Supervisor Retry resumes an existing unsuspended native job.
- `GET /api/v1/dead-letter-jobs` uses existing application incident/event storage;
  actual retry availability and correlation use Flowable APIs. Historical
  DEAD_LETTERED event membership retains the record during subsequent attempts.
- V10 adds `RETRY_QUEUED` and append-only `RETRY_REQUESTED`. Queueing does not
  resolve the incident. Native success resolves the failed step; another failure
  retains Error and allows a later retry when the job returns to native DLQ.
  Repeated dead-letter occurrences are retained rather than lifetime-deduplicated.
- Execution detail/list status includes unresolved root and descendant incidents.
  `engineStatus` separately describes the actual running/waiting/completed state.
  Another unresolved incident keeps the execution in Error after one job recovers.
- Case API persists workflow `FAILED` and safe `last_error`; UI overlays Error on
  the Case badge without replacing business approval semantics. Successful
  synchronization clears the reason and restores the actual workflow status.
  Queued recovery remains Error. Non-DLQ errors link to Execution Monitor.
- The scheduled Case reconciler performs at most 25 sequential synchronizations:
  ten paged CASE/FAILED HTTP references, five stored errors and ten rotating active
  associations. It verifies the case's current instance before projecting a failed
  reference, advances independent cursors and deduplicates each pass. GETs remain
  read-only. Row locking and `updated_at` comparison reject stale projections.
  Default delay is 15 seconds; larger sets converge across passes.
- Visible UI status refresh runs every 15 seconds. Case list refresh preserves
  server paging and five-call batches; detail refresh preserves selected diagrams,
  zoom and expanded/paged histories. Retry feedback checks the exact selected
  incident rather than assuming a record disappearing from a page means success.

## Implementation files

Workflow Service: `DeadLetterJobController`, `DeadLetterJobQuery`,
`FailedExecutionQuery`, `WorkflowExecutionService`, `ExecutionRecoveryService`,
`ProcessInstanceResponse`, `ExecutionSummaryResponse`, `ExecutionIncidentService`,
`JobFailureIncidentListener`, `DeadLetterJobIncidentReconciler`, and
`V10__dead_letter_retry_state.sql`.

Case API: `CaseApiApplication`, `WorkflowServiceClient`, `WorkflowStateProjection`,
`CaseService`, and `CaseWorkflowReconciler`.

Workbench shared Workflow UI: `DeadLettersPage`, `module/apps/dead-letters`,
`WorkflowError`, `useStatusRefresh`, API types/client, `App`, `CasesPage`,
`CaseDetailPage`, `ProcessPage`, `ExecutionsPage`, styles and module build config.
Registration/deployment: backend module registry, UI proxy, service overview,
Compose, deployment images/values/chart registry and local deployment defaults.

Regression coverage includes native root/child recovery, repeated DLQ failures,
remaining unresolved incidents, Case error persistence/clearing, bounded priority
reconciliation, HTTP contracts, queued/success/error UI feedback and role visibility.
Updated README/AGENTS/HANDOFF, architecture/API/Case/recovery/deployment guides and
ADR-008/ADR-012 in the owning checkouts.

## Verification and local deployment

Final validation: 18 focused Workflow checks passed; Case suite 30 passed and two
infrastructure tests skipped; UI suite 173 passed across 52 files; gateway suite
167 passed with two skips and four existing TODOs. TypeScript, service/module image
builds and both Compose/whitespace checks passed. Eight served Workflow/Email
manifests and JS/CSS hashes passed. The new served DLQ module passed jsdom
mount/unmount/remount using the live read-only list. Local health is UP; both
existing dead-letter cases (7559, 7567) automatically persist workflow FAILED plus
safe error reasons, matching the root executions. Invalid queries return 400 and
unauthorized dummy retry returns 403. See HANDOFF for exact deployment scope.

Browser
rendering could not be verified because the browser-use trusted native pipe bridge
is unavailable; jsdom mount and integrity checks are separate evidence.

No existing failed business workflow was retried for smoke verification. Real
native retry success/failure was covered in isolated acceptance tests. Fix the
underlying cause before using Retry; it does not change workflow configuration or
restart a running process from the beginning. Missing authenticated supervisor
identity or the gateway's internal recovery credential fails closed.

The local update recreates Workflow Service, Case API, Workbench gateway and seven
shared Workflow UI containers with `--no-deps --no-build`. Host, Email, Notification,
database volumes and local environment files are preserved. No commit or push.
