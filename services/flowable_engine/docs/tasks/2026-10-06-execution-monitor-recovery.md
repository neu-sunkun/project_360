# Execution Monitor failed executions and recovery

Implemented as a Phase 1/2 extension in Source and sibling Workbench.

Source changes: WorkflowExecutionService/Controller/Summary include failed starts
and unresolved root incidents, nullable process IDs and safe recovery metadata;
FailedExecutionQuery projects application incidents and inspects native jobs;
ExecutionRecoveryService serializes/reconciles exact-version recovery and native
dead-letter retries; RecoveryAuthorization authenticates dedicated internal
credentials. ExecutionIncidentService preserves append-only recovery outcomes;
the typed Flowable success listener resolves job incidents only on execution
success. RestartExecutionRequest permits omitted optional confirmation via a
normalized nullable Boolean, verified through real HTTP. StartProcessRequest
preserves valid null variable values.

Case API adds CaseRecoveryAuthorization, accepts failureId through its supervisor
retry command and sends stored case data/correlation through its separate internal
recovery credential. Workflow association updates use the returned original
published version/instance. Flyway V9 adds safe origin/reference/recovery linkage
and an application case-reference lock, without payload or ACT_* manipulation.

Workbench changes: ExecutionsPage Failed filtering/reasons/actions, new accessible
ExecutionRestartDialog, additive typed client contracts, mount-provided roles and
stacked actions. Gateway executionRecoveryGuard follows requireAuth, verifies sup,
discards spoofed credentials and attaches its server credential only to permitted
restart/case-retry requests. The private Case API credential is never forwarded
from the browser gateway. Tests exercise the actual proxy/header path.

Setup: initialize-execution-recovery.ps1 generates/preserves ignored random key
files; Source and Workbench Compose mount them read-only. Both Java services and
gateway fail closed without configured keys. No Entra configuration/env secret,
shared Notification Service edit or publication/migration is required. Original
versions remain pinned; test/API starting inputs must be entered again. Legacy
origins require confirmation or owning-case selection. Failed user actions remain
explicit task-console retries; running processes are never restarted from zero.

Verification: complete Workflow Service suite 82 passed / 1 infrastructure skip;
final real-HTTP/native/concurrency recovery suite 8/8 passed. Complete Case API
suite 24 passed / 2 infrastructure skips. Complete UI suite 167 passed across 51
files, final monitor rerun 6/6 and TypeScript passed. Gateway complete suite exited
successfully with its pre-existing session-limit TODO; focused recovery/dispatcher/
HTTP gateway regression 55/55 passed. Builds passed for both Java services, gateway
and six shared UI modules. Both Compose configurations and whitespace checks pass.

Live checks: Workflow and Case API health UP; PostgreSQL accepted V9; direct and
gateway Failed queries returned 19 records, including 17 rolled-back starts.
Direct restart without its credential returned 403. Authenticated gateway probes
using a nonexistent failure reached the application 404; a nonexistent case retry
also returned 404. These probes did not restart real cases. Seven served manifest/
SRI/mount/unmount/remount checks and four legacy remote integrity checks passed.

Rendered browser QA was not performed; the preceding browser attempt was blocked
by the trusted native bridge. No browser or live-case recovery/notification delivery claim is
made. Existing local auth settings, secrets, unrelated dirty work, dependency
containers and immutable workflow versions were preserved. No commit or push.
See execution-recovery.md and ADR-012 for the operational contract and limitations.
