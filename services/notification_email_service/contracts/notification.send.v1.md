# `notification.send.v1` — publishing and consumption standard

How a producer publishes this command and how the Notification Service reads it. The machine-readable contract is
[`notification.send.v1.schema.json`](notification.send.v1.schema.json); where the two disagree, the schema wins.
Naming rules are in [../docs/project.md](../docs/project.md#messaging-conventions).

Examples use the `flowable-engine` Workflow Service (producer key `workflow`, RabbitMQ user `workflow-service`).

## 1. End to end

```mermaid
sequenceDiagram
    participant BPMN as BPMN step (Flowable)
    participant WF as Workflow Service
    participant OB as outbox table
    participant MQ as RabbitMQ
    participant NS as Notification Service
    participant SMTP

    BPMN->>WF: service task / task listener fires
    WF->>WF: resolve recipients + template data
    WF->>OB: INSERT outbox row (same transaction as the process state)
    Note over WF,OB: commit — the process continues, no waiting
    OB->>MQ: relay publishes notification.send.v1 (user_id, persistent)
    MQ-->>OB: publisher confirm → mark row sent
    MQ->>NS: deliver to notification.send.v1
    NS->>NS: identify producer → parse → validate → intake transaction
    NS-->>MQ: ack (only after the transaction commits)
    NS->>SMTP: dispatcher sends each delivery row later
```

## 2. Publishing (Workflow Service)

### 2.1 When to publish

One command per logical notification. Build it in the BPMN step that needs it (a service task, or a task-created
listener for "an approval is waiting"), and write it to the outbox in the **same transaction** as the engine's
state change. Never publish straight from the step: a rollback would leave an email that the process never sent.

### 2.2 Connection and permissions

| Setting | Value |
|---|---|
| User | `workflow-service` (its own user; production credentials come from the platform's secret store) |
| Virtual host | `/` |
| Exchange, routing key | `notification`, `notification.send.v1` |
| TLS | Required outside local development (port 5671) |
| Declarations | None. The user has no `configure` permission; the Notification Service owns the topology |

Publish with **publisher confirms** and `mandatory=true`. Mark the outbox row sent only after the confirm; an
unroutable return means the exchange or routing key is wrong, so fail loudly rather than dropping the message.

### 2.3 Message properties

| Property | Required | Value |
|---|---|---|
| `user_id` | **yes** | `workflow-service`. RabbitMQ rejects any other value with `406 PRECONDITION_FAILED`, and a message without it is dead-lettered as `UNKNOWN_PRODUCER` |
| `content_type` | yes | `application/json` |
| `delivery_mode` | yes | `2` (persistent) |
| `message_id` | recommended | The command's `notificationId`, for tracing in the broker |
| `timestamp`, `app_id` | optional | Publish time; `workflow-service` |
| Headers | no | None are read from producers. `x-original-user-id` is reserved for dead-letter replay and ignored from anyone else |

The body is the UTF-8 JSON command, with no wrapper or envelope around it.

### 2.4 Rules that decide whether the message is accepted

1. `correlation.source` must be `workflow`.
2. `notificationId` must start with `workflow:`.
3. Every field must match the schema. Unknown fields are rejected, so a misspelled `"Bcc"` fails the message.
4. The template and any recipient group must already exist in the Notification Service.
5. Every variable the template uses must be present in `data`.

## 3. Field by field

| Field | Type | Required | What Workflow Service puts in it |
|---|---|---|---|
| `notificationId` | string ≤100, `[A-Za-z0-9][A-Za-z0-9:._-]*` | yes | `workflow:<outbox row ID>`. It is the idempotency key: the same ID with the same content is a safe retry, and with different content it is rejected as a conflict. One outbox row is one command, so never reuse the ID for a second notification |
| `template.key` | string, `<owner>.<name>` | yes | The template the BPMN step names, for example `workflow.approval-pending`. Owned by the workflow team and prefixed `workflow.` |
| `template.version` | integer ≥1 | no | Omit to use the latest version (wording changes then apply immediately). Pin a version when a step must keep exact wording; the version actually used is recorded either way |
| `recipients.to` | array ≤500 of `{email, name?}` | one of `to`/`groups` | The people this email is for, resolved **now** from Case API or the user directory. `name` is what `{{recipient.name}}` renders |
| `recipients.groups` | array ≤20 of group keys | one of `to`/`groups` | Standing internal lists held by the Notification Service, for example `pif.trade-ops`. Use these instead of putting addresses in process variables |
| `recipients.cc` / `bcc` | array ≤50 of `{email, name?}` | no | Copies added to every email this command sends. A primary recipient is never also copied |
| `data` | object | no | The template's variables, flat and already formatted for display (dates, amounts, currency). Send only what the template needs: it is stored and rendered into the email |
| `correlation.source` | string | yes | `workflow` |
| `correlation.caseId`, `caseNumber` | string ≤200 | recommended | The business case this belongs to, so an operator can find the email from the case |
| `correlation.processInstanceId`, `activityId` | string ≤200 | recommended | The Flowable process instance and the BPMN element ID that triggered it |
| `correlation.businessKey`, `traceId` | string ≤200 | optional | Business key; a trace ID that ties the email to the request that caused it |

**Do not send:** client identifiers or personal data the template does not print, credentials, distribution
lists held elsewhere, or anything the recipient should not see. The rendered body is stored in the send log.

## 4. Example: approval waiting for a manager

BPMN step `Task_ApprovalLayer1` fires a task-created listener. Workflow Service resolves the assignee's address,
writes outbox row `8f2c1b34-…`, and the relay publishes:

**Properties:** `user_id=workflow-service`, `content_type=application/json`, `delivery_mode=2`,
`message_id=workflow:8f2c1b34-6d21-4c0e-9d6b-2f9b0c5a7e11`

```json
{
  "notificationId": "workflow:8f2c1b34-6d21-4c0e-9d6b-2f9b0c5a7e11",
  "template": { "key": "workflow.approval-pending" },
  "recipients": {
    "to": [{ "email": "manager1@example.com", "name": "Manager One" }],
    "cc": [{ "email": "trade-ops@example.com", "name": "Trade Ops" }]
  },
  "data": {
    "approverName": "Manager One",
    "caseNumber": "PIF-202609-0000001",
    "documentName": "Amendment - Acme Corp",
    "submittedBy": "Jane Lim",
    "submittedAt": "22 Sep 2026 14:05 SGT",
    "taskName": "Approval layer 1",
    "taskUrl": "https://workbench.example.internal/cases/PIF-202609-0000001/tasks/912f"
  },
  "correlation": {
    "source": "workflow",
    "caseId": "42",
    "caseNumber": "PIF-202609-0000001",
    "processInstanceId": "b7c1e9a0-3f52-11f1-9d0a-0242ac120002",
    "activityId": "Task_ApprovalLayer1",
    "businessKey": "AMD-GENTEST",
    "traceId": "7b9f0e2d41c84a1c"
  }
}
```

The matching template (created once, through the API) uses exactly those variables:

```
subject: Approval required: {{caseNumber}} - {{taskName}}
textBody: Dear {{approverName}},
          {{submittedBy}} submitted {{documentName}} on {{submittedAt}}.
          Open the task: {{taskUrl}}
```

**Result:** one delivery row for `manager1@example.com` with `trade-ops@…` as a CC copy, one email, and
`GET /api/v1/notifications/workflow:8f2c1b34-…` reporting `IN_PROGRESS` then `SENT`.

A second example, to a standing list only, with no personal data at all:

```json
{
  "notificationId": "workflow:2c77e0aa-1f44-49a1-9a31-7c2f6f0b5d10",
  "template": { "key": "workflow.case-completed", "version": 3 },
  "recipients": { "groups": ["pif.trade-ops"] },
  "data": { "caseNumber": "PIF-202609-0000001", "outcome": "Approved", "completedAt": "22 Sep 2026 16:40 SGT" },
  "correlation": { "source": "workflow", "caseNumber": "PIF-202609-0000001", "activityId": "EndEvent_Completed" }
}
```

## 5. Consumption (Notification Service)

`NotificationCommandListener` handles each message in this order. Anything that fails is retried 3 times by the
listener (waiting 1s, then 2s) and then dead-lettered; it is never requeued in a loop.

| Step | What happens | If it fails |
|---|---|---|
| 1. Identify the producer | Reads the broker-validated `user_id`, maps it through `notification.messaging.producers` to a producer key | `UNKNOWN_PRODUCER` → dead letter |
| 2. Parse | Jackson (the same mapper the HTTP API uses); unknown fields are rejected | `Malformed notification command` → dead letter |
| 3. Validate | Bean validation of the schema rules | `Invalid notification command: <fields>` → dead letter |
| 4. Check ownership | `correlation.source` and the `notificationId` prefix must be the producer's key | `PRODUCER_MISMATCH` → dead letter |
| 5. Intake transaction | Idempotency check (`notification_id` + request hash), resolve template version, resolve `to` + group members, drop duplicate copies, apply the allowlist, render per recipient, insert one `notification_delivery` row per recipient plus its copy rows | 4xx (`TEMPLATE_NOT_FOUND`, `RECIPIENT_GROUP_NOT_FOUND`, `NO_RECIPIENTS`, `TEMPLATE_RENDER_FAILED`, `IDEMPOTENCY_CONFLICT`) → dead letter. 5xx (database or broker trouble) → redelivered, nothing is lost |
| 6. Acknowledge | Only after the transaction commits | A crash before the ack means redelivery; the duplicate is absorbed by `notificationId` |

Sending happens afterwards: the dispatcher claims due rows with `FOR UPDATE SKIP LOCKED` and a lease, sends over
SMTP, and records `SENT`, `PENDING` with backoff, or `FAILED` after the attempt budget.

**A duplicate command** (same ID, same content) is acknowledged and changes nothing. **A conflicting command**
(same ID, different content) is dead-lettered, because it means the producer reused an ID.

## 6. What the producer sees

| Question | Where |
|---|---|
| Was the command accepted? | `GET /api/v1/notifications/{notificationId}` — 404 until intake commits |
| Did the email go out? | The same call: overall `status`, and per-recipient `deliveries[]` with `attempts`, `lastError`, `sentAt` |
| Was it rejected? | `GET /api/v1/dead-letters` for the depth; the reason is in the service log, by `notificationId` |
| Fix and retry | Correct the cause (create the template, add the group), then `POST /api/v1/dead-letters/replay` |

There is no result event yet: a process that must wait for delivery has to poll, or wait for
`notification.result.v1` to exist.

## 7. Changing the contract

- **Additive and optional** (a new optional field, a new template, a new variable): no new version. Release the
  producer first so it sends the data, then publish the template version that uses it.
- **Breaking** (a field removed, renamed, or newly required): a new message name and queue, `notification.send.v2`,
  with v1 kept until every producer has moved.
- Template wording changes are versions of the template, not of the contract.
