# PIF workflow integration assessment

Assessed 5 November 2026 against the current Source Workflow/Case APIs and Java
pif-service. This is source analysis; the integrations below have not been enabled.

The requested business flow is Awaiting Review → Awaiting Acceptance → Completed.
Returned for Correction is a review branch that must return to review after a
corrected submission. Completion currently depends on client acceptance only;
EAM acknowledgment is a separate event. Per-order PIF references are independent
of the linked Workflow Case number and remain stable through every step.

| Action | Existing capability | Current integration |
| --- | --- | --- |
| Link a PIF order to a workflow | Case API `POST /api/v1/cases` starts the workflow selected by request-type configuration; PIF stores case ID, Case number and process instance ID. | PIF's `WorkflowClients.createCase` still uses legacy actor headers and does not implement the active Gateway/JWT/session contract. |
| TR approves or returns an order | Workflow `POST /api/v1/tasks/{id}/complete` advances the selected user task with variables; BPMN routes the next step. | PIF persists the decision before calling `completeVerifyTask`, but this adapter lacks the current authenticated user/session/service path. Portal commands intentionally remain disabled. |
| EAM accepts a notice | PIF verifies firm, immutable notice/version and order, then records append-only EAM acceptance and audit once. | `PortalService.accept` makes no Workflow call. EAM membership alone does not authorize an existing Workflow task. EAM acceptance must not complete the client's step. |
| Client accepts an order | Workflow can advance a properly authorized task; internal BPMN activities can update Case status. | PIF Client is a static preview. It has no acceptance API, recipient authentication, persisted receipt or Workflow correlation. A public acceptance link cannot directly use protected task completion. |

The engine primitives are available, but the three portal actions are not wired
end to end. Workflow task completion checks independently verified Entra identity,
the exact active Workbench Gateway session, current Case visibility and task
authority. Machine JWTs or caller-supplied actor headers do not replace these checks.
Current PIF app sessions are not automatically Workbench Gateway sessions.
The existing PIF editor also rejects edits to RETURNED orders. A corrected
resubmission needs an explicit, revision-checked transition back to review; a new
status label does not implement that transition.

Relevant owning sources are Source's `CaseController`, `WorkflowTaskController`,
`WorkflowTaskService`, `WorkflowCaseAccessFilter`, `DelegationEntraFilter`,
`WorkflowStateProjection` and `InternalActivityDelegate`; pif-service's
`WorkflowClients`, `OrderService`, `PortalService` and `PortalNoticeRepository`;
and PIF_Client's `src/App.tsx`.

Before implementing, define the BPMN review/correction/client-wait steps and bind
each order to its exact Case, process, task and saved notice/version. TR actions
must use the supported Gateway/user-session path. External EAM/client actions need
an explicitly authorized adapter with narrowly scoped receipt-to-workflow authority;
the existing protected task APIs must not be weakened or impersonated. A client
link needs recipient/notice/version binding, expiry, replay protection and durable
acceptance evidence. Record a receipt before advancing Workflow, with idempotent
retry so a downstream outage cannot lose acceptance or advance twice. All browser
API calls must pass through Gateway. Case status should follow the workflow result,
not be patched independently to simulate task completion.

V12 adds only presentation references/stages and a nullable client-completion marker.
It implements no client acceptance command, authenticated client evidence, BPMN
change, Workflow callback or automatic completion after EAM acknowledgment.
The local sample script explicitly simulates client completion; it creates no real
Workflow Cases, sends or genuine client acceptances.

Local release impact: one additive PIF migration, then its backend and affected
portal images. No new cloud resource, origin, Secret, timer or service dependency.
For a future deployment with separate migration and serving logins, provision
the runtime's required view/counter/function privileges through the existing
database-owner process. Local serving currently uses its existing database owner.
