# Service-Task User Proof Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tasks of cases created by an external service can only be acted on from that service's app, after Workflow Service itself verifies a Gateway-signed proof of the user's click, the task's required role and the assignee, before the service saves anything.

**Architecture:** Case API records the creating service and its application name and passes them to the workflow as protected variables (`caseSource`, `caseApplication`). The Gateway signs a second token (token B, audience `workflow-service`) only for a fixed list of workflow-command routes; pif-service passes it to a new Workflow Service `authorize` call before saving, and `complete` then only accepts an authorized `commandId`. Workflow Service drops its per-task grant list: any service whose service JWT carries `workflow.task.complete.service` may act, but only on cases it created.

**Tech Stack:** Java 21 / Spring Boot / Flowable (Workflow Service, Case API, pif-service), Java / Nimbus JOSE (Gateway), React + Vitest (appshell), plain JS + node:test (mfe-admin), PostgreSQL, Helm.

**Spec:** `Source/docs/superpowers/specs/2026-12-07-service-task-user-proof-design.md` (approved 2026-12-08). Executors read both.

## Global Constraints

- Token B header: `alg` `ES256`, `typ` `workbench-user-proof+jwt`, `kid` `gateway`. Claims: `iss` `workbench-feature:gateway`, `sub` `gateway`, `aud` `workflow-service`, `iat` = `nbf` = now, `exp` = now + 60 s, `jti` random UUID, `action` `{method, target}`, `actor` `{oid, tid, application}`; `application` ∈ `pif-tr`, `pif-eam`, `workbench`.
- Token B transport header: `X-Workbench-User-Proof: Bearer <token>`. Signed with the Gateway's existing feature signing key. Lifetime ≤ 60 s, clock skew ≤ 5 s.
- Workflow Service builds the actor as `entra-<tid>-<oid>` (lower case) and never trusts a caller-supplied identity.
- Service scope: `workflow.task.complete.service`, audience `workflow-service`. Service task operations require `SERVICE_AUTH_MODE=jwt`; shared-key mode refuses them (fail closed).
- `WORKFLOW_TASK_DELEGATION_GRANTS` and `workflow-task-delegation.grants` / `key-file` are removed. If the variable is still set, log one startup warning without its value.
- `applicationName`: trimmed, 1–40 chars, `[A-Za-z0-9 _-]`; otherwise `400 INVALID_APPLICATION_NAME`. Rendered as text only. pif-service sends `"PIF"`.
- Protected variables `caseSource`, `caseApplication`: set only by Case API at workflow start; refused from any caller payload, task completion, service completion or external-task result.
- Required role: tick box `app:checkRequiredRole="true"` + `app:requiredRole="<code>"`. Checked at submit for publication only (not save, not publish) and at run time only for external cases through `authorize`/`complete`.
- Role picker lists only roles that are active and `workflow_task_role = true`; `admin` and `superadmin` can never be ticked or listed.
- External cases in Cases: no complete/approve/vote/claim; only `admin`/`superadmin` may reassign; label "Handled in <application name>". Out-of-office cover is left unchanged.
- Refusal codes and HTTP statuses exactly as spec §5.7 (`USER_PROOF_REQUIRED` 401, `USER_PROOF_EXPIRED` 401, `USER_PROOF_REPLAYED` 401, `USER_PROOF_MISMATCH` 403, `SERVICE_NOT_ALLOWED` 403, `CASE_HANDLED_EXTERNALLY` 403, `TASK_ROLE_REQUIRED` 403, `TASK_ROLE_UNAVAILABLE` 403, `COMMAND_NOT_AUTHORIZED` 403, `INVALID_APPLICATION_NAME` 400).
- Never log, store or return token values. Audit stores only `jti`.
- Running cases started before this change (no `caseSource`) keep the `app:delegatedService` rule: service-bound, and only the named service may complete.
- Migrations run only through the gated migrate tools (`tools.MigrateApplication`; Case API's equivalent; Gateway operator SQL). Never enable startup migration.
- Repo rules: each repo on a local `task/service-task-user-proof` branch from `dev`; local commits only (`git add <paths>`); no push, no merge. Never print `.local/` values.

## Review Focus

1. **A Workbench user creates a case whose payload contains `caseSource` or `caseApplication`.** Expected: the keys are dropped at workflow start and the case stays an ordinary Cases case. Test: Task 1 `workbenchPayloadCannotForgeCaseOrigin`.
2. **The task sits in a call-activity child process of an external case.** Expected: still treated as external, because the origin is read from the root case process. Test: Task 5 `childProcessTaskOfExternalCaseIsExternal`.
3. **An admin reassigns the task between `authorize` and `complete`.** Expected: `complete` is refused (`TASK_NOT_ASSIGNEE`). pif-service keeps the decision pending and shows the message; nothing completes as the old user. Test: Task 4 `completeRefusedAfterReassignmentSinceAuthorize`.
4. **The browser sends its own `X-Workbench-User-Proof` header, or calls a route not on the list.** Expected: the browser header is never forwarded, and no token B is minted for unlisted routes. Test: Task 8 `browserSuppliedUserProofIsNeverForwarded`.
5. **A portal TR acts on a task that has "Check required role?" ticked.** Expected: `403 TASK_ROLE_REQUIRED`, not a 500 from the RBAC lookup failing for a portal identity. Test: Task 4 `portalActorOnRoleCheckedTaskGetsRoleRequired`.

---

## Repos and workers

| Repo | Tasks | Branch |
|---|---|---|
| `Source` | 1–6, 13 | `task/service-task-user-proof` |
| `DEV/Workbench_API/workbench_gateway_api` | 7, 8, 15 | same name |
| `DEV/WorkBench_Services/pif-service` | 9 | same name |
| `DEV/Workbench/workbench_appshell` | 10, 11, 12 | same name |

Repos are independent; their workers can run in parallel. Task 14 (local deploy + end-to-end) runs last. Within a repo, run tasks in order.

**Base commits (checked 2026-12-08 after `git fetch`):**

| Repo | Base |
|---|---|
| Gateway | `2b4d1dd` (local = `origin/dev`) |
| appshell | `cdecdae` (local = `origin/dev`) |
| pif-service | `f1de66c` (local = `origin/dev`) |
| Source | `d329e75` (local = `origin/dev` after the 2026-12-08 pull) |

Source `d329e75` adds the PIF dev task `Activity_pifEitherApproval` (also grants for `Activity_pifEamApproval` / `Activity_pifClientApproval`), and updates `PifDevWorkflowAcceptanceTest` and `docs/pif-service-integration.md` (grant text at lines 33 and 124 to be rewritten in Task 13). The shared Source checkout holds unrelated uncommitted files (`README.md`, `.gitignore`, new docs, `CLAUDE.md`); the worktree branch must not pick them up.

---

### Task 1: Case API records the application name and passes the case origin

**Files:**
- Create: `Source/services/case-api/src/main/resources/db/migration/V21__case_external_application.sql`
- Modify: `Source/services/case-api/src/main/java/com/uobkh/caseapi/casehandling/CaseDtos.java:48-52` (`ExternalCaseRequest`)
- Modify: `Source/services/case-api/src/main/java/com/uobkh/caseapi/access/InternalCaseController.java:75-95`
- Modify: `Source/services/case-api/src/main/java/com/uobkh/caseapi/casehandling/CaseService.java` (`createForExternal` :76, `createPending` :355, workflow start variables :400)
- Test: `Source/services/case-api/src/test/java/com/uobkh/caseapi/casehandling/ExternalCasePostgresTest.java`, `.../access/InternalCaseControllerTest.java`

**Interfaces:**
- Produces: workflow start variables `caseSource` (= `business_case.external_source`) and `caseApplication` (= `external_application`, or `external_source` when null) for external cases only. Workflow Service (Tasks 2–5) reads them.
- Produces: `POST /api/v1/internal/cases` body field `applicationName` (required). pif-service (Task 9) sends it.

- [ ] **Step 1: Write the failing tests**

In `InternalCaseControllerTest`:
- `missingApplicationNameIsRefused`: post without `applicationName` → 400, code `INVALID_APPLICATION_NAME`.
- `applicationNameWithMarkupIsRefused`: `"<b>PIF</b>"` → 400 `INVALID_APPLICATION_NAME`; `"x".repeat(41)` → 400.
- `payloadCannotSupplyCaseOrigin`: payload `{"caseSource":"x"}` → 400 `RESERVED_CASE_VARIABLE`; same for `caseApplication`.

In `ExternalCasePostgresTest`:
- `externalCaseStartsWorkflowWithOrigin`: create with `applicationName:"PIF"` as service `pif-service` → captured start variables contain `caseSource="pif-service"`, `caseApplication="PIF"`; row `external_application="PIF"`.
- `replayWithDifferentApplicationNameConflicts`: same reference, `applicationName:"Other"` → 409 `EXTERNAL_REFERENCE_REUSED`.
- `workbenchPayloadCannotForgeCaseOrigin`: user-created case with payload `{"caseSource":"pif-service","caseApplication":"PIF"}` → start variables contain neither key.
- `legacyExternalCaseWithoutNameFallsBackToSource`: row with `external_application` NULL → `caseApplication="pif-service"`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn -f services/case-api/pom.xml -B -ntp -Dtest=InternalCaseControllerTest,ExternalCasePostgresTest test` (from `Source`)
Expected: FAIL (unknown field / missing variables).

- [ ] **Step 3: Implement**

- Migration: `ALTER TABLE business_case ADD COLUMN external_application VARCHAR(40);` with a check that `external_application IS NULL OR external_source IS NOT NULL`.
- `ExternalCaseRequest(String requestTypeCode, String externalReference, String applicationName, Map<String,Object> payload)`.
- `InternalCaseController`: trim and validate `applicationName` against `[A-Za-z0-9 _-]{1,40}` before anything else, otherwise `400 INVALID_APPLICATION_NAME`. Add `caseSource` and `caseApplication` to `reservedVariable`.
- `CaseService.createForExternal(String source, String reference, String applicationName, CreateCaseRequest request, String actor)`: store it in `createPending`. Treat an existing case with a different stored name like a different request type (`409 EXTERNAL_REFERENCE_REUSED`); a stored NULL name accepts any name on replay.
- Workflow start: copy the payload, then `remove("caseSource")` and `remove("caseApplication")`. For external cases only, read `external_source`/`external_application` by case id (private `record ExternalOrigin(String source, String application)`) and put both variables.

- [ ] **Step 4: Run tests to verify they pass**

Run: same command. Expected: PASS. Then run `mvn -f services/case-api/pom.xml -B -ntp clean verify`. Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add services/case-api/src
git commit -m "feat(case-api): record external application name and pass case origin to workflow"
```

---

### Task 2: Workflow Service trusts the service registration and the case source

**Files:**
- Create: `Source/services/workflow-service/src/main/java/com/uobkh/workflowplatform/serviceoperation/CaseOrigin.java`
- Modify: `.../serviceoperation/ServiceOperationTrust.java` (whole class)
- Modify: `.../serviceoperation/DelegatedTaskService.java:35-37` (`RESERVED`), `:140-148` (`authorize`)
- Modify: `.../workflowtask/application/WorkflowTaskService.java:353-356` (`validateCompletion`)
- Modify: `.../externaltask/ExternalTaskResults.java:95`, `.../workflowdefinition/application/WorkflowBpmnService.java:612` (reserved name sets)
- Modify: `Source/services/workflow-service/src/main/resources/application.yml:108-111`, `Source/services/workflow-service/deployment/dev.yaml:100`
- Test: `.../serviceoperation/ServiceOperationTrustTest.java`, `src/test/java/.../serviceoperation/CaseOriginTest.java`

**Interfaces:**
- Produces: `@Component CaseOrigin` with `public Origin of(String processInstanceId)`, plus `public record Origin(String source, String application) { public boolean external() { return source != null && !source.isBlank(); } }`. It reads `caseSource`/`caseApplication` from the **root** case process (`ExecutionContextResolver.resolve(id).rootProcessInstanceId()`). Constants: `CaseOrigin.SOURCE = "caseSource"`, `CaseOrigin.APPLICATION = "caseApplication"`.
- Produces: `ServiceOperationTrust.require(HttpServletRequest) -> String` (service name from the JWT subject; JWT mode only).
- Produces: `ServiceOperationTrust.authorize(String service, CaseOrigin.Origin origin, String legacyDelegatedService) -> void`.

- [ ] **Step 1: Write the failing tests**

`ServiceOperationTrustTest`:
- `sharedKeyModeRefusesAllServiceOperations`: JWT disabled → `require` throws 403 `SERVICE_NOT_ALLOWED`.
- `jwtWithScopeReturnsSubject`: valid JWT with scope → returns `"pif-service"`.
- `serviceMustBeCaseSource`: origin `("pif-service","PIF")`, caller `"reporting"` → 403 `SERVICE_NOT_ALLOWED`; caller `"pif-service"` → passes.
- `internalCaseRefusesServices`: origin `(null,null)`, legacy `null` → 403 `SERVICE_NOT_ALLOWED`.
- `legacyCaseUsesDelegatedServiceName`: origin `(null,null)`, legacy `"pif-service"`, caller `"pif-service"` → passes; caller `"other"` → 403.
- `noGrantConfigurationIsRead`: the constructor has no `grants`/`key-file` parameters (compile-level; delete the old grant tests).

`CaseOriginTest`:
- `readsOriginFromRootProcess`: variables on the root, lookup by child id → `Origin("pif-service","PIF")`.
- `missingVariablesMeanInternal`: → `external() == false`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn -f services/workflow-service/pom.xml -B -ntp -Dtest=ServiceOperationTrustTest,CaseOriginTest test`
Expected: FAIL.

- [ ] **Step 3: Implement**

- `ServiceOperationTrust`: JWT-only `require`, keeping `jwt.verifyAnySubject(..., "workflow-service", SCOPE)`. Shared-key mode → 403 `SERVICE_NOT_ALLOWED` "Service task operations require service JWT". Remove `Grant`, the key file and `KEY_HEADER`. On construction, if env `WORKFLOW_TASK_DELEGATION_GRANTS` is non-blank, log one warning that it is ignored (no value).
- `DelegatedTaskService.authorize(task, process, caller, trust)`: pass `caseOrigin.of(task.getProcessInstanceId())` and the element's `app:delegatedService`.
- Add `caseSource`, `caseApplication` to every reserved set listed in Files. In `validateCompletion`, refuse them with `400 RESERVED_WORKFLOW_VARIABLE`.
- Delete the `workflow-task-delegation` block from `application.yml` and line 100 from `deployment/dev.yaml`.

- [ ] **Step 4: Run tests to verify they pass**

Run: same. Expected: PASS. Then `-Dtest=DelegatedTaskAcceptanceTest,PifOrderWorkflowAcceptanceTest,PifDevWorkflowAcceptanceTest test`. Update their setup to start cases with `caseSource` and JWT service auth instead of grants, and keep `PifDevWorkflowAcceptanceTest`'s `Activity_pifEitherApproval` path passing. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add services/workflow-service/src services/workflow-service/deployment/dev.yaml
git commit -m "feat(workflow): service may act only on cases it created; drop per-task grants"
```

---

### Task 3: Verify token B and record single use

**Files:**
- Create: `.../serviceoperation/UserProofVerifier.java`
- Create: `Source/services/workflow-service/src/main/resources/db/migration/V38__service_task_authorizations.sql`
- Modify: `application.yml` (new property), `Source/services/workflow-service/deployment/chart/templates/workflow-service.yaml` and `Source/deployment/service-jwt-local/` overlay (mount `workbench-feature-trust` ConfigMap, env `FEATURE_TRUST_FILE`)
- Test: `src/test/java/.../serviceoperation/UserProofVerifierTest.java`

**Interfaces:**
- Produces: `@Component UserProofVerifier` with `public UserProof verify(String headerValue)`, plus `public record UserProof(String jti, String actor, String application, Instant expiresAt)`. `actor` = `entra-<tid>-<oid>`, lower case.
- Produces: `public void consume(UserProof proof)`, which inserts into `application.used_user_proof`. A duplicate throws 401 `USER_PROOF_REPLAYED`. It must run in the caller's transaction.
- Property: `workflow-task-delegation.gateway-trust-file: ${FEATURE_TRUST_FILE:}`. The file has the same format as pif-service's: a JSON object whose `gateway` member is a public P-256 JWK.
- Tables (V38):
  - `application.used_user_proof(jti VARCHAR(64) PRIMARY KEY, expires_at TIMESTAMPTZ NOT NULL)`
  - `application.service_task_authorization(command_id UUID PRIMARY KEY, caller_service VARCHAR(100) NOT NULL, task_id VARCHAR(64) NOT NULL, revision BIGINT NOT NULL, human_actor VARCHAR(120) NOT NULL, request_hash CHAR(64) NOT NULL, proof_jti VARCHAR(64) NOT NULL, created_at TIMESTAMPTZ NOT NULL)`

- [ ] **Step 1: Write the failing tests** (sign test tokens with a generated P-256 key whose public half is in a temp trust file)

- `validProofReturnsCanonicalActor`: tid `T`, oid `O` (upper-case UUIDs) → `actor == "entra-" + t.toLowerCase() + "-" + o.toLowerCase()`, `application == "pif-tr"`.
- `missingOrNonBearerHeaderIsRequired`: `null`, `""`, `"Token x"`, a value longer than 16000 chars → 401 `USER_PROOF_REQUIRED`.
- `wrongTypOrAudienceIsRequired`: `typ` `workbench-feature+jwt` (token A) → 401 `USER_PROOF_REQUIRED`; `aud` `pif-service` → 401.
- `badSignatureIsRequired`: signed by another key → 401 `USER_PROOF_REQUIRED`.
- `expiredProofIsExpired`: `exp` = now − 1 s → 401 `USER_PROOF_EXPIRED`.
- `lifetimeOver60sIsRequired`: `exp` = `iat` + 61 s → 401 `USER_PROOF_REQUIRED`.
- `futureIssuedBeyondSkewIsRequired`: `iat` = now + 6 s → 401.
- `extraHeaderParamIsRequired`: header contains `jku` → 401.
- `consumeTwiceIsReplayed`: second `consume` with the same jti → 401 `USER_PROOF_REPLAYED`.
- `consumeDeletesExpiredRows`: a row with `expires_at` < now − 5 min is gone after the next `consume`.
- `unconfiguredTrustFileFailsClosed`: blank property → 503 `USER_PROOF_NOT_CONFIGURED`.

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -f services/workflow-service/pom.xml -B -ntp -Dtest=UserProofVerifierTest test`. Expected: FAIL.

- [ ] **Step 3: Implement**

Use Nimbus. Header keys must be exactly within `{alg, typ, kid}`. Check exact `iss`/`sub`/`aud`, `jti` present, `actor.oid`/`actor.tid` as UUIDs, `application` in the allowed set, and `action.method`/`action.target` present. Expiry and skew use the constants. Never include the token in exception messages or logs. `consume` stores `expires_at = exp + 5 min`. Chart: mount the shared trust ConfigMap `workbench-feature-trust` read-only and set `FEATURE_TRUST_FILE`. Since Gateway `2b4d1dd` this is the single six-entry registry (it includes `gateway` and `pif-service`, provisioned with pif-service's `deployment/provision-feature-signing.sh`). Only the `gateway` entry is read.

- [ ] **Step 4: Run to verify they pass**

Run: same. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add services/workflow-service/src services/workflow-service/deployment deployment/service-jwt-local
git commit -m "feat(workflow): verify Gateway-signed user proof with single-use jti"
```

---

### Task 4: `authorize` endpoint, `complete` gated on it, and the required-role check

**Files:**
- Create: `.../serviceoperation/TaskRoleCheck.java`
- Modify: `.../access/WorkbenchRbac.java:30-40` (add `taskRoles`)
- Modify: `.../serviceoperation/DelegatedTaskDtos.java`, `DelegatedTaskService.java` (new `authorize`, `complete` :84-125), `ServiceOperationController.java`
- Test: `src/test/java/.../serviceoperation/TaskRoleCheckTest.java`, `src/test/java/.../acceptance/DelegatedTaskAcceptanceTest.java`

**Interfaces:**
- Consumes: `CaseOrigin`, `ServiceOperationTrust` (Task 2), `UserProofVerifier` (Task 3).
- Produces: `WorkbenchRbac.taskRoles() -> List<TaskRole>`, plus `record TaskRole(String code, String label)`. It calls the Gateway action `"task-roles"` (Task 7).
- Produces: `TaskRoleCheck.require(FlowElement element, String actor) -> void`. It does nothing unless `app:checkRequiredRole` equals `"true"`.
- Produces: `POST /api/v1/internal/task-operations/authorize`, which reads header `X-Workbench-User-Proof`.
  - Request: `DelegatedTaskDtos.AuthorizationRequest(String taskId, String processInstanceId, String taskDefinitionKey, String caseReference, String caseNumber, Long expectedRevision, String commandId, String humanActor)`.
  - Response: `AuthorizationResponse(boolean authorized, String commandId, long revision)`.
- Produces: `complete` refuses with `403 COMMAND_NOT_AUTHORIZED` unless a `service_task_authorization` row matches `command_id`, `caller_service`, `task_id`, `revision` and `human_actor`.

- [ ] **Step 1: Write the failing tests**

`TaskRoleCheckTest`:
- `untickedTaskIsNotChecked`: no attribute → no RBAC call.
- `missingRoleIsRequired`: ticked, role `pif_ops`, user roles `[]` → 403 `TASK_ROLE_REQUIRED`.
- `inactiveOrUntickedRoleIsUnavailable`: role not in `taskRoles()` → 403 `TASK_ROLE_UNAVAILABLE`.
- `blankRoleIsUnavailable`: ticked with an empty `requiredRole` → 403 `TASK_ROLE_UNAVAILABLE`.
- `portalActorOnRoleCheckedTaskGetsRoleRequired`: `rbac.context` throws for a portal identity → 403 `TASK_ROLE_REQUIRED`, not 500.

`DelegatedTaskAcceptanceTest`. Each test starts an external case (`caseSource=pif-service`) with the pif-service JWT and a valid proof for the assignee unless stated:
- `authorizeThenCompleteSucceeds`: `authorize` → 200 `authorized:true`; `complete` with the same `commandId` → `COMPLETED`; the audit row has `userProofJti` and no token text.
- `completeWithoutAuthorizeIsRefused`: → 403 `COMMAND_NOT_AUTHORIZED`.
- `authorizeRefusalStoresNothing`: proof for another user → 403 `USER_PROOF_MISMATCH`; no `service_task_authorization` row and no `used_user_proof` row.
- `nonAssigneeIsRefusedAtAuthorize`: → 403 `TASK_NOT_ASSIGNEE`.
- `candidateMayAuthorizeUnassignedTask`: unassigned task, user in a candidate group → 200.
- `replayedProofIsRefused`: the same proof used twice with different command ids → second gets 401 `USER_PROOF_REPLAYED`.
- `authorizeRepeatWithSameCommandReturnsStored`: same `commandId`, same content, fresh proof → 200 with the same revision; different content → 409 `COMMAND_REPLAY_CONFLICT`.
- `completeRefusedAfterReassignmentSinceAuthorize`: authorize, then reassign to another user (admin), then `complete` → 403 `TASK_NOT_ASSIGNEE` (or 409 `TASK_REVISION_CONFLICT` if the occurrence changed); the task is not completed.
- `lateRedeliveryWorksWithoutProof`: authorize, advance the clock 2 h, then `complete` → `COMPLETED`.
- `otherServiceCannotActOnCase`: JWT subject `reporting` with the scope → 403 `SERVICE_NOT_ALLOWED` at `authorize`.
- `occurrenceAndCommandNeedNoProof`: `GET occurrence` and `GET commands/{id}` without the header → 200.

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -f services/workflow-service/pom.xml -B -ntp -Dtest=TaskRoleCheckTest,DelegatedTaskAcceptanceTest test`. Expected: FAIL.

- [ ] **Step 3: Implement**

`authorize` runs the checks in spec §5.4 order:
1. `trust.require`
2. validation and binding
3. revision
4. `trust.authorize` (Task 2)
5. `verifier.verify`
6. `proof.actor().equals(humanActor.trim())`, else 403 `USER_PROOF_MISMATCH`
7. `TaskRoleCheck.require`
8. `TaskActionAccess.eligibleServiceCompleter`

Then, in one transaction, `verifier.consume(proof)` and insert the authorization row. The hash uses the fields of `hash()` minus `variables`. Controller: add the endpoint, passing `request.getHeader("X-Workbench-User-Proof")`.

`complete`: keep the existing replay path first. Then require the authorization row, re-run `trust.authorize`, `TaskRoleCheck.require` and the eligibility check (via `completeForService`), and add `proof_jti` from the row to the audit details as `userProofJti`.

- [ ] **Step 4: Run to verify they pass**

Run: same, then `mvn -f services/workflow-service/pom.xml -B -ntp clean verify`. Expected: PASS / BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add services/workflow-service/src
git commit -m "feat(workflow): authorize service task commands before the owning service saves"
```

---

### Task 5: External cases in Cases and group voting

**Files:**
- Modify: `.../workflowtask/application/WorkflowTaskService.java`: `claim` :150, :212; `assign` :172, :226; `complete` :243, :283; `response` :383-409; guards :424-438
- Modify: `.../workflowtask/api/TaskResponse.java` (add `String externalApplication`)
- Modify: `.../groupvoting/GroupVotingService.java:222`, plus its vote command guard
- Modify: `.../groupvoting/GroupVotingRecovery.java` (`changeGroup`, behind `PUT /api/v1/tasks/{taskId}/approval-group`)
- Test: `src/test/java/.../acceptance/ExternalCaseTaskAcceptanceTest.java` (create)

**Interfaces:**
- Consumes: `CaseOrigin` (Task 2).
- Produces: `TaskResponse.externalApplication`, which is non-null only for external cases. The UI (Task 12) shows "Handled in <externalApplication>".
- Produces: Cases refusal `403 CASE_HANDLED_EXTERNALLY`, with message `"Handled in <application>. Act from there."`

**This task is the API block; Task 12 is only its UI.** The refusal is enforced in Workflow Service on every user-facing write endpoint, so a direct API call gets the same 403 as the UI:

| Endpoint | External case |
|---|---|
| `POST /api/v1/tasks/{id}/complete` (completion, approval, group vote) | 403 `CASE_HANDLED_EXTERNALLY` |
| `POST /api/v1/tasks/{id}/claim` | 403 `CASE_HANDLED_EXTERNALLY` |
| `PUT /api/v1/tasks/{id}/assignee` | `admin`/`superadmin` only; others 403 `TASK_REASSIGN_FORBIDDEN` |
| `PUT /api/v1/tasks/{taskId}/approval-group` | 403 `CASE_HANDLED_EXTERNALLY` |

The only other way to complete is `POST /api/v1/internal/task-operations/complete`, which needs the service JWT plus an `authorize` backed by token B (Task 4).

- [ ] **Step 1: Write the failing tests** (`ExternalCaseTaskAcceptanceTest`)

All tests call the HTTP endpoints directly (MockMvc with a verified Entra identity), not the service methods, so they prove the API block without any UI:

- `casesCompleteOnExternalCaseIsRefused`: the assignee calls the public complete → 403 `CASE_HANDLED_EXTERNALLY`, message `Handled in PIF. Act from there.`
- `casesClaimOnExternalCaseIsRefused`: → 403 `CASE_HANDLED_EXTERNALLY`.
- `casesVoteOnExternalCaseIsRefused`: group-voting task → 403 `CASE_HANDLED_EXTERNALLY`; `groupVoting.canVote == false`.
- `approvalGroupChangeOnExternalCaseIsRefused`: a supervisor calls `PUT /api/v1/tasks/{id}/approval-group` on a BLOCKED external voting task → 403 `CASE_HANDLED_EXTERNALLY`.
- `directApiCallWithForgedHeadersIsRefused`: `POST /complete` with `X-Actor` set to the assignee and `X-User-Roles: superadmin`, without a verified Entra identity → refused (existing identity filter); with the assignee's verified identity → 403 `CASE_HANDLED_EXTERNALLY`.
- `refusedCallChangesNothing`: after each refused call above, the task is still active with the same assignee and variables, and no `TASK_COMPLETED` audit row exists.
- `adminMayReassignExternalReviewTask`: roles `admin` → 200, audit `TASK_ASSIGNED`; roles `superadmin` → 200.
- `supervisorMayNotReassignExternalTask`: roles `supervisor` → 403 `TASK_REASSIGN_FORBIDDEN`.
- `adminCannotReassignApprovalTask`: an `APPROVAL` action task → 409 `TASK_ASSIGNEE_READ_ONLY` (existing rule kept).
- `taskResponseForExternalCase`: for the assignee, `canComplete == false`, `canApprove == false`, `canReassign == false`, `externalApplication == "PIF"`; for an admin, `canReassign == true`.
- `childProcessTaskOfExternalCaseIsExternal`: a task in a call-activity child → `externalApplication == "PIF"` and complete is refused.
- `internalCaseUnchanged`: a Workbench-created case → `externalApplication == null`; complete, claim and reassign behave as before.
- `legacyDelegatedServiceStillServiceBound`: a case without `caseSource` whose task has `app:delegatedService` → 403 `TASK_SERVICE_BOUND` (existing).

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -f services/workflow-service/pom.xml -B -ntp -Dtest=ExternalCaseTaskAcceptanceTest test`. Expected: FAIL.

- [ ] **Step 3: Implement**

- Add `private CaseOrigin.Origin origin(Task task)`. Every user-facing claim, complete and vote path throws `CASE_HANDLED_EXTERNALLY` when `origin.external()`. Keep `guardUserCompletion`/`guardUserAssignment` for the legacy case.
- User `assign` on an external case: require the `admin` or `superadmin` role code in `identity.roles()`, then call `assignStep` directly. Skip `delegation.guardTask` and `actionAccess.reassign`. Otherwise throw 403 `TASK_REASSIGN_FORBIDDEN`.
- `response`: for external cases, `canComplete = canApprove = false`; `canReassign` = admin/superadmin and the action is in the reassignable list; `externalApplication = origin.application()`.
- Out-of-office cover is not changed (user decision, 2026-12-08). Leave `DelegationService` untouched: a cover delegate can't act on an external case anyway (Cases refuses, `authorize` checks only assignee/candidate).
- `GroupVotingService`: `userActions` also requires `!origin.external()`, and the vote command refuses with `CASE_HANDLED_EXTERNALLY`.
- `GroupVotingRecovery.changeGroup`: refuses with `CASE_HANDLED_EXTERNALLY` for external cases.
- Put each guard in the service method behind the endpoint, before any state change, so every caller of that method is covered, not only the controller.

- [ ] **Step 4: Run to verify they pass**

Run: same, then `mvn -f services/workflow-service/pom.xml -B -ntp clean verify`. Expected: PASS. Fix any existing tests that build `TaskResponse` positionally.

- [ ] **Step 5: Commit**

```bash
git add services/workflow-service/src
git commit -m "feat(workflow): external cases are acted on only from their source application"
```

---

### Task 6: Workflow task roles endpoint and the submit-for-publication check

**Files:**
- Create: `.../access/WorkflowTaskRoleController.java`
- Create: `.../authoring/RequiredRoleSubmissionCheck.java`
- Modify: `.../authoring/PersonalDraftService.java:188-193` (`submit`, after `ready(draft)`)
- Test: `src/test/java/.../authoring/RequiredRoleSubmissionCheckTest.java`, plus one case in the existing personal-draft submit test

**Interfaces:**
- Consumes: `WorkbenchRbac.taskRoles()` (Task 4).
- Produces: `GET /api/v1/workflow-task-roles -> List<WorkbenchRbac.TaskRole>`, with the same access rule as `GET /api/v1/approval-groups`. The designer (Task 11) calls it.
- Produces: `RequiredRoleSubmissionCheck.validate(String bpmnXml) -> void`, which throws `400 REQUIRED_ROLE_MISSING` or `400 REQUIRED_ROLE_UNAVAILABLE`. The message names the task.

- [ ] **Step 1: Write the failing tests**

- `untickedTasksPass`: BPMN without `checkRequiredRole` → no exception, no RBAC call.
- `tickedWithoutRoleIsMissing`: `checkRequiredRole="true"`, no `requiredRole` → 400 `REQUIRED_ROLE_MISSING`, message contains the task name.
- `tickedWithUnlistedRoleIsUnavailable`: role `admin` (never listed) → 400 `REQUIRED_ROLE_UNAVAILABLE`.
- `tickedWithListedRolePasses`.
- Submit test: `saveAcceptsTickedTaskWithoutRole` (save → 200); `submitRefusesTickedTaskWithoutRole` (submit → 400 `REQUIRED_ROLE_MISSING`; the draft stays unsubmitted); `publishDoesNotRecheckRole` (publishing an already-submitted revision makes no RBAC call).
- Controller: `taskRolesListsGatewayResult`: the stubbed `taskRoles()` result is returned as JSON.

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -f services/workflow-service/pom.xml -B -ntp -Dtest=RequiredRoleSubmissionCheckTest test` plus the submit test class. Expected: FAIL.

- [ ] **Step 3: Implement**

Parse with the existing BPMN tooling and walk every `UserTask`, including those in subprocesses. Call the check from `submit` for workflow drafts only, never decision drafts.

- [ ] **Step 4: Run to verify they pass**

Run: same. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add services/workflow-service/src
git commit -m "feat(workflow): workflow task roles lookup and required-role check on submit"
```

---

### Task 7: Gateway "Workflow task role" flag and the `task-roles` lookup

**Files:**
- Create: `DEV/Workbench_API/workbench_gateway_api/src/main/resources/sql/rbac-workflow-task-role.sql` (operator migration, same style as `rbac-optional-remarks.sql`)
- Modify: `src/test/resources/rbac-schema.sql` (add the column)
- Modify: `src/main/java/com/workbench/rbac/RbacService.java:305` (insert), `:360` (update), role list query
- Modify: `src/main/java/com/workbench/rbac/WorkflowRbacController.java:30-55`
- Test: the existing RBAC service test, plus `WorkflowRbacControllerTest` (create if absent)

**Interfaces:**
- Produces: column `rbac.roles.workflow_task_role BOOLEAN NOT NULL DEFAULT FALSE`, with a check that `NOT (workflow_task_role AND code IN ('admin','superadmin'))`.
- Produces: role create/update body field `workflowTaskRole` (boolean); list rows include `workflow_task_role`.
- Produces: workflow RBAC action `"task-roles"`, using permission `rbac.context` in JWT mode (no chart grant change). It returns `[{"code":..,"label":..}]` for active, ticked roles ordered by code. Consumed by Task 4.

- [ ] **Step 1: Write the failing tests**

- `createRoleWithWorkflowTaskRole`: POST `/api/rbac/roles` with `workflowTaskRole:true` → stored true.
- `adminRolesCannotBeTicked`: PATCH role `admin` or `superadmin` with `workflowTaskRole:true` → 400.
- `taskRolesReturnsOnlyActiveTicked`: roles a (ticked, active), b (ticked, inactive), c (unticked) → `[a]`.
- `taskRolesRequiresServiceCredential`: no credential → 401/403, as for `context`.

- [ ] **Step 2: Run to verify they fail**

Run: `mvnw.cmd test -Dtest=<those classes>` (from the Gateway repo). Expected: FAIL.

- [ ] **Step 3: Implement**

Add the column via the operator SQL file (and a `tools` runner entry if that's how `rbac-module-access.sql` is applied). Accept the flag in create/update, writing it to the existing access audit like other role fields. Add the `task-roles` case to the permission switch and the handler.

- [ ] **Step 4: Run to verify they pass**

Run: same, then `mvnw.cmd test`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/sql/rbac-workflow-task-role.sql src/test/resources/rbac-schema.sql src/main/java/com/workbench/rbac src/test/java/com/workbench/rbac
git commit -m "feat(rbac): workflow task role flag and task-roles lookup for Workflow Service"
```

---

### Task 8: Gateway signs token B for workflow-command routes

**Files:**
- Create: `src/main/java/com/workbench/servicebridge/WorkflowCommandRoutes.java`
- Modify: `src/main/java/com/workbench/servicebridge/ServiceChannel.java` (new constant, type and method)
- Modify: `src/main/java/com/workbench/servicebridge/FeatureProxyController.java:39-44`
- Test: `src/test/java/com/workbench/servicebridge/ServiceChannelTest.java`, `FeatureProxyTest.java`, `src/test/java/com/workbench/portal/PortalGatewayHttpTest.java`

**Interfaces:**
- Produces: `WorkflowCommandRoutes.matches(String method, String path) -> boolean`, true only for these (id = 36-char UUID):
  - `POST /api/portal/tr/orders/{id}/submit`
  - `PUT /api/portal/tr/orders/{id}/fields`
  - `POST /api/pif-test/reviews/orders/{id}/submit`
  - `PUT /api/pif-test/reviews/orders/{id}/fields`
  - `POST /api/pif-test/reviews/orders/{id}/ops-decision`
  - `POST /api/pif-test/approvals/{kind}/{orderId}/approve`, where `kind` is exactly `eam` or `client`. This completes `Activity_pifEitherApproval` (and the older `Activity_pifEamApproval` / `Activity_pifClientApproval`) via pif-service `ApprovalTestController`.
- Produces: `ServiceChannel.USER_PROOF = "X-Workbench-User-Proof"` and `ServiceChannel.userProof(String method, String target, User user) -> String` (compact JWT). It throws 403 when the route isn't listed or the user lacks `oid`/`tid`. `application` = `user.claims().get("application")` if present, otherwise `"workbench"`.

- [ ] **Step 1: Write the failing tests**

- `ServiceChannelTest.userProofHasExactClaims`: decode → header `{alg:ES256, typ:workbench-user-proof+jwt, kid:gateway}`; `aud == ["workflow-service"]`; `exp - iat == 60 s`; `actor.application == "pif-tr"` for a portal user and `"workbench"` for a Workbench user; `action.target` equals the requested target, including the query.
- `ServiceChannelTest.userProofRefusedForUnlistedRoute`: `GET /api/portal/tr/orders/{id}` → 403; `POST /api/portal/tr/orders/{id}/submit/x` → 403; `POST /api/pif-test/approvals/other/{uuid}/approve` → 403; `GET /api/pif-test/approvals/eam/pending` → 403.
- `ServiceChannelTest.approvalRouteIsListed`: `POST /api/pif-test/approvals/eam/{uuid}/approve` and `.../client/{uuid}/approve` → token issued.
- `FeatureProxyTest.pifTestSubmitCarriesUserProof`: proxied POST to `/api/pif-test/reviews/orders/{uuid}/submit` → the upstream sees `X-Workbench-User-Proof: Bearer …`; a GET to the same path → absent.
- `PortalGatewayHttpTest.portalSubmitCarriesBothTokens`: upstream sees `X-Workbench-Feature-Authorization` and `X-Workbench-User-Proof`.
- `FeatureProxyTest.browserSuppliedUserProofIsNeverForwarded`: a browser sends `X-Workbench-User-Proof: Bearer forged` on a listed route → upstream value ≠ `Bearer forged`; on an unlisted route → header absent.
- `FeatureProxyTest.userProofNeverInResponse`: the response headers have no `X-Workbench-User-Proof`.

- [ ] **Step 2: Run to verify they fail**

Run: `mvnw.cmd test -Dtest=ServiceChannelTest,FeatureProxyTest,PortalGatewayHttpTest`. Expected: FAIL.

- [ ] **Step 3: Implement**

`userProof` reuses `credentials().signing()`; Workflow Service needs no key in the trust file. In `proxy`, after the existing header copy: `if (WorkflowCommandRoutes.matches(method, path)) outbound.header(ServiceChannel.USER_PROOF, "Bearer " + channel.userProof(method, path + query, user))`. This covers both `legacyPif` and the feature-v2 builder.

- [ ] **Step 4: Run to verify they pass**

Run: same, then `mvnw.cmd test`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/workbench/servicebridge src/test/java/com/workbench/servicebridge src/test/java/com/workbench/portal
git commit -m "feat(gateway): sign user proof for workflow-command routes"
```

---

### Task 9: pif-service authorizes before saving and names its application

**Files:**
- Create: `src/main/java/com/uobkh/pif/workflow/WorkflowRefusals.java`
- Modify: `src/main/java/com/uobkh/pif/workflow/WorkflowClients.java:60-70` (case creation body), plus a new `authorize`
- Modify: `src/main/java/com/uobkh/pif/common/GatewayAuthentication.java` (new `userProof`)
- Modify: `src/main/java/com/uobkh/pif/order/OrderService.java` (`edit` :200, `submitAs` :248-300, `submitReviewed` ~:332, `opsDecision` :392)
- Modify: `src/main/java/com/uobkh/pif/order/ApprovalService.java:97-128` (`approve`), `src/main/java/com/uobkh/pif/order/ApprovalTestController.java:48-54`
- Modify: `src/main/java/com/uobkh/pif/order/ReviewTestController.java:116-146`, `OrderController.java:70-88`, `src/main/java/com/uobkh/pif/portal/PortalService.java:60-73`, `PortalController.java`
- Modify: `workflow/pif-order.bpmn:10-11` (comment: grants are no longer needed)
- Test: `src/test/java/com/uobkh/pif/workflow/WorkflowClientsReviewTest.java`, `src/test/java/com/uobkh/pif/order/ReviewTestControllerTest.java`, `src/test/java/com/uobkh/pif/order/ApprovalTestControllerTest.java`, `src/test/java/com/uobkh/pif/order/ApprovalServiceIntegrationTest.java`, `src/test/java/com/uobkh/pif/portal/PortalControllerTest.java`

**Interfaces:**
- Consumes: the Workflow Service `authorize` endpoint and refusal codes (Task 4); Case API `applicationName` (Task 1); the token B header (Task 8).
- Produces: `WorkflowClients.APPLICATION_NAME = "PIF"`.
- Produces: `WorkflowClients.authorize(WorkflowDecision decision, String userProof) -> void`. On a Workflow 4xx it throws `ApiException(status, code, WorkflowRefusals.message(code))`.
- Produces: `GatewayAuthentication.userProof(HttpServletRequest) -> String`, which needs exactly one `Bearer` header of at most 16000 chars, else 401 `USER_PROOF_REQUIRED`. It never logs the value.
- Changes: `edit`, `submitAs`, `submitReviewed`, `opsDecision` and `ApprovalService.approve` each take an extra `String userProof`. `humanActor` for every route is the canonical `GatewayAuthentication.workflowActor(http)`, or `EntraActor.of(tenant, object)` for the portal.

- [ ] **Step 1: Write the failing tests**

- `WorkflowClientsReviewTest.caseCreationSendsApplicationName`: the request body has `applicationName == "PIF"`.
- `WorkflowClientsReviewTest.authorizeForwardsProofHeader`: the outbound request has `X-Workbench-User-Proof` equal to the input and the body fields of `deliverDecision` minus `variables`.
- `WorkflowClientsReviewTest.authorizeRefusalMapsMessage`: Workflow returns 403 `TASK_NOT_ASSIGNEE` → `ApiException` 403, message `"This task is assigned to someone else."`. Check every §5.7 code maps to its draft message.
- `PortalControllerTest.submitRefusedAtAuthorizeSavesNothing`: authorize stubbed to 403 → response 403; the order status is unchanged, there is no decision row, and there is no audit row.
- `PortalControllerTest.submitWithoutProofIsRefused`: header absent → 401 `USER_PROOF_REQUIRED`; nothing saved.
- `PortalControllerTest.retryOfSubmittedOrderNeedsNoProof`: order already SUBMITTED at this version, no header → redelivers the stored decision (as today).
- `ReviewTestControllerTest.opsDecisionAuthorizesWithCanonicalActor`: the authorize body has `humanActor` matching `entra-<uuid>-<uuid>`.
- `ReviewTestControllerTest.editThatCompletesNoTaskSkipsAuthorize`: an edit on a non-RETURNED order makes no authorize call.
- `ApprovalServiceIntegrationTest.approveRefusedAtAuthorizeSavesNothing`: authorize stubbed to 403 → no approval row, no decision row, client not marked accepted.
- `ApprovalServiceIntegrationTest.repeatApprovalRedeliversWithoutProof`: approval already recorded, no proof → redelivers the stored decision (as today).
- `ApprovalTestControllerTest.approveForwardsUserProof`: authorize receives the request's `X-Workbench-User-Proof` and `humanActor` = `workflowActor`.

- [ ] **Step 2: Run to verify they fail**

Run: `mvn -B -ntp -Dtest=WorkflowClientsReviewTest,PortalControllerTest,ReviewTestControllerTest test`. Expected: FAIL.

- [ ] **Step 3: Implement**

In each command, call `workflow.authorize(prepared, userProof)` right after `prepareDecision` and before directory lookups, template rendering and the save transaction (spec §5.6). Skip it on the redelivery branch. The `/api/v1/orders/...` routes in `OrderController` get no token B from the Gateway and will be refused `USER_PROOF_REQUIRED`; that is intended. `WorkflowRefusals.message` holds the §5.7 messages; unknown codes give "This action could not be completed."

- [ ] **Step 4: Run to verify they pass**

Run: same, then `mvn -B -ntp verify`. Expected: PASS / BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add src workflow/pif-order.bpmn
git commit -m "feat(pif): authorize workflow commands with user proof before saving"
```

---

### Task 10: Access Module "Workflow task role" tick box

**Files:**
- Modify: `DEV/Workbench/workbench_appshell/mfe-admin/src/RbacForm.jsx:7-8` (initial state), `:55-66` (the roles/groups block, which now spans several lines and includes the role reactivation notice as of appshell `cdecdae`), `mfe-admin/src/rbac.js` (payload)
- Test: `mfe-admin/test/rbac.test.js`

**Interfaces:**
- Consumes: Gateway role field `workflowTaskRole` and row column `workflow_task_role` (Task 7).

- [ ] **Step 1: Write the failing tests**

- `rolePayloadIncludesWorkflowTaskRole`: the form state `workflowTaskRole:true` → the request body has `workflowTaskRole:true`.
- `adminRolesHideWorkflowTaskRole`: the row code is `admin` or `superadmin` → no checkbox is rendered or sent.

- [ ] **Step 2: Run to verify they fail**

Run: `npm test` in `mfe-admin`. Expected: FAIL.

- [ ] **Step 3: Implement**

Add a checkbox "Workflow task role" with help text "Can be required on workflow tasks completed in external applications". It's shown for roles on both create and edit, initialised from `row.workflow_task_role`. Place it inside the roles block after the "Active" checkbox. Leave the existing reactivation notice and the "Reactivate role" button label unchanged.

- [ ] **Step 4: Run to verify they pass**

Run: `npm test`, then `npm run build`. Expected: PASS. UI check: open Access Module → Roles → edit a role, toggle the box, save, reload → the state persists; `admin` shows no box.

- [ ] **Step 5: Commit**

```bash
git add mfe-admin/src mfe-admin/test
git commit -m "feat(admin): workflow task role flag on roles"
```

---

### Task 11: Designer "Check required role?" and the role picker

**Files:**
- Create: `frontend/flowable-shared-components/src/components/WorkflowTaskRoleField.tsx` (+ `.test.tsx`), modelled on `ApprovalGroupField.tsx`
- Modify: `frontend/flowable-shared-components/src/bpmn/appModdle.ts:31` (add `checkRequiredRole`, `requiredRole`)
- Modify: `frontend/flowable-shared-components/src/components/PropertiesPanel.tsx:258-270` (user task section)
- Modify: `frontend/flowable-shared-components/src/api/client.ts:168` (add `workflowTaskRoles`), `src/api/types.ts` (`WorkflowTaskRole { code: string; label: string }`)

**Interfaces:**
- Consumes: `GET /api/v1/workflow-task-roles` (Task 6).
- Produces: BPMN attributes `app:checkRequiredRole="true"` and `app:requiredRole`, read by Tasks 4 and 6.

- [ ] **Step 1: Write the failing tests**

- `WorkflowTaskRoleField.test.tsx > lists only returned roles`: the API returns `[{code:'pif_ops',label:'PIF Ops'}]` → one option, "PIF Ops".
- `PropertiesPanel test > tick shows picker`: unticked → no picker; ticked → picker visible and `app:checkRequiredRole` is `"true"`.
- `PropertiesPanel test > untick clears both attributes`: after unticking, `app:checkRequiredRole` and `app:requiredRole` are both removed.
- `PropertiesPanel test > read-only disables both controls`.

- [ ] **Step 2: Run to verify they fail**

Run: `npm run test:flowable` in `frontend`. Expected: FAIL.

- [ ] **Step 3: Implement**

The checkbox label is "Check required role?" with help text "Checked only when the case is created by an external application". The picker shows only when ticked. Saving a draft never blocks on it. A submit refusal (`REQUIRED_ROLE_MISSING`/`REQUIRED_ROLE_UNAVAILABLE`) is shown through the existing submit error display.

- [ ] **Step 4: Run to verify they pass**

Run: `npm run test:flowable` and `npm run build`. Expected: PASS. UI check: the designer user task → tick → pick a role → save draft; tick with no role → save works and submit shows the refusal naming the task.

- [ ] **Step 5: Commit**

```bash
git add frontend/flowable-shared-components/src
git commit -m "feat(designer): check required role tick box and workflow task role picker"
```

---

### Task 12: Cases shows "Handled in <application>" and no actions (UI side)

Direct API calls are blocked server-side by Task 5 (Workflow Service) and Task 15 (Gateway legacy routes). This task only changes what the screen shows; hiding buttons is never the guard.

**Files:**
- Create: `frontend/flowable-shared-components/src/components/ExternalTaskNotice.tsx` (+ `.test.tsx`)
- Modify: `frontend/flowable-shared-components/src/api/types.ts:170-176` (`externalApplication?: string | null` on `WorkflowTask`)
- Modify: `mfe-cases/src/pages/CaseDetailPage.tsx` (~:188), `mfe-cases/src/pages/CasesPage.tsx` (~:149, :215)
- Test: `mfe-cases/src/pages/CaseDetailPage.test.tsx`, `CasesPage.test.tsx`

**Interfaces:**
- Consumes: `TaskResponse.externalApplication`, `canComplete`, `canApprove`, `canReassign` (Task 5). Buttons already follow those flags (`canApproveTask`, `CaseTaskAssignee`).

- [ ] **Step 1: Write the failing tests**

- `ExternalTaskNotice > renders text only`: `externalApplication: '<b>PIF</b>'` → the visible text is exactly `Handled in <b>PIF</b>`, with no `<b>` element.
- `CaseDetailPage > external task shows notice and no action buttons`: a task with `externalApplication:'PIF'` and all `can*` false → text "Handled in PIF"; no Approve/Complete buttons.
- `CaseDetailPage > admin sees reassign on external task`: `canReassign:true` → the assignee control is enabled.
- `CasesPage > external task row shows notice`.
- `CaseDetailPage > server refusal is shown`: a mocked complete returning 403 `CASE_HANDLED_EXTERNALLY` (for example from a stale page) shows the server message "Handled in PIF. Act from there." and leaves the task unchanged.

- [ ] **Step 2: Run to verify they fail**

Run: `npm test` in `mfe-cases`. Expected: FAIL.

- [ ] **Step 3: Implement**

Render `ExternalTaskNotice` next to the task where action buttons would be, only when `externalApplication` is set.

- [ ] **Step 4: Run to verify they pass**

Run: `npm test` and `npm run build` in `mfe-cases`. Expected: PASS. UI check: Cases list and case detail for a PIF case show "Handled in PIF" with no action buttons; an internal case is unchanged; no console errors.

- [ ] **Step 5: Commit**

```bash
git add frontend/flowable-shared-components/src mfe-cases/src
git commit -m "feat(cases): show the handling application on external case tasks"
```

---

### Task 15: Gateway removes the legacy Flowable REST task write routes

`DEV/Workbench_API/workbench_gateway_api/src/main/java/com/workbench/workflow/WorkflowController.java:131-160` exposes `POST /api/workflow/tasks/{id}/claim` and `/complete`. They call a separate Flowable REST server (`FLOWABLE_BASE_URL`, configured only in the Gateway's `docker-compose.yml`) with an admin account, so they bypass every Workflow Service check. No UI or test calls them (checked 2026-12-08). Remove them so no direct API path can claim or complete a task outside Workflow Service.

**Files:**
- Modify: `src/main/java/com/workbench/workflow/WorkflowController.java` (delete the `claim` and `complete` handlers; keep the read routes)
- Test: `src/test/java/com/workbench/workflow/WorkflowControllerTest.java` (create)

- [ ] **Step 1: Write the failing test** `legacyTaskWriteRoutesAreGone`: `POST /api/workflow/tasks/x/claim` and `POST /api/workflow/tasks/x/complete` → 404 or 405, and no outbound call to `FLOWABLE_BASE_URL`.
- [ ] **Step 2: Run it to verify it fails.** Run: `mvnw.cmd test -Dtest=WorkflowControllerTest`. Expected: FAIL (the routes exist).
- [ ] **Step 3: Delete the two handlers** and any helper used only by them.
- [ ] **Step 4: Run it to verify it passes.** Run the same command, then `mvnw.cmd test`. Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/workbench/workflow/WorkflowController.java src/test/java/com/workbench/workflow/WorkflowControllerTest.java
git commit -m "fix(gateway): remove legacy Flowable REST task claim and complete routes"
```

---

### Task 13: Docs and ADR (Source)

**Files:**
- Create: `Source/docs/decisions/ADR-028-service-task-user-proof.md`
- Modify: `Source/docs/pif-service-integration.md:25-43`, `Source/docs/generic-service-integration.md`, `Source/docs/api.md`, `Source/docs/availability-delegation.md:305-312`, `Source/docs/workflow-cases-service-jwt-consumer-guide.md:181-184`, `Source/HANDOFF.md`

- [ ] **Step 1: Write the ADR**

Record these decisions:
- the Gateway registration is the only service list (dropping the receiver-side second lock for task completion, with spec §5.2's reason);
- token B;
- external handling per case;
- the required-role tick box;
- shared-key mode refuses.

- [ ] **Step 2: Update the docs listed**

Cover the new endpoint, the refusal codes, `applicationName`, the protected variables, and the removal of `WORKFLOW_TASK_DELEGATION_GRANTS`. In `availability-delegation.md`, only note that cover delegates cannot act on external cases (no behaviour change). Rewrite HANDOFF (under ~100 lines).

- [ ] **Step 3: Check consistency**

Run: `grep -rn "WORKFLOW_TASK_DELEGATION_GRANTS" docs services --include=*.md --include=*.yml --include=*.yaml`
Expected: only the ADR/history mentions it, as removed.

- [ ] **Step 4: Commit**

```bash
git add docs HANDOFF.md
git commit -m "docs: service task user proof, external cases and ADR-028"
```

---

### Task 14: Local deploy and end-to-end check

Run by one deploy worker after Tasks 1–13 are reviewed, following the user's "Local deploy after review" rules.

- [ ] **Step 1:** Each repo builds a candidate image from its task commit: `case-api`, `workflow-service`, `workbench-gateway`, `pif-service`, appshell frontends.
- [ ] **Step 2:** Tag the running images `rollback-<yyyymmdd-hhmm>`. Back up the Workflow Service, Case API and `entra_access` databases.
- [ ] **Step 3:** Run the gated migrations: Case API `V21`, Workflow Service `V38`, Gateway `rbac-workflow-task-role.sql`.
- [ ] **Step 4:** Deploy in this order: Case API, Workflow Service (with the trust file mounted and the grants variable removed), Gateway, pif-service, frontends.
- [ ] **Step 5:** Tick one role (for example `pif_ops`) as a workflow task role. Enable `PIF_PORTAL_WORKFLOW_COMMANDS_ENABLED` locally only.
- [ ] **Step 6: Playwright e2e** (`PIF_TR_EAM_UI` TR app + appshell):
  - TR Submit by the assigned TR → order SUBMITTED, workflow task completed;
  - TR Submit by a non-assignee TR → refusal message shown, the order is still awaiting, no decision row;
  - Cases shows "Handled in PIF" with no buttons; an admin reassign works;
  - direct API calls through the Gateway (Playwright `request` with the assignee's session) to `/api/v1/tasks/{id}/complete` and `/claim` on the PIF task → 403 `CASE_HANDLED_EXTERNALLY`; `/api/workflow/tasks/{id}/complete` → 404;
  - PIF approval test page (EAM or client) approve by the assignee completes `Activity_pifEitherApproval`; by another user it is refused and nothing is saved;
  - the designer refuses submission of a ticked task with no role.
- [ ] **Step 7:** Smoke: pods healthy, no startup errors, the startup log has no token values. Record the image tags and rollback commands in each repo's HANDOFF.

Rollback: the previous images of all four services and frontends, plus restoring `WORKFLOW_TASK_DELEGATION_GRANTS`. The new columns and tables are additive and can stay.
