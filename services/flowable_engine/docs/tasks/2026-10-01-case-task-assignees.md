# Case current-task assignees (2026-10-01)

## Scope and behavior

Phase 1/2 remain current. Case detail shows Task assignment in its summary,
with one labelled field per active parent/immediate-child User Task.
General work (COMPLETE, SUBMIT_INFORMATION, REVIEW, ACKNOWLEDGE) has an editable
Assignee field and explicit Save assignee action. Approval tasks show the
workflow-selected Approver in a disabled field. Legacy tasks without action
metadata retain approval behavior. Candidate-group approvals without a selected
assignee show Not selected and the candidate groups; this is not a typed claim.
No active User Task means no assignment field.

There is no user directory yet: the UI selects from local test-user fixtures and retains existing assignees. The assignment API accepts a nonblank user ID or email of at most 120 characters. This is a runtime assignment, not a new
case owner, not an authentication simulation, and not a published BPMN change.
The change affects only the selected task; subsequent tasks follow their own
workflow assignment configuration. Parallel tasks retain separate fields.

## Contract and persistence

Workbench's injected API client calls Workflow Service through the existing
allow-listed gateway: PUT /api/v1/tasks/{id}/assignee with
{"assignee":"alice@example.test"}. Workflow Service resolves completionAction
from that task's exact executable BPMN, rejects approval/legacy task edits with
409 TASK_ASSIGNEE_READ_ONLY, rejects suspended work with 409 TASK_NOT_ACTIVE,
and returns 404 TASK_NOT_FOUND for absent/completed tasks. Blank/oversized values
return 400. Successful assignments use Flowable TaskService.setAssignee and
return the refreshed TaskResponse. There is no Case API schema or DTO change.

A changed assignment records TASK_ASSIGNED with actor, trace ID, previous/new
assignee and completion action in the same transaction. An identical assignment
is a no-op. Unexpected failures use the existing independent incident boundary.
Case and Process Execution timelines translate assignment events into readable
milestones. Case refreshes task discovery and workflow projection after saving.

## Implementation locations

- Source workflowtask/api/AssignTaskRequest.java and WorkflowTaskController.java.
- Source workflowtask/application/WorkflowTaskService.java.
- Source acceptance/ExecutionHistoryAcceptanceTest.java.
- Workbench frontend/workflow-platform/src/components/CaseTaskAssignee.tsx and tests.
- Workbench CaseDetailPage, api/client.ts, styles.css and both timeline renderers.

## Verification

Verification results are recorded in HANDOFF.md after the checks complete.
Run Workflow Service mvn -B -ntp verify and Workbench Workflow UI npm test plus
npm run build:module. Rebuild workflow-service and affected UI images for local use.

## Remaining limitations

Java domain authorization and directory validation remain deferred. The existing
Workbench gateway provides actor attribution; X-Actor is not service-side
assignment authorization. Approval claims retain the existing test-console vs
Case-page boundary. Reminder schedules remain pinned to task entry and are not
restarted by assignment changes. Existing queued notifications are unchanged.


### Verification and deployment

- Workflow Service Maven verify: 40 tests, 39 passed, 1 PostgreSQL Testcontainers
  check skipped because the disposable Maven container has no Docker socket.
  All seven execution-history acceptance tests passed, including assignment for
  all four general actions, reassignment/audit, input validation, suspended and
  completed task rejection, and explicit/legacy approval protection.
- Workflow UI: 105 tests passed across 36 files, including per-action assignment,
  read-only approvers, unassigned candidate-group approval, save failures,
  no-task hiding and Case save/refresh integration.
- TypeScript and the Case module production build passed. All six shared-source
  UI images and Workflow Service image built and were deployed locally.
- Workflow Service health is UP; served OpenAPI contains the PUT assignment
  endpoint. Gateway task reads succeed. No active approval task was available
  for a live rejection check; rejection is covered by the acceptance tests.
- JS/CSS SHA-384 integrity checks passed for all six served module manifests.
  Both Compose configurations and git diff --check passed.
- Browser automation could not connect (native bridge unavailable/untrusted),
  so rendered visual click-through remains unverified.
- Graphify query provided orientation; both update attempts failed after AST
  extraction without a completed result. This installed CLI does not accept
  --code-only. The code graph may be stale; do not treat it as current evidence.
- No Case API/database migration, staging, commit or push was required.

Next action: refresh Workbench, open a case with an active general task, enter a
user ID/email and Save assignee. A current approval shows its selected approver
with editing disabled. Directory-backed selection and authorization remain future
work, as before.


## Cases list assignment follow-up (2026-10-01)

The Workbench Cases list also displays Assignee using the same
current-task control as Case detail. General work can be assigned/reassigned;
approval/legacy approvers are disabled. Each parallel active task has a separate
field; rows without current tasks leave the Assignee cell blank. The existing Workflow
Service endpoint and audit behavior are reused without backend/schema changes.
Only visible-page cases are synchronized and their active parent/immediate-child
tasks loaded, in batches of at most five. The mobile labelled-card view includes
the same controls. Phase 1/2 and the deferred directory/authorization boundaries
remain unchanged.

Validation: 107 UI tests passed and the Case module production build passed.
Changed UI files: CasesPage.tsx/tests, CaseTaskAssignee.tsx and styles.css in the
Workbench checkout. Existing assignment protection remains service-side.


List deployment follow-up: all six shared-source UI images built and their local
containers were replaced successfully. Served JS/CSS integrity passed on ports
5178, 5179, 5180, 5181, 5183 and 5184; the served Cases bundle contains the new
Assignee / Approver column and No active task state. git diff --check passed.
No backend container or database was changed for this list-only follow-up.
Rendered browser verification remains unavailable. Graphify update produced no
completion output and was interrupted; its current graph is not treated as
verification evidence. No files were staged, committed or pushed.


## Assignee dropdown refinement (2026-10-01)

The Cases list header is Assignee and no-task rows leave the cell blank.
The Case list/detail assignment control omits Selected by the workflow and uses
a dropdown for general tasks, with six local test identities from Workbench
frontend/workflow-platform/src/case/testAssignees.ts. They are Alice Tan,
Bob Lim, Charlie Wong, Dana Lee, Evelyn Goh and Frank Chen, with corresponding
alice/bob/charlie/dana/evelyn/frank@example.test IDs. Existing task assignees not
in the fixture list remain visible and selected. Approval and legacy assignees
are disabled. Blank selections cannot be saved.

This is an assignment-test catalogue, not Entra accounts, simulated sign-in,
a user-directory integration or authenticated task authorization. Workflow
Service's existing general-only assignment command/audit is reused, with no
backend or database changes. Current Phase 1/2 boundaries remain unchanged.


Dropdown verification/deployment: 108 UI tests passed in 36 files. TypeScript,
Case module production build and all six shared-source UI Docker builds passed.
Updated local UI containers started successfully; all six served JS/CSS assets
match manifest SHA-384 integrity. The served Cases bundle contains the test-user
options and no longer contains the removed workflow-selection helper or old
column heading. Workbench Compose validation and git diff --check passed.
Browser rendered verification remains unavailable. No backend/database changes,
authentication accounts, staging, commits or pushes were made.

## Directory follow-up (2026-10-02)

The earlier frontend-only selectable fixtures are superseded by the shared backend
local directory. Historical display labels remain, but Case assignment and DMN user
selection now use the same paged directory API. Local IDs are separate from email;
missing-email users cannot be selected and local-ID assignments are validated. No
automatic reassignment email or domain authorization is added. See
[the local directory guide](2026-10-02-dmn-local-directory.md) and ADR-010.
