# Multiple-instance approval: current behaviour and wishlist

2026-10-22 update: RBAC group selection and shared Workflow/Cases live invalidations
are now implemented and locally deployed in the [RBAC/live extension](workflow-cases-live-rbac.md),
with explicitly approved scoped deployment gates. Wishlist items 2
and 6 and the local-only descriptions below are historical. No automatic
escalation, policy-owner alert or immutable snapshot rewrite was added.

As of: 21 October 2026. This describes the initial group-voting implementation
and its subsequent local enhancements within the existing Phase 1/2 platform.
Wishlist items below are proposals, not implemented features or approved scope.

## 1. What this feature does

A workflow author can configure an approval step that needs decisions from
several people in an approval group. The author sets how many approvals are
needed and how many rejections are needed.

When a case reaches that step, the system creates **one individual approval
task for each eligible group member**. Everyone can respond independently.
The system combines those decisions into one result for the approval step.

This differs from a shared group queue, where one person claims and completes
one shared task. Group voting counts distinct people's decisions.

An approval step finishing does not necessarily finish the whole case. The
workflow continues along its configured route and may have more steps.

## 2. What the workflow author configures

In the workflow designer, configure the User Task as follows:

| Setting | Example | Meaning |
| --- | --- | --- |
| Task purpose | Approval task | People approve or reject at this step. |
| Approval mode | Group voting | Create individual tasks and combine their decisions. |
| Approval group | Example approval group | Supplies the possible approvers. |
| Approvals required | 2 | Two distinct approvals approve the step. |
| Rejections required | 1 | One rejection rejects the step. |

The settings are saved in BPMN and compiled into native Flowable parallel
multi-instance tasks when the workflow is published. Existing published versions
and running workflows retain their published settings.

Changing group membership is separate from publishing workflow settings. The
local group catalog is loaded at service startup, and eligible membership is
captured when a case actually reaches the approval step.

## 3. What happens when the case reaches the step

1. Find the original business case through the native root CASE reference,
   including when the approval step is inside a reusable child workflow.
2. Read the original case creator through Case API. User-supplied workflow
   variables cannot replace this identity.
3. Load the selected approval group and check members against the directory.
4. Exclude the case creator and members who cannot be confirmed as eligible.
5. Check that both thresholds are achievable and cannot leave all decisions
   exhausted without a result.
6. Save a snapshot of the eligible members for this particular approval step.
7. Create one individual task per eligible member, or pause the step if its
   requirements cannot be met.

The snapshot fixes who may respond at that invocation. Later catalog changes
do not silently replace approvers on an active step. Separate cases and repeated
invocations have separate snapshots and decision counts.

## 4. How approval and rejection thresholds work

**The first threshold reached decides the step.** Remaining unfinished tasks
are cancelled once the result is decided. Their owners no longer need to act.

### Example A: two approvals, one rejection

Suppose five eligible people have individual tasks. Approvals required is 2;
rejections required is 1.

| Decisions received | Approvals | Rejections | Result |
| --- | --- | --- | --- |
| Approver A approves | 1 | 0 | Approval remains in progress. |
| Approver B approves next | 2 | 0 | Step approved; remaining tasks are cancelled. |

Alternatively, if Approver B rejects after A approves, the first rejection meets
the rejection threshold. The step is rejected immediately.

### Example B: two approvals, two rejections

With five eligible people and thresholds of 2 approvals and 2 rejections:

| Decisions received | Approvals | Rejections | Result |
| --- | --- | --- | --- |
| Approver A approves | 1 | 0 | Approval remains in progress. |
| Approver B rejects | 1 | 1 | Approval remains in progress. |
| Approver C approves | 2 | 1 | Step approved. |

If Approver C rejects instead, the counts become 1 approval and 2 rejections,
and the step is rejected.

Once a threshold is reached, a later attempted response cannot reverse the
result. Simultaneous decisions are serialized under the same stage lock; the
first committed decision that reaches a threshold determines the result.

### Configuration checks

For `N` eligible approvers, `A` approvals required and `R` rejections required:

```text
1 <= A <= 100
1 <= R <= 100
A <= N
R <= N
A + R <= N + 1
```

The last rule prevents a possible deadlock. With two eligible people, a 2/2
policy could end with one approval and one rejection and nobody left to respond.
A 2/1 policy works: both must approve, while either person's rejection rejects.

The initial implementation uses fixed counts. Percentage thresholds, weighted
decisions and mandatory approval from specific subgroups are not supported.

## 5. Creator exclusion and insufficient approvers

**The original case creator cannot approve or reject their own case.** This
applies even when they belong to the selected approval group.

For example, a group contains Approver A and Approver B, and two approvals are
required. If A created the case, only B remains eligible. The system pauses the
step instead of accepting one approval or allowing the creator to respond.

Other reasons for pausing include an unavailable/unverifiable group, creator or
directory, too few eligible members, and thresholds that could deadlock.

While paused:

- A non-voting wait task keeps the workflow at the approval step.
- The UI shows that approval is paused and provides the reason.
- Thresholds are not reduced automatically.
- No replacement approver or escalation group is chosen automatically.
- There is no automatic policy-owner notification or background recovery.

### Existing manual recovery

A user with a validated Entra supervisor (`sup`) role can use **Change approval
group** in Cases / Review approval for a paused step, select a configured group
and enter a reason. The same group can be selected after its local membership
has been corrected and reloaded.

Recovery is allowed only for the exact active paused task, while the stage is
blocked and has no recorded decisions. The system repeats creator, directory
and threshold checks. Both original thresholds remain unchanged.

A valid replacement creates the individual approver tasks and removes the wait
task atomically. The existing execution audit records the actor, reason and full
before/after evidence as `GROUP_VOTING_GROUP_CHANGED`. An invalid replacement
leaves the paused step unchanged.

This permission is an application supervisor role. It does not establish an
organisational seniority or higher-authority escalation policy.

## 6. What users see and can do

| Viewer | What is visible | What they can do |
| --- | --- | --- |
| Assigned approver who still needs to respond | Group, approvers, counts, member decisions and their own Case approval form | Approve or reject their own task, with an optional comment. |
| Case creator or another authorised case viewer | Group, approvers and approval progress | View progress; no approval form for another person's task. |
| Approver who has already responded | Their recorded decision and remaining progress | Cannot submit another decision for that step. |
| Validated supervisor viewing a paused, vote-free step | Paused reason and Change approval group action | Select a valid configured group and provide a reason. |

Case access still follows the existing application access rules. Group membership
itself grants no Workbench role or case access.

The assignment display consolidates members under **Approval group - group
name**, followed by **Approvers**. Progress uses wording such as:

```text
Approval in progress · 0 / 2 approvals · 0 / 1 rejections

- Approver A: Awaiting approval
- Approver B: Awaiting approval
```

Completed member decisions show Approved or Rejected. Unfinished members after
the step is decided show No longer required. A partial rejection does not mean
the entire step is rejected unless its rejection threshold has been reached.

## 7. Decision protection and audit

- Every decision requires an independently validated Entra identity matching
  the assigned member. UI visibility flags do not grant decision authority.
- The member's directory availability is checked again when they respond.
- Each member can submit one decision per stage. Duplicate or late submissions
  cannot increase the counts twice.
- An optional approval comment can contain up to 2,000 characters.
- Individual decisions cannot be claimed, reassigned or availability-delegated
  to another person. A supervisor cannot vote as another member.
- Votes are append-only. The stage snapshot, member/task links, decision,
  aggregate result, native task changes and execution audit use the existing
  transactional model. A downstream command failure rolls back the decision.
- Only the combined stage result sets the workflow's `approved` variable.
  Individual partial decisions do not overwrite the shared result.

Application persistence uses `approval_vote_stage`, `approval_vote_member` and
`approval_vote`. V17 creates the application tables; V18 protects recorded votes
against update, delete and truncation. Engine operations use public Flowable
APIs; services do not manipulate Flowable tables directly.

## 8. Where the local groups are maintained

The current catalog is an operator-managed local JSON file:

```text
C:\Projects\WorkflowSystem\Source\.local\group-voting\groups.json
```

Each entry contains:

| Field | Purpose |
| --- | --- |
| `id` | Unique stable group key beginning with `local-`. |
| `name` | Group display name shown for selection. |
| `members` | Distinct canonical Entra identities, including tenant and user object IDs. |

The file is ignored by Git and mounted read-only into Workflow Service at
`/run/config/approval-groups/groups.json`. It is read at startup: editing it
requires a Workflow Service restart through the normal deployment procedure,
retaining all existing overlays and mounts.

The catalog supports up to 100 groups and 100 configured members per group.
Names and email addresses cannot substitute for identity keys. Real member IDs
must remain outside tracked configuration. Local groups do not create Entra
groups or implement the future RBAC group-management page.

## 9. Notifications, refresh behaviour and current limits

### Implemented today

When the existing case notification integration is enabled, task creation and
assignment can generate an **Approval required** bell notification for the
assigned approver. The inbox is persisted, and the existing shared Workbench
bell receives updates through its authenticated SSE connection.

Cases approval progress still uses periodic reads; the voting progress query
refreshes every five seconds while voting information is relevant. The proposed
general shared event channel has not been implemented or connected to Cases.

### Known gaps

- Finishing approval does not currently generate a completion/result bell
  notification for the case creator. This was confirmed in the local runtime;
  task-assignment notifications were delivered, but no creator completion event
  was generated.
- Stage-aware reminders on group-voting tasks are not implemented. Such reminder
  configuration is rejected at publication.
- Active or decided member snapshots cannot be changed. Manual recovery only
  covers blocked, vote-free stages.
- No automatic escalation, approval delegation, business-managed group catalog,
  same-department exclusion or authority hierarchy is implemented.
- Initial stage entry needs a case with a verified Entra creator. Ordinary
  non-case/API or designer-test starts pause at this kind of approval step.

## 10. Wishlist — proposed future work

The priority order below is a suggested delivery sequence. Each item needs
separate agreement on scope, permissions and business rules before implementation.

| Priority | Enhancement | Proposed behaviour / decisions needed |
| --- | --- | --- |
| 1 | Creator result notifications | Persist and deliver one deduplicated result notification to the original creator. Define whether notifications cover each approval stage, final case completion, rejection, or all of these; distinguish these events clearly. |
| 2 | RBAC-backed approval groups | Replace the local catalog with managed business groups. Mark which groups are eligible for workflow approval selection; membership must not automatically grant unrelated application permissions. |
| 3 | Policy-owner alerts | Notify the responsible owner when a stage pauses, with case reference, reason and an authorised recovery link. Deduplicate repeated checks. |
| 4 | Higher-authority escalation | Configure authorised higher-level groups when the normal group cannot satisfy the policy. Decide whether escalation replaces the group or adds members, and whether an original-group approval remains mandatory. Preserve creator exclusion and full audit. |
| 5 | Stage-aware reminders and deadlines | Remind only outstanding approvers, stop reminders once decided, and define a business outcome for deadlines. Use workflow timers and durable scheduled work. |
| 6 | Shared event-driven page updates | Let Cases and future modules subscribe to a reusable channel. Publish committed changes, batch refreshes, and recover missed updates on reconnect; reduce recurring page reads only after event coverage and recovery are proven. |
| 7 | Group preflight validation | Show likely eligible counts and creator-exclusion effects before submission or stage entry, while keeping runtime validation authoritative. |
| 8 | Controlled exceptional reassignment | Consider only if required by policy. Define authorised substitutes, required seniority, duplicate-person prevention, prior-decision handling and audit before allowing replacement. |
| 9 | More complex approval policies | Consider percentage counts, mandatory department/role participation, weighted decisions or veto rights. Define how these interact with creator exclusion and escalation. |
| 10 | Operational reporting and retention | Add pause/delivery metrics, an approval evidence view and export, and a policy for operational receipt retention. Preserve immutable approval evidence for the required audit period. |

### Cost and reliability considerations for future work

Prefer the existing service and transport boundaries where suitable. Capture
committed changes durably, retry safely and deduplicate delivery. Avoid new
always-running services or per-user directory polling unless justified by a
measured need. Shared live updates should use one shell connection per browser
tab, bounded fan-out and batched invalidation rather than one stream per module.
These are design proposals, not claims that current polling has been removed.

## 11. Components and further reading

| Component | Current responsibility |
| --- | --- |
| Workflow designer | Configure group voting and thresholds; publish canonical BPMN. |
| Workflow Service / Flowable | Resolve eligibility, create native individual tasks, validate decisions, aggregate results, pause/recover stages and retain evidence. |
| Case API | Own the business case, original creator, case number and business status; expose case information over HTTP. |
| Cases MFE | Show consolidated approvers/progress, the current approver's actions and authorised paused-group recovery. |
| Workbench gateway and shared navbar | Persist personal notifications and display the existing bell stream. |
| Shared email Notification Service | Deliver explicitly configured email activities; group-voting creator completion alerts are not currently supplied by it. |

The base implementation required Workflow Service and Workflow designer/Cases
UI changes. Subsequent action-visibility and paused-group recovery releases
affected Workflow Service and Cases only. There is no new service, port or
background worker for the voting result calculation itself. Local deployment
evidence does not establish an EKS rollout or complete signed-in acceptance.

Technical references:

- [Group-voting implementation and operations](group-voting.md)
- [ADR-019: Base group voting](decisions/ADR-019-base-group-voting.md)
- [Case interaction notifications](case-interaction-notifications.md)
- [Case API boundaries](case-api.md)
- [Current implementation and release evidence](../HANDOFF.md)
