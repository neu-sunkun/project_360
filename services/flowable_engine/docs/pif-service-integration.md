# PIF adapter integration

The platform exposes generic case and task-operation contracts. PIF owns order policy, reviewer authorization, notes,
order versions and its own database; no PIF DTO or rule is present in Workflow or Case Java.

## Background case command

`pif-service` sends a service JWT (audience `case-api`, scope `case.create.service`) to:

```
POST /api/v1/internal/cases
{"requestTypeCode":"PIF_ORDER","externalReference":"<stable-order-uuid>","applicationName":"PIF","payload":{"pifOrderId":"<uuid>","trEmail":"...","trCode":"..."}}
```

Case API derives source and creator from the verified service subject, requires the explicit
`CASE_SERVICE_CREATE_GRANTS` `service=requestTypeCode` grant, rejects reserved platform variables, and uses its
unique external-reference constraint. A duplicate returns the original case (including a pending/uncertain start);
it never uses the operator workflow-retry route. A duplicate with a different request type or application name is a 409. Repeating the
same command after a lost response is reconciliation, not a second start.

The payload is only a minimal reference/snapshot. PIF order data remains in the PIF database.

## Review completion

PIF creates external cases with applicationName PIF. After checking its own reviewer or approver rules and the order version, PIF fetches the task occurrence and forwards the Gateway user proof to Workflow Service's authorize endpoint. It saves Submit, Return or Approve only after Workflow Service confirms the actor, ownership, eligibility and required role. PIF delivers the same command with the declared outputs. Redelivery uses the saved command and service JWT. Cases shows **Handled in PIF** and blocks user actions except eligible admin reassignment.

See [generic service integration](generic-service-integration.md) for the endpoint contract and refusal codes.

### Single approval assigned from case data

PIF passes `senderEntraId` in the case data as the canonical `entra-<tenant>-<oid>` of the person who will approve.
Configure the approval task's assignee as `${senderEntraId}` so Flowable assigns it when the task becomes active.
When PIF completes an assigned approval or review, `humanActor` must match the canonical Entra assignee or Workflow
Service returns `403 TASK_NOT_ASSIGNEE`. Accepted commands record that actor as the verified completer. For unassigned
queues, an approval or review requires a canonical Entra candidate user or a current candidate-group member.
Workflow Service returns `403 TASK_NOT_CANDIDATE` when it cannot verify that eligibility.

Both completion routes protect assignment and candidate inputs, including multi-instance collections and input
mappings into pinned reusable workflows. They also protect outputs mapped to a caller's assignment variables.
The response is `400 ASSIGNEE_VARIABLE_PROTECTED`.
The Case API creator must also pass the shared approval rule. [Trusted case creators](decisions/ADR-027-trusted-case-creators.md)

### Workflow outputs

The PIF workflow declares its review output variables and external-task output variables. RabbitMQ remains the only
send/result transport: outboxes, broker producer/topic authorization, waiting executions, stale-result handling,
timeouts, retries and incidents are unchanged. Result variables must be declared by `app:externalOutputVariables`;
reserved platform variables are rejected.

## Lifecycle and resubmission

`RETURNED` is a configured business stage, not a platform-wide terminal state. Case lifecycle allowlists, terminal
states and completion/stage mapping are versioned in each numbering scheme's `lifecycle_policy` JSON with compatibility
defaults; projection does not infer APPROVED/REJECTED from a generic `approved` variable. The PIF version records the returned
stage, notifies the TR, and loops back to Verify. Editing a returned order requires the current order version; the
transaction increments it and moves the order back to `AWAITING_VERIFICATION`. Submit then uses the new revision and
the same generic delegated task command. No running process version is rewritten; publish a compatible new BPMN
version for future cases.

Client acceptance and recipient delivery are not inferred from EAM acknowledgment or notification handoff. The PIF
flow leaves acceptance-dependent work disabled until a real client command, tenant and recipient authority exist.

## Configuration and rollout

Broker ownership, per-service resource permissions, TLS/Secret settings and queue
cutover requirements are specified in
[the broker access contract](../contracts/messaging/broker-access.md).

Configure explicit service grants in the owning verifier and gateway token policy. Empty grants fail closed. Deploy
the Case/Workflow migrations and code before enabling PIF's mailbox worker or delegated review; verify RabbitMQ user
permissions for `workflow.tasks` and `workflow.task-results`. Roll out with multiple replicas and durable PostgreSQL
outboxes; containers must run with random non-root UID and read-only filesystem compatible with ROSA. These local
checks do not certify gateway/session/browser wiring or ROSA runtime behavior; notification handoff is not recipient
delivery or order completion, and client acceptance remains disabled until its authority and policy are supplied.

## Existing designer workflow in EKS dev

The active Case Configuration request type `PIF` already points to the designer
workflow `pif_workflow_a9ad90da90974ca4bc0b9e1050f95bde`. Dev PIF Service uses this
request type. Workflow Service sends no notification in this workflow; PIF Service
owns every PIF email. The stages are:

1. **Pending TR Approval** (`Activity_0iy81ie`). PIF Review Submit completes it with
   `pifDecision` and `pifOrderVersion`. Every completion must carry both: the
   expression sandbox refuses unknown variables, so a completion without them
   fails and the review stays open. Any decision other than `SUBMIT` returns to
   this task.
2. **Send PIF and Products Desk emails** (`Activity_0zak334`) sends the
   `pif.send-order` external task. `SENT` continues once PIF has queued its email
   commands. `NOT_SUBMITTED` returns to Pending TR Approval. Recipient delivery is
   tracked separately.
3. **Check EAM Client** (`Activity_0x0c3zu`) runs the pinned EAM decision on the
   case's `isEAM` only after the send. When its `sendemail` output is false,
   the case is set to `COMPLETED` and ends.
4. When `sendemail` is true, **Email EAM and client for approval**
   (`Activity_pifEmailApprovers`) requests `pif.send-eam-approval-request` via
   `workflow.task.v1`, with `pifOrderId` and `pifOrderVersion`. PIF Service queues
   the two approval emails using the dev test recipient configuration, then sends
   a `COMPLETED` result with `pifEamApprovalEmailOutcome=QUEUED`. An external task
   `FAILED` result leaves the step waiting with an incident.
5. **Pending EAM or Client Approval** (`Activity_pifEitherApproval`) is one
   delegated task. Either approval test page can request completion through PIF
   Service with `pifApproval=APPROVED`. The first approval completes the case
   with current step `Approval received` and ends the process. Other approval
   values return to the same task.

Both user tasks are REVIEW tasks assigned to the verifier. Existing cases without a recorded source use the published task’s delegated service.

Before publishing this BPMN, deploy the Workflow Service authorization endpoints, the Notification
Service migration that provisions `pif.eam-approval-request` v1, and the PIF Service
version that queues the approval emails and completes the shared task through
AWS CodePipeline. In dev Workbench, review the current published PIF
workflow and compare it with the reviewed [`pif-dev.bpmn`](../../workflow_service/deployment/workflows/pif-dev.bpmn).
As a `workflow-editor`, run the [dev staging helper](../../workflow_service/deployment/workflows/stage-pif-dev-workflow.js)
in that tab's console, select `pif-dev.bpmn`, and enter the exact published
version you reviewed. The helper stops if that version is no longer current.
It opens the editor's personal draft with `POST .../authoring/WORKFLOW/{id}/mine/open`
and saves the XML and current revision with `PUT .../authoring/WORKFLOW/{id}/mine`,
through the Workbench gateway. Validate and submit the draft. An independent
`workflow-publisher` then reviews and publishes the selected revision in Workbench.

After publication, take a new EAM test order and a new non-EAM test order through
PIF Review Submit. The non-EAM case should complete after the initial notification
handoff. The EAM case should queue the approval emails, appear in both approval
test pages, and complete from a single approval. Existing workflow instances
remain pinned to their original publication. An intake that never created a case
can retry against the current route.
