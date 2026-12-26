# Reusable Workflows

Reusable workflows may contain group-voting approval steps. Each invocation owns
its native multi-instance stage and resolves creator exclusion from the original
root case through Case API HTTP. Only the final aggregate approved value flows
through explicit output mappings. Parent overrides cannot change a voting task's
assignee, candidate group, approval group or thresholds. See
[base group voting](group-voting.md).

Publishing a reusable workflow now prepares or flags direct callers for dependency review. A DMN update within a reusable prepares that reusable's draft first; its parents update only after the reusable is explicitly reviewed and published. Existing published callers and executions retain their pins. See [dependency review](workflow-dependency-review.md) for one-draft concurrency, author-edit protection, deferral, Status sorting and optional watch alerts.

## Model

A reusable workflow is an independent definition with type `REUSABLE`. A `MAIN` or another acyclic `REUSABLE` workflow invokes it through a standard BPMN Call Activity shown to authors as **Reusable Flow**. Child BPMN is never copied into the parent and application service-task code does not start a child manually.

## Authoring metadata

The draft Call Activity stores:

- selected reusable workflow definition ID
- selected published version number
- explicit input mappings
- explicit output mappings

Mappings are source/target variable pairs. Empty input or output mapping sets are rejected for a configured Reusable Flow because the parent/child contract must be explicit.

## Publication and pinning

At parent publication, the Workflow Service resolves the selected application child version to its exact Flowable process-definition ID. Executable BPMN uses that ID with `flowable:calledElementType="id"`, and the application persists the parent-version to child-version dependency.

This means publishing child version 2 does not alter a parent already pinned to child version 1. Adopting version 2 requires creating and publishing a new parent draft.

Opening a published reusable definition displays its immutable BPMN in the read-only viewer. Authors can select User Tasks, gateways, sequence flows, nested Call Activities and supported activities to inspect the exact saved settings before deciding whether to create the next editable draft.

## Dependency validation

Before publication, the persisted dependency graph plus the draft's proposed edges are traversed. Self references and direct or indirect cycles are rejected, including:

```text
A -> A
A -> B -> A
A -> B -> C -> A
```

Nested reusable workflows remain valid when the graph is acyclic. Multiple parents may depend on the same reusable version.

## Runtime semantics

Flowable starts the child process at the Call Activity and the parent waits. Declared inputs are copied into the child. When the child completes, declared outputs are copied back and the parent continues. Runtime responses expose both the Call Activity ID and child process instance so the hierarchy remains traceable.

## Acceptance coverage

`ReusableWorkflowAcceptanceTest` proves:

- native child creation and parent wait
- child completion, output mapping and parent resume
- reuse of one child by two parents
- an old parent's child-version pin after a newer child publish
- a republished parent adopting the newer child
- direct and indirect cycle rejection

A reusable child may contain a configured recurring reminder deadline. Expiry deliberately terminates the entire root workflow, rather than resuming a successful parent path; root approved=false is retained. This is a native Flowable terminate-all path compiled by Workflow Service, not a manually started child or changed version pin. See ADR-009 and BusinessCalendarReminderAcceptanceTest.

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.


## Entra user selection (2026-10-05)

Phase 1/2 now supports an opt-in Microsoft Graph user-directory provider in
Workflow Service. It shares DMN selection/validation/runtime contact resolution
with Workflow editor Browse users controls for assignees and notification/reminder
emails. Directory IDs include tenant and object GUID; direct email picking saves
a snapshot, while mapped DMN outputs resolve current contacts at execution.
Configure USER_DIRECTORY_PROVIDER=entra and USER_DIRECTORY_ENTRA_TENANT_ID,
USER_DIRECTORY_ENTRA_CLIENT_ID, USER_DIRECTORY_ENTRA_CLIENT_SECRET on Workflow
Service only. Application Graph User.Read.All and admin consent are required.
Credentials/tokens never enter UI/XML. Defaults/local fixtures, exact version pins,
outbox delivery and existing task authorization boundaries remain. See
[setup, usage and troubleshooting](entra-user-directory.md).
## Overrides for each use (2026-10-06)

Select a Reusable Flow and exact published version, then use **Overrides for this use → Add override**. Select the child element and property, and enter a fixed value or one parent variable reference such as `${creditTaskName}`. Assignee and recipient fields also offer directory selection. Every supported task/activity/event/gateway/sequence-flow label can have a different display name. User Tasks expose assignee, candidate groups, form key, priority and ISO-instant due date; notification/reminder elements expose recipients, exact template key/version and JSON template-data mappings; reminders expose calendar, day/time and test-second settings. Update-case-status activities expose current-step text. Element types, routing conditions, action semantics, decision/call version pins, recurrence counts and end actions are not overridable.

The Call Activity saves JSON entries `{elementId, property, value}` in `app:elementOverrides`. Publication checks element/property membership against the selected child's exact XML, duplicates, values and reserved variables. Flowable's native input mapping resolves supplied parent variables once, when the child starts, into its private `__reusableOverrides` map. Missing/null/blank parent values omit the override and retain the template configuration. Existing explicit input/output mappings are still required. Do not map the reserved snapshot back to a parent or submit it through start/task-completion APIs.

Task-created handling applies the selected task's effective name/assignment through Flowable APIs, including already-published pinned children. It never changes another task simply because both use the same assignment variable. Notification and reminder execution reads the same snapshot. Runtime diagram/history names and **View workflow for this case/execution** show that exact invocation after completion too. **View workflow with overrides** in the parent designer previews literal values and parent-variable bindings before execution. The standalone reusable definition remains the shared template. New behavior for a parent requires a new published parent version; old instances are not migrated. See ADR-011.
