# Service-completed tasks: user proof, service registration and task roles

Status: draft for review, 2026-12-07. Option 1 (Gateway-signed user token for Workflow Service).
Repos: `Source` (Workflow Service, Case API), `workbench_gateway_api`, `pif-service`,
`workbench_appshell` (workflow designer, Access Module, Cases).

## 1. Why

Tasks that a backend service completes for a user (today: PIF `verifyOrder`, `correctOrder`,
`resolveSendTimeout`, `resolveReturnTimeout`) have three problems:

1. **Every new activity needs a configmap edit.** `WORKFLOW_TASK_DELEGATION_GRANTS` lists each
   `service=requestType:workflowKey:taskKey:source`. Each new task needs another entry, so this
   doesn't scale.
2. **Workflow Service takes the user's identity on the service's word.** `humanActor` is a plain
   string from pif-service. A buggy or compromised pif-service could complete a task as any assignee.
3. **The user is checked after PIF has saved.** pif-service marks the order SUBMITTED and stores the
   decision first. Only then does Workflow Service check the assignee. A refusal leaves PIF and the
   workflow disagreeing ("The decision is saved but the workflow does not accept this reviewer").

Required outcome: when a user acts from outside the workflow system, the system checks before
anything changes:
- that the user is who they say they are;
- that they may perform this task;
- that they are its assignee.

Any failure stops the action with a clear message.

## 2. Goals, non-goals, anti-goals

**Goals**
- A new activity needs no configmap change, and a task does not name a service. A new service needs
  only its existing Gateway registration (§5.2).
- Workflow Service verifies the user's identity itself, from proof signed by the Gateway.
- Every check runs before the owning service saves anything.
- The user who clicked gets a specific, readable refusal.
- Late redelivery of an already-authorized decision still works, as pif-service retries today.

**Non-goals**
- Out-of-office cover. It is not changed (user decision, 2026-12-08). A cover delegate cannot act on an
  external case anyway: Cases refuses all actions on it and `authorize` checks only assignee/candidate.
- Giving TR/EAM portal users Workbench RBAC roles. Portal permission stays with pif-service.
- Changing how ordinary Workbench tasks are claimed or completed. The required role (§5.5) applies to
  tasks of external cases only (user decision, 2026-12-08). External cases show no actions in Cases
  except admin/superadmin reassign (§5.11).
- Replacing the older shared-key channel between Gateway and pif-service.

**Anti-goals** (would make this a failure even if it works)
- Any path where a service can complete a task without proof from a real user click.
- A setting that, when missing or misread, allows instead of refuses.
- PIF and the workflow disagreeing after a refusal.
- Tokens or keys appearing in logs, responses or audit rows.

## 3. How it works today

```
TR browser ─► Gateway ─► pif-service ─► Workflow Service
```

1. The Gateway checks the portal Entra sign-in (one configured tenant), the exact Origin and CSRF.
   It then signs **token A** (ES256, audience `pif-service`, bound to method and path, 60 s,
   `actor` = oid, tid, application). See `ServiceChannel.token()`.
2. pif-service verifies token A (`PortalAssertions`), then checks `portal_access` and that the order
   belongs to this TR.
3. pif-service calls `GET /api/v1/internal/task-operations/occurrence`. This checks the service
   credential, BPMN `app:delegatedService` and the configmap grant. **No user is checked.**
4. pif-service saves SUBMITTED, the decision and its audit.
5. pif-service calls `POST …/complete` with `humanActor = entra-<tid>-<oid>`. Workflow Service checks:
   - that the user is the assignee, or a candidate when the task is unassigned;
   - that the user is not the case creator (`TaskActionAccess.eligibleServiceCompleter`).

Token A cannot be forwarded to Workflow Service, because its audience is `pif-service` and its
`target` is the pif-service URL.

## 4. Approaches considered

**Identity proof for Workflow Service**

| | Approach | Trade-off | Verdict |
|---|---|---|---|
| 1 | The Gateway signs a second token (token B) with audience `workflow-service`. pif-service passes it through. | Tightly bound and single use. The Gateway needs a list of routes that are workflow commands. | **Chosen** |
| 2 | Workflow Service accepts token A and ignores `target`. | Less work. It only proves "this user did something in PIF in the last minute". | Rejected: too weak |
| 3 | The portal calls Workflow Service directly. | Removes the service hop. pif-service loses its "save, then deliver" ordering and its own checks. | Rejected: large and breaks PIF |

**Where a task's permission comes from**

| | Approach | Trade-off | Verdict |
|---|---|---|---|
| A | Access Module role only | Coarse: any holder of the module role passes for every task. Portal users have no roles. | Rejected |
| B | A required role set on the task in the designer, plus assignee | Fine-grained, and the rule travels with the published version. Needs a designer field and publish checks. | **Chosen** for Workbench users |
| — | Portal tasks: the owning service checks permission (pif-service: "is this order's TR") | Keeps portal users out of Workbench RBAC | **Chosen** (user decision) |

## 5. Design

### 5.1 Who checks what

| Check | Portal user (TR/EAM) | Workbench user through a service (PIF ops) | Workbench user in Cases (no service) |
|---|---|---|---|
| Signed in | Gateway: portal Entra tenant, Origin, CSRF | Gateway: Workbench session | Gateway + Workflow Service (today) |
| Identity proven to Workflow Service | **Token B** | **Token B** | Entra token + session (today) |
| Permission | pif-service (`portal_access`, order TR) | pif-service (`pif.ops.roles`) **and** the task's required role, if set | Unchanged (no required-role check) |
| Assignee / candidate / not creator | Workflow Service | Workflow Service | Workflow Service (today) |
| Service may act | Workflow Service: service JWT carries `workflow.task.complete.service` and the service is the case's source (§5.2) | same | n/a: Cases shows no actions on external cases (§5.11) |

### 5.2 Which services may act: the Gateway registration is the only list

- Workflow Service keeps **no list of its own**. `WORKFLOW_TASK_DELEGATION_GRANTS` is removed and
  nothing replaces it.
- A service may complete a task only when all of these hold:
  - its service JWT is valid and its `scope` contains `workflow.task.complete.service` for audience
    `workflow-service` (checked today in `ServiceOperationTrust.require`);
  - the calling service is the case's source: the service that created the case (§5.11). A service
    can act only on cases it created;
  - the user checks in §5.4 pass.
- The scope is granted in one place: the Gateway's service registration (`serviceAuth.clients`, today
  in `workbench_gateway_api/deployment/dev.yaml:81-89`). Every service needs that registration anyway
  to get any service JWT, so adding a service is one step and needs no Workflow Service change.
- The BPMN does not name a service and has no "external" tick box. Whether a task is handled
  externally follows from the case (§5.11).
- **Requires service JWT mode.** In `SERVICE_AUTH_MODE=shared-key` every caller looks the same, so
  Workflow Service refuses all service task operations in that mode (fail closed). The dev values
  files set `serviceAuth.enabled: true` in Gateway, pif-service and Workflow Service.
- **Deliberate change to a written rule.** `workflow-cases-service-jwt-consumer-guide.md:181-184` says
  each receiving API keeps its own allowlist as a second lock. This design drops that second lock for
  task completion only. Why it is acceptable: a registered service still cannot act without token B,
  and the Gateway signs token B only for routes in its code list (§5.3). A wrong registration alone
  therefore completes nothing; misuse also needs a reviewed Gateway code change. Record this in the ADR.
- If the old variable is still set, Workflow Service logs one startup warning without its value.
- Out-of-office cover: not changed (§2).

### 5.3 Token B (Gateway)

**When it is signed.** The Gateway signs token B together with token A whenever it forwards a request
whose method and path are on a fixed **workflow-command route list** in the Gateway:

| Route | Task it can complete |
|---|---|
| `POST /api/portal/tr/orders/{id}/submit` | `verifyOrder` |
| `PUT /api/portal/tr/orders/{id}/fields` | `correctOrder` (only when the order is RETURNED) |
| `POST /api/pif-test/reviews/orders/{id}/submit` | `verifyOrder` (Workbench review screen) |
| `PUT /api/pif-test/reviews/orders/{id}/fields` | `correctOrder` |
| `POST /api/pif-test/reviews/orders/{id}/ops-decision` | `resolveSendTimeout`, `resolveReturnTimeout` |
| `POST /api/pif-test/approvals/{eam\|client}/{orderId}/approve` | PIF dev `Activity_pifEitherApproval` (and older `Activity_pifEamApproval`, `Activity_pifClientApproval`). Added 2026-12-08 after checking the latest code. |

The list is code, not configuration. Adding a route is a reviewed change, because it defines which
user actions can drive a workflow. A token signed for a request that turns out not to complete a task
simply expires unused.

**Claims**

| Claim | Value |
|---|---|
| header `alg` / `typ` / `kid` | `ES256` / `workbench-user-proof+jwt` / `gateway` |
| `iss` / `sub` | `workbench-feature:gateway` / `gateway` |
| `aud` | `workflow-service` |
| `iat`, `nbf`, `exp` | now, now, now + 60 s |
| `jti` | random UUID |
| `action` | `{ "method": "...", "target": "<exact path and query the user called>" }` |
| `actor` | `{ "oid", "tid", "application" }`. `application` is `pif-tr`, `pif-eam` or `workbench`. |

- Token B uses a different `typ` from token A, so neither can be mistaken for the other.
- It is sent to pif-service in a separate header, `X-Workbench-User-Proof: Bearer <token B>`.
- pif-service passes it through unchanged to Workflow Service in the same header. It never logs,
  stores or returns it.
- It is signed with the Gateway's existing feature signing key. No new key is needed.
- It is signed on both the portal route (feature-v2 channel) and the older Workbench route
  (`legacyPif`). The token is independent of how the Gateway authenticates itself to pif-service.

### 5.4 Workflow Service

**New: `POST /api/v1/internal/task-operations/authorize`**

- Headers: the service credential (as today) and `X-Workbench-User-Proof`.
- Body: the same fields as `complete`, without `variables`: `taskId`, `processInstanceId`,
  `taskDefinitionKey`, `caseReference`, `caseNumber`, `expectedRevision`, `commandId`, `humanActor`.

Checks, in this order. The first failure refuses the request and nothing is stored:

1. The service JWT is valid and carries `workflow.task.complete.service` (JWT mode only, §5.2).
2. The task occurrence exists, is bound to the declared case, and its revision matches (existing code).
3. The case is external and its source equals the calling service (§5.11).
4. Token B:
   - the Gateway signature verifies, using the Gateway public key from the feature trust file;
   - `typ`, `iss`, `sub` and `aud` are exact;
   - `exp` is in the future, the lifetime is at most 60 s, and clock skew is at most 5 s;
   - `jti` has never been seen before.
5. `entra-<actor.tid>-<actor.oid>` equals `humanActor`.
6. The task's required role, if set (§5.5). The user's current roles come from the Gateway RBAC
   context, which Workflow Service already uses (`DelegationEntraTokens`). Users with
   `application` `pif-tr` or `pif-eam` have no roles, so a portal task must not set a required role.
7. Assignee, candidate and not-the-creator (the existing `eligibleServiceCompleter`). An assigned task
   accepts only its assignee; an unassigned task accepts any of its candidates, so group queues keep
   working (user decision, 2026-12-08).

If all pass, Workflow Service stores two things in the same transaction:
- the `jti`, in a used-token table, kept until `exp` + 5 minutes;
- an **authorization row**: `commandId`, caller service, `taskId`, task revision, `humanActor`,
  request hash, created time.

It returns `200 { "authorized": true, "commandId": …, "revision": … }`. Repeating `authorize` with
the same `commandId` and identical content returns the stored result. This needs a fresh token B,
because each `jti` is used once.

**Changed: `POST …/complete`**

- `complete` now requires an authorization row for `commandId` from the same caller, with the same
  `taskId`, revision and `humanActor`. Otherwise it returns `403 COMMAND_NOT_AUTHORIZED`.
- It re-runs checks 2, 3, 6 and 7 against the current task, then completes. This catches a
  reassignment or role removal since `authorize`.
- Token B is **not** required on `complete`. Redelivery can then happen minutes or hours later.
- The authorization has **no time limit**. It is valid while that exact task revision is waiting.
  Completion, reassignment or a new occurrence makes it unusable.
- The existing replay handling stays: same `commandId` and same content gives `ALREADY_COMPLETED`.
- The audit records the service and the human separately, as today, and adds the token B `jti`.
- `GET …/occurrence` and `GET …/commands/{id}` keep their current behaviour and need no token B.

### 5.5 Required role on tasks of external cases (Workbench users)

Applies only when the task belongs to an external case and is completed through its service. Ordinary
tasks completed in Cases keep today's rules (user decision, 2026-12-08).

- **BPMN attribute:** `app:requiredRole="<role code>"` on user tasks. Optional.
- **Designer** (user decision, 2026-12-08): each user task has a tick box **"Check required role?"**.
  - Unticked (default): no role picker is shown, nothing is written, and publishing does not check
    roles for that task. The owning service checks permission (for portal tasks, pif-service checks
    the TR).
  - Ticked: the "Required role" picker appears. BPMN gets `app:checkRequiredRole="true"` and
    `app:requiredRole="<role code>"`. Saving a draft never checks it; a draft can be saved ticked
    with no role yet.
  - The tick box carries the help text "Checked only when the case is created by an external
    application".
- **Picker contents:** only roles that are active and that an admin has ticked "Workflow task role" in
  Access Module (confirmed, 2026-12-08). No other role is ever listed. This adds one boolean column on `rbac.roles` and a tick box on the role
  screen. `admin` and `superadmin` can never be ticked.
- **Submit-for-publication rule** (user decision, 2026-12-08): the check runs only when the editor
  submits a draft for publication (`docs/personal-authoring.md`), not on save and not on publish. For
  every task with "Check required role?" ticked, submission is refused unless a role is selected and
  that role is active and ticked "Workflow task role". Tasks without the tick are not checked.
  - Submitted revisions are frozen, so the publisher publishes exactly what passed the check.
  - If the role is deactivated after submission, the task still fails closed at run time with
    `TASK_ROLE_UNAVAILABLE`.
- **Runtime:** a task with the tick is checked only for external cases (decision 3). If the same
  workflow runs a Workbench-created case, the role is not checked there.
- **Enforcement:** service `authorize` and `complete` only (§5.4). The Cases task API does not check it.
- **Existing versions:** versions published before this change have no attribute, so their tasks keep
  today's rules. Running cases are unaffected. Requiring the role on old versions needs a republish.
- **Role later deactivated:** the check refuses with `TASK_ROLE_UNAVAILABLE` (fail closed). The fix is
  to reactivate the role or publish a version with another role.

### 5.6 pif-service

New order for every route that completes a task (portal Submit shown):

1. Verify token A, check `portal_access` and order ownership (unchanged).
2. Read the occurrence and build the decision and `commandId` (unchanged).
3. **Call `authorize`** with token B. Do this before slow work (directory lookup, template rendering),
   so token B is checked within milliseconds of being signed.
4. On refusal, map the code to a message (§5.7), return it and **save nothing**.
5. Run the order checks, save SUBMITTED, the decision and the audit (unchanged).
6. Call `complete` (unchanged). The existing redelivery (`tellWorkflow`, `deliverPendingCorrection`)
   keeps working, because `complete` needs only the `commandId`.

The same ordering applies to `edit` (correctOrder) and `opsDecision`. If an `edit` doesn't complete a
task, it doesn't call `authorize`.

`PIF_PORTAL_WORKFLOW_COMMANDS_ENABLED` stays `false` until every part is deployed (§6).

### 5.7 Refusal codes

| HTTP | Code | Meaning | Message pif-service shows |
|---|---|---|---|
| 401 | `USER_PROOF_REQUIRED` | Token B missing or malformed | "Please sign in again and retry." |
| 401 | `USER_PROOF_EXPIRED` | Token B older than 60 s | "This took too long. Please submit again." |
| 401 | `USER_PROOF_REPLAYED` | `jti` already used | "Please submit again." |
| 403 | `USER_PROOF_MISMATCH` | Token user ≠ `humanActor` | "You can't act for another user." |
| 403 | `SERVICE_NOT_ALLOWED` | Service JWT lacks the scope, shared-key mode, case not external, or service is not the case's source | "This action isn't available here." |
| 403 | `CASE_HANDLED_EXTERNALLY` | A user action in Cases on an external case (Workflow Service, §5.11) | Cases: "Handled in <application name>. Act from there." |
| 400 | `INVALID_APPLICATION_NAME` | Case API: missing or invalid `applicationName` on external case creation | Internal error; logged by the creating service |
| 403 | `TASK_ROLE_REQUIRED` | User lacks the task's required role | "You don't have the role for this step." |
| 403 | `TASK_ROLE_UNAVAILABLE` | Required role is inactive | "This step's role is not available; contact an admin." |
| 403 | `TASK_NOT_ASSIGNEE` / `TASK_NOT_CANDIDATE` | Existing | "This task is assigned to someone else." |
| 403 | `TASK_SELF_APPROVAL_FORBIDDEN` | Existing | "You can't approve your own case." |
| 403 | `COMMAND_NOT_AUTHORIZED` | `complete` without a matching `authorize` | Internal error; logged |
| 409 | `TASK_REVISION_CONFLICT` and others | Existing | "This case changed. Refresh and try again." |

### 5.8 Timing and failure

- **Token B expires between signing and `authorize`:** the request is refused with nothing saved.
  The user clicks again and gets new tokens.
- **Delay after `authorize`:** this doesn't matter. `complete` uses the `commandId`, which has no
  clock.
- **The browser gives up while pif-service continues:** the Gateway proxy timeout is 120 minutes. A
  second click on an order already SUBMITTED at the same version is treated as a retry, as today. It
  finds the stored decision and redelivers it without needing token B.
- **Workflow Service is down at `authorize`:** the request is refused with nothing saved, and the
  user retries.
- **Workflow Service is down at `complete`:** the decision is saved and redelivered later, as today.

### 5.9 Security

| Threat | Stopped by |
|---|---|
| Outsider calls Workflow Service or pif-service directly | Service credential, plus Gateway-signed token B; both cluster-internal |
| Portal user acts as someone else | Identity comes from their own Gateway session. Token B is never visible to the browser. |
| Captured token B replayed | Single-use `jti`, 60 s life, audience `workflow-service` only |
| Token B used on another service, or token A used as token B | `aud` and `typ` differ and are checked exactly |
| Compromised pif-service invents a user action | It can't sign token B; Workflow Service checks the signature |
| Compromised pif-service redirects one real click to another task | Limited to tasks where the same user is the assignee. Token B names the route and order, not the task. Accepted residual risk. |
| Service claims another service's case | Case source is set by Case API from the creator's verified credential and passed as a protected variable; the caller must equal it |
| User completes an external case's task in Cases, bypassing the external system | Workflow Service refuses (`CASE_HANDLED_EXTERNALLY`); hiding buttons is only the UI side |
| Admin reassigns to the wrong person | Only `admin`/`superadmin`, audited. The new assignee still needs the external system's own permission (for PIF portal tasks, being the order's TR). |
| Wrong or extra Gateway service registration | Registration alone completes nothing: token B is signed only for coded routes (§5.2). Limit write access to the registration (§5.10). |
| Wrong role picked in the designer | Only ticked "Workflow task role" roles are offered; `admin`/`superadmin` excluded |
| Gateway signing key leaked | Holder can sign as any user. Key stays in a Kubernetes Secret, is never logged, is rotated; who can read the Secret is limited. |
| Tokens in logs | pif-service and Workflow Service never log header values; audit stores only `jti` |

### 5.10 Things to consider: where the service registrations are stored

Today the Gateway's `serviceAuth.clients` list sits in plain text in
`workbench_gateway_api/deployment/dev.yaml` (in git). The chart renders it, together with two
built-in entries, into the ConfigMap `workbench-service-jwt-clients` (`templates/service-auth.yaml`).
The Gateway reads it as a file: `SERVICE_JWT_CLIENTS_FILE=/run/config/service-jwt/clients.json`
(`ServiceTokens.java:37`). Because the Gateway only needs that file, the source can move without a
Gateway code change.

| | Option | How | Effort |
|---|---|---|---|
| A | Kubernetes Secret | Operator creates Secret `workbench-service-jwt-clients` with `kubectl`, as for the Gateway signing keys today. Chart mounts the Secret instead of the ConfigMap; `clients:` is removed from `dev.yaml`. | Chart change only |
| B | AWS Secrets Manager, synced in | List lives in Secrets Manager; External Secrets Operator copies it into the Secret from A. Access by IAM; every change logged in CloudTrail. | A, plus External Secrets Operator in the cluster and an IAM role for it |
| C | Gateway calls Secrets Manager itself | AWS SDK and an IRSA role in the Gateway. | Code change and new dependency; B does the same without code |

Notes:
- The AWS Secrets Store CSI driver does not run on Fargate, so B uses External Secrets Operator.
  Not yet checked: whether it is installed on the EKS cluster, and the IAM it needs.
- The list is a permission list, not a credential. Reading it does not let anyone act; a service still
  needs its own Kubernetes identity and a user's token B. Moving it mainly keeps it out of git.
- **Write access matters more than read access.** In git a change is reviewed; in a Secret or Secrets
  Manager anyone with write access can add a service unreviewed. Limit write access to operators and,
  with B, use CloudTrail as the audit trail. Not yet checked: who can write Secrets in namespace `dev`.
- The same information also appears in `WORKFLOW_TASK_DELEGATION_GRANTS` (Workflow Service
  `dev.yaml`, removed by this design) and in a comment in `mastersearch_service/deployment/dev.yaml:28`.
- **Built-in entries** (`templates/service-auth.yaml:16-17`): the chart always adds
  `workflow-service` (Gateway RBAC/session lookups; Case API creator and status) and `case-api`
  (Gateway RBAC/session lookups and result publishing; Workflow Service case catalog, start, read,
  responsibilities, recovery). Line 15 stops `dev.yaml` overriding them. Either move them into the
  Secret too, or leave them in the chart as fixed platform entries.

### 5.11 External cases: source recorded on the case

A case created by a service is an **external case**. Its tasks are acted on only from that service's
own app (user decision, 2026-12-08). This replaces any per-task marker in the BPMN.

**Where the source comes from (exists today)**
- Case API stores `business_case.external_source` when a service creates a case through
  `POST /api/v1/internal/cases` (migration `V15__case_external_reference.sql`).
- The value is the creating service's name taken from its verified service credential
  (`InternalCaseController.java:84`), for example `pif-service`. A caller cannot choose it.
- Cases created in Workbench leave it empty.

**Application name from the external source (new, user decision 2026-12-08)**
- `POST /api/v1/internal/cases` gains a required field `applicationName`: the display name of the
  external application that handles the case, for example `"PIF"`. One service can serve several
  applications, so the service sends it per case.
- Case API stores it in a new column `business_case.external_application` (Case API migration).
- Validation, because it is shown in the UI: trimmed, 1 to 40 characters, letters, digits, spaces,
  `-` and `_` only. Anything else is refused with `400 INVALID_APPLICATION_NAME`. The UI renders it as
  text, never HTML.
- It is a label only. It never grants anything: who may act is still decided by `external_source`.
- A replay with the same external reference and a different `applicationName` is refused with
  `409 EXTERNAL_REFERENCE_REUSED`, as a different request type is today.
- pif-service sends `applicationName: "PIF"` (`WorkflowClients.java:62`).
- Cases created before this change have no name; the label falls back to the service name.

**How Workflow Service learns them (new)**
- Workflow Service never reads Case API tables, so Case API passes both as protected, platform-owned
  process variables when it starts the workflow: `caseSource` (service name) and `caseApplication`
  (display name).
- Callers already cannot supply platform-owned variables (`InternalCaseController.java:80`). Service
  completion and Cases actions must also be refused if they try to set `caseSource` or
  `caseApplication`.

**Rules for an external case**
- **Service actions:** allowed only for the service named in `caseSource` (§5.2, §5.4 check 3).
- **Cases module:**
  - No action buttons (complete, approve, vote, claim) are shown.
  - Workflow Service refuses those actions with `CASE_HANDLED_EXTERNALLY` on every user-facing write
    endpoint (`/api/v1/tasks/{id}/complete`, `/claim`, `/approval-group`; `/assignee` only for
    `admin`/`superadmin`), so a direct API call is blocked the same way as the UI. Hiding the buttons
    is not the guard.
  - The Gateway's legacy `/api/workflow/tasks/{id}/claim` and `/complete` routes, which call a separate
    Flowable REST server and bypass Workflow Service, are removed (unused; added 2026-12-08).
  - The task stays in the inbox with the label **"Handled in <application name>"**, for example
    "Handled in PIF". Workflow Service adds `caseApplication` (falling back to `caseSource`) to its task
    response.
- **Reassign:** `admin` and `superadmin` may reassign a task of an external case from Cases. No one else
  may. This closes the gap where a task has no assignee (for example `${verifier}` empty, or the PIF
  ops timeout tasks) and would otherwise be stuck forever. Each reassignment is audited. The new
  assignee then acts from the external app. For PIF portal tasks the new assignee must also be the
  order's TR, because pif-service still checks that.
- **Out-of-office cover:** not changed (§2).
- **Group voting:** user vote buttons are hidden for external cases (today keyed on
  `app:delegatedService`, `GroupVotingService.java:222`).

**Cases already running**
- They started without `caseSource`. They keep today's per-task rule: a task with
  `app:delegatedService` is service-bound (`WorkflowTaskService.java:425-437`). That rule is removed
  once no running case needs it.
- Not chosen: backfilling `caseSource` into running instances.

## 6. Rollout

1. **Case API:** required `applicationName` on external case creation, new column
   `external_application` (migration), and `caseSource` / `caseApplication` passed as protected
   variables when starting a workflow for an external case.
2. **Workflow Service:**
   - add `authorize`, the used-token and authorization tables (gated `MigrateApplication` step), the
     scope-plus-case-source service check, token B verification and `app:requiredRole` enforcement;
   - `complete` refuses calls without an authorization;
   - external-case rules (§5.11): refuse Cases actions, admin/superadmin reassign,
     source in the task response.
   - Portal commands are off in dev, so this only affects the Workbench PIF test routes until step 4.
3. **Gateway:** the workflow-command route list and token B signing.
4. **pif-service:** call `authorize` before saving; pass token B through; send
   `applicationName: "PIF"` when creating a case.
5. **Appshell:**
   - designer "Check required role?" tick box with the role picker, and Access Module "Workflow task
     role" tick box;
   - Cases: hide action buttons on external cases, show "Handled in <application name>", keep
     reassign for `admin`/`superadmin`.
6. **Config:**
   - confirm pif-service's Gateway registration grants `workflow-service: [workflow.task.complete.service]`
     (already in dev values);
   - mount the Gateway public key for Workflow Service;
   - remove the old grants variable;
   - optionally move the registrations out of `dev.yaml` (§5.10).
7. Turn on `PIF_PORTAL_WORKFLOW_COMMANDS_ENABLED` after an end-to-end check.

Steps 1–4 must ship together (one local deploy). Workflow Service alone breaks the Workbench PIF test
routes. Rollback: the previous images of Case API, Workflow Service, Gateway and pif-service, plus the
old grants variable.

## 7. Tests

- **Workflow Service unit and acceptance:**
  - each refusal in §5.7;
  - a replayed `jti`;
  - `complete` without, or with a mismatching, authorization;
  - reassignment between `authorize` and `complete`;
  - redelivery long after token B expiry;
  - a required role present, missing or inactive;
  - submit for publication refused when "Check required role?" is ticked with no role, or with an
    inactive or unticked role; not checked when the box is unticked; saving a draft is never refused
    for it;
  - an ordinary Cases task is not affected by the required-role check;
  - a service acting on a case it did not create is refused;
  - Cases complete, claim and vote on an external case are refused; `admin`/`superadmin` reassign
    succeeds and is audited; other users' reassign is refused;
  - a running case without `caseSource` keeps the `app:delegatedService` rule;
  - `caseSource` cannot be set by a caller, a service completion or a Cases action.
- **Case API:** an external case starts its workflow with `caseSource` and `caseApplication`; a
  Workbench case does not; `applicationName` missing, too long or with disallowed characters is
  refused; a replay with a different name is refused.
- **Gateway:** token B signed only for listed routes, never for unlisted ones, and never present in
  the response.
- **pif-service:** a refusal at `authorize` saves nothing (order still AWAITING, no decision row);
  token B is passed through and not logged.
- **E2E (Playwright):**
  - TR portal Submit, accepted;
  - TR portal Submit by a non-assignee, refused with the message and nothing saved;
  - designer: draft saves with "Check required role?" ticked and no role; submit for publication is
    refused with a clear message until a role is picked;
  - designer: "Check required role?" shows and hides the role picker;
  - Cases: external case shows "Handled in PIF" with no action buttons; admin reassign works.

## 8. Decisions

**Made (2026-12-08)**

1. Assignee or candidate: keep candidates for unassigned tasks so group queues work (§5.4 check 7).
2. "Workflow task role" tick box: yes, used for tasks of external cases only (§5.5).
3. Required role: tasks of external cases only, not ordinary Cases tasks (§5.5).
4. PIF ops timeout tasks: actions (RETRY, MARK HANDLED, CANCEL) only from the PIF app. No candidate
   group is added. Because these tasks have no assignee, an `admin`/`superadmin` assigns them in Cases
   first; the assignee then acts in PIF (§5.11). Cost: every timeout needs that manual assignment.
5. External handling is decided per case, not per task: Case API's recorded source
   (`external_source`) marks the case as external. No designer tick box (§5.11).
6. Where service registrations are stored (§5.10): deferred to a later stage. Until then they stay in
   the Gateway chart values.
- Out-of-office cover is left unchanged (corrected 2026-12-08; an earlier draft skipped external cases).
- `admin` and `superadmin` may reassign tasks of external cases from Cases; nothing else is allowed
  there.

7. Role check: a per-task "Check required role?" tick box. Ticked shows the role picker; submitting
   for publication requires a role; unticked skips the check. Saving a draft never checks (§5.5).
8. Label: the external source sends `applicationName` when creating the case; Cases shows "Handled in
   <application name>" (§5.11).

**Still open:** none in this design. Storage of service registrations (item 6) is deferred.

## 9. Left to the builder

- Table names, column types and cleanup job for used `jti`s and authorizations (follow
  `delegated_task_command`).
- How Workflow Service loads the Gateway public key (same trust-file format as pif-service).
- The Gateway's `SERVICES` / trust-file check (`ServiceChannel.credentials()`). Prefer adding
  `workflow-service` as an audience only, without requiring a Workflow Service signing key.
- Exact designer UI layout, following the existing task property panel.
- Docs to update:
  - `docs/pif-service-integration.md`, `docs/generic-service-integration.md`, `docs/api.md`;
  - a new ADR in `docs/decisions/`;
  - the HANDOFF in each repo.

## 10. Calls I made (check these)

- Header name `X-Workbench-User-Proof` and `typ` `workbench-user-proof+jwt`.
- The route list is code, not config.
- Token B is not required on `complete`; the authorization has no time limit.
- 60 s token life with 5 s clock skew, matching token A.
- Shared-key mode refuses all service task operations rather than keeping a one-service exception.
- `delegatedOutputVariables` (which variables a service may write) stays per task, unchanged.
- Refusal messages in §5.7 are drafts.
