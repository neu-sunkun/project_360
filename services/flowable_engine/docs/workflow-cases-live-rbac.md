# Workflow and Cases live updates and RBAC

The 2026-10-23 Cases refinement supersedes only the full-data browser fallback
description below for protocol-2 connections. Case API V8 commits durable intake
before ACK and notification revisions with status/history; scoped revision signals
and retained browser retries repair missed delivery. Unversioned servers retain
compatibility polling. All backend/other-module recovery timers remain. Serving
Case Flyway is disabled: run tools.MigrateApplication before replacement (separate
Helm hook in dev). Release Case API then DEV mfe-cases only. See ADR-022.

Phase 1/2 extension, 2026-10-22. This supersedes the local-only group selector and
short recurring refresh descriptions in earlier feature notes. Shared email
Notification application code and unrelated Workbench modules are outside scope.

| Area | Current change |
| --- | --- |
| Cases and execution views | Authorized SSE invalidations, coalesced REST refresh, focus/reconnect refresh and a visible-page 60-second recovery check replace the 15-second loop. |
| Group voting | Committed task/audit changes invalidate the current stage query. Only pending/blocked stages retain a 60-second fallback; terminal stages stop refreshing. |
| Dependency review | Publication wakes durable work after commit; checkpointed batches continue until drained. SSE and a 60-second fallback replace the 10-second draft review check. Unsaved BPMN is retained. |
| Case notifications and email producer | After-commit wakeups accelerate existing leased outboxes. The former 2-second/1-second dispatch loops become 60-second recovery checks. Email transport remains the existing broker. |
| Case status projection | RabbitMQ events call the existing idempotent HTTP projection. The former 15-second reconciliation becomes a 60-second fallback. |
| Delegation | Task/rule changes retain durable event work. Live invalidations refresh the screen; the 60-second due-period/expired-lease safety check remains. Exact expiry is independently enforced when acting. |

The new 15-second SSE heartbeat writes no domain state and performs no page reload.
DEV's hostFetch transport correction (2026-10-22) requests SSE through the existing
authenticated Axios fetch/stream adapter and passes the readable body directly.
This prevents buffering invalidations until connection completion while the
separate bell already streams. Cases-only replacement; no Source backend, schema,
platform or endpoint change. The production-bundle loopback HTTP test verifies a
visible row refreshes while the stream remains open and unmount closes it.
Case heartbeats verify identity without querying Workflow task membership.
It checks identity/session validity so a long-lived stream cannot retain revoked
access. Connections last at most four minutes, with six per actor per replica and
2,000 per replica. Reconnect and fallback reads recover missed invalidations.

## Authorization and groups

Gateway `POST /api/rbac/internal/workflow` is a private, read-only service lookup.
It requires the existing server-only execution recovery gateway key. User identity
lookups verify the original Entra token, then resolve current PostgreSQL RBAC
access. Workflow independently verifies its delegated tokens. Browser role/actor
headers cannot grant RBAC superadmin.

`GET /api/v1/approval-groups?search=&page=0&size=50` selects active RBAC groups with
`source=LOCAL` (locally managed in Access Rights), filtering before search/paging, using
stable `rbac-<UUID>` identifiers, not a copied local catalog. Runtime resolves
enabled members before applying the existing eligibility, creator exclusion,
snapshot, 100-member bound, thresholds and locking rules. Existing published
`local-*` references retain their operator catalog for compatibility; no published
definition or active voter snapshot is silently rewritten. Existing saved Entra
RBAC IDs also remain resolvable for execution; only the choices for new selections
are narrowed. LOCAL RBAC groups retain rbac-UUID IDs, distinct from legacy local-*
operator IDs. Membership grants no application role by itself. No approval-purpose
schema flag or automatic group/member creation is introduced. Eligibility and the
100-member bound remain runtime checks. The approved nonempty refinement filters
memberCount>0 before search/paging, using enabled/non-suspended/non-deleted member
counts; empty groups can be configured in Access Rights but are not new choices.

Superadmin can choose a cross-department delegate. The only exception is department
equality: enabled Singapore Member accounts, a nonempty department, shared
transitive Entra group and availability checks remain. V21 records the authorizing
actor on that rule. Runtime and delegated decisions recheck the authorizer's
current superadmin status; revocation prevents continued use of the exception.

Case API derives identity server-side. Superadmin sees all cases. Other users see
cases they created or whose current active assigned/candidate tasks require their
action, including native reusable children. Scope is applied to SQL before count,
search and pagination. Detail, attachments, sync and retry routes use the same
scope and return 404 outside it. Case-linked Workflow task/detail/history reads
use native root CASE ancestry. Global execution monitor, incident and dead-letter
authorization remains unchanged and is not part of the Cases permission boundary.

Case API's private Workflow projection/start endpoints are under
`/api/v1/internal/case-workflows`, authenticated with the existing Case service key.
Only native CASE execution detail/tasks can be projected. Catalog, CASE start,
failed CASE reconciliation and the existing authenticated CASE restart are
supported. This path grants no user decision capability. Private creator lookup
`GET /api/v1/internal/cases/{id}` avoids a recursive user-visibility lookup.

## Persistence and transport

V21 adds nullable `delegation_rule.department_override_actor` and
`application.workflow_change_outbox`. Native Flowable events and existing audits
capture invalidations in their successful transaction. Rollbacks publish nothing.
A token-leased dispatcher publishes outside the transaction, waits for broker
confirmation and preserves pending work on failure. Duplicate delivery is safe;
delivered rows have bounded hourly cleanup after 24 hours. No ACT_* queries or
Case database reads are added to Workflow.

The separate in-app RabbitMQ uses durable topic exchange `workflow-changes` and
queue `workflow-changes.cases`. Per-replica exclusive live queues fan out to all
local SSE clients. Workflow's user publishes domain changes and the existing
`workbench-inbox` envelope; `case-events` consumes only its case queues. Inbox
receipts remain the idempotency authority. Broker recovery wakes pending work;
60-second recovery also covers application restarts and missed wakeups. Transient
failures use bounded backoff. Case projection failure retains the existing durable
Case reconciliation path rather than an unlimited broker requeue loop.

## Deployment and rollback

EKS dev now enables this existing integration using the shared-key design. See
[EKS setup checklist](eks-workflow-cases-checklist.md) for required Secret entries,
mounts, broker/network prerequisites and release acceptance. Both Source dev values
require the actual EKS `workflowCases.brokerHost`; an empty value blocks Helm
rendering. Existing DB Secrets retain their separate DB passwords. Shared Secret
`workflow-cases-credentials` holds `WORKFLOW_RABBIT_PASSWORD` for Workflow Service,
`CASE_EVENTS_RABBIT_PASSWORD` for Case API and their shared `case-api.key`.
Both services read the key through `workflowCases.caseSecretName`.
An omitted/empty value preserves older
combined-Secret overlays. Entra user/session/current-case checks remain unchanged; the unfinished
Entra service-token replacement is excluded.

Runtime feature flags default off; EKS dev values explicitly enable them. Append `deployment/compose.workflow-cases.local.yml`
to **all** saved Source overlays. Keep existing Entra/Graph settings, publisher,
recovery and local group mounts. Prepare credentials/topology with:

```powershell
pwsh -File deployment/initialize-workflow-cases.local.ps1 `
  -GatewayRepository ../../workbench_gateway_api `
  -SharedServicesRepository ../shared_services
```

The initializer preserves existing passwords and refuses to manufacture missing
credentials for an existing broker volume. Sharedservices' existing database
helper adds only missing inbox objects/grants on the current Workbench database.
No database or existing infrastructure container is recreated. Email broker ports
5672/15672 remain; new local in-app ports are loopback 5673/15673, inbox 8083.
No shared Notification source changes are required.

Release the gateway integration and shared inbox/broker first. Run
`tools.MigrateApplication` from the new Workflow image with existing DB settings
before replacing Workflow; runtime Flyway remains off. Then release Case API and
only DEV frontend, mfe-cases and mfe-delegation. Preserve rollback images and
private runtime settings. V21 is additive; do not drop its outbox or rewrite
immutable published/audit data on rollback. Keep Workbench RBAC active during
rollback and supply `WORKBENCH_RBAC_URL` to both services in every profile.

Cloud `deployment/workflow-cases-cloud.example.yml` wires an opt-in Secret mount
in each owned chart. Supply real gateway/broker hosts and Secret references
through the environment's release process. Allow service HTTP to gateway, mutual
Workflow/Case HTTP and AMQP(S) egress, plus existing Entra/Graph egress; retain
browser same-origin routing, SSE buffering-off and at least 300-second proxy read
timeout. TLS uses the JVM trust store with hostname verification. No IAM or new
public port is required. Workers use DB leases and idempotent projection across
replicas; local live caches are disposable. Four bounded wakeup threads per
Workflow replica and bounded SSE clients require memory/load observation under
the existing 1.5 GiB/1 GiB limits. Shutdown is bounded by a 20-second Spring phase
under the existing 30-second pod grace. Cloud deployment is not proven locally.

Local activation completed on 2026-10-22 after explicit user approval. Gateway
`-WorkflowCasesOnly -InboxRabbit` retains common inbox/export gates and defers
only the PDPA permission check; the default deployment still requires PDPA.
`-CutoverFromNode -BackupDirectory <private directory>` remains required when an
old writer runs. The PIF volume was backed up and the legacy container is retained
stopped; Java owns the PIF routes. Never start both writers together. No PDPA
database was created. Backend and three UI containers are healthy with saved
overlays and credentials preserved. V21 succeeded; private read contracts,
public identity rejection, broker consumers and served asset integrity were
verified. Real signed-in role/department/bell/PIF acceptance remains separate.

## Task command authorization (2026-11-18)

Task visibility grants no command authority. Public claim, reassignment and completion
commands prefer the independently verified Entra identity over supplied actor/role
headers. Existing delegation guards run before task-action checks. Internal service
methods retain their existing contract.

Completion requires the current assignee; an unassigned task requires a candidate
user or current candidate-group membership and is claimed by the actor in the same
transaction before completion. Candidate groups reuse current RBAC `rbac-<id>`, raw
Entra object ID and canonical tenant-qualified `entra-group-<tenant>-<id>` identities.
Supervisor/superadmin roles grant reassignment, never another person's completion.
Claim requires self plus candidacy. Reassignment requires the current assignee or
`sup`, `supervisor`, `hod`, `superadmin`; APPROVAL reassignment remains read-only.

CASE-root APPROVAL and REVIEW completion additionally excludes the case creator,
including through reusable children. Creator resolution uses Case API's existing
private lookup and fails closed. SUBMIT_INFORMATION, ACKNOWLEDGE and COMPLETE do
not use creator exclusion. Group voting retains its existing independent checks.

TEST roots permit only the tester recorded by the immutable root PROCESS_STARTED
audit event to act with a chosen assignee; workflow variables never grant this
exception. PersonalDraftTests already records that actor, so no migration is needed.
Other actors retain ordinary assignment/candidate checks. TEST starter APPROVAL hints
canApprove/canComplete are enabled after claiming for the chosen test assignee.
canReassign applies the same action allowlist to testers; APPROVAL stays false.
ApprovalTestPanel uses allowTestClaim directly and does not depend on canReassign.

Task reads expose canComplete/canReassign/canApprove hints for the verified viewer;
commands reauthorize independently. Missing identity or unavailable authorization
reads disables hints. Unknown raw task IDs return 404 in the visibility filter,
including percent-encoded variants, rather than bypassing case visibility.

### Task authorization review refinements

TEST authority additionally requires an `authoring_test_<32 hex digits>` native
root definition and the server-written `draft:<UUID>:r<positive revision>` reference.
The same origin resolver is used by task policy and delegation (single and batch).
Repeated agreeing PROCESS_STARTED actors are accepted; missing/conflicting actors
confer no tester exception. Published-version TEST starts remain available publicly,
but reject any case-insensitive `draft:` originReference. Public workflow creation
and copying reserve the `authoring_test_` prefix (case-insensitive), including keys
generated from names. Workflow Service rejects public CASE starts. Case API uses
the authenticated internal start route.

Creator reads accept nonempty service/local identities from the owning Case service,
retaining case-number matching and transport failure denial. Exact identity equality
still excludes the creator; group voting keeps its separate verified-Entra creator
rule. Creator HTTP resolution precedes delegation participant locks. Found root ancestry, origin and starter reads are reused only within one request;
absent/null reads are retried after engine creation/flush. Creator failures use an
explicit per-root, per-request failure marker so an outage causes one lookup attempt
while commands still fail closed and completion/approval hints remain false.

A supervisor can hand work to someone else, but can assign themselves only if they
are already a candidate (unless already the assignee). The same trimmed assignee
is used for permission checks and assignment. Unverified role headers grant no
elevated power. Task commands that rely on candidate-group membership require
current Workbench RBAC verification.

Routine public task refusals are returned outside the outer engine command so they
do not generate Flowable ERROR stack traces. Command checks and mutation retain
one engine context/revision, and process completion audit runs after that context
flushes, within the same successful Spring transaction. Auto-claim records its audit
without building a discarded task response. Invisible and unknown task IDs return
identical 404 TASK_NOT_FOUND / Task not found responses.

Task hints fetch identity links, tester authority and delegation validity once per
task and reuse them for canComplete/canApprove/canReassign. The shared canonical
Entra actor predicate is owned by DelegationEntraTokens. Generic request cache keys
belong to each caller; shared ancestry reads use WorkflowCaseAccess.history.
Completion validation has one implementation inside the task failure handler;
invalid public completions retain REQUIRES_NEW TASK_COMPLETION_FAILED incidents
without Flowable ERROR stack traces. Full action authorization runs once inside
the command context; creator prefetch alone precedes delegation locks.

Known legacy PIF limitation: pif-service completeVerifyTask sends the TR/EAM user
as X-Actor rather than the configured verifier assignee, so the public task route
refuses it in legacy/gateway-key modes. Live PIF uses the internal delegated task
operations with a service JWT scoped to `workflow.task.complete.service` and an
explicit grant for the workflow task. See [PIF adapter integration](pif-service-integration.md).

Case detail and public workflow sync/retry/status updates load the bound numeric
case ID through `CaseService.getVisible`, applying creator/current-action scope
in the same SQL query as the case read. Invisible cases return 404 CASE_NOT_FOUND
("Case not found"). Visibility does not depend on the raw URI spelling. The access
filter verifies identity/session and supplies the server-derived request scope;
internal/background callers retain the unscoped `get` method.
