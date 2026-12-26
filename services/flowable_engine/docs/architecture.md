## Spring Boot dependency baseline (2026-10-28)

Source Workflow Service and Case API now target Spring Boot 4.1.2, springdoc 3.2.0
and Java 21. Flowable remains 8.0.0. The same Boot target is configured in the nine
current sibling Java service projects. Service ownership, public contracts,
database schemas, deployment boundaries and trust controls stay unchanged.
See [the upgrade report](spring-boot-4.1.2-upgrade-report.md) for compatibility
changes, validation and the separate deployed-runtime status.

## Department period visibility (2026-10-26)

Workflow Service permits all authenticated Delegation users to read colleague
periods from the exact current Entra department through its existing paged list.
Identity/department resolution and SQL scoping precede counts/data; role-free
period visibility grants no cross-owner audit, metadata, attention or writes.
Owner-only mutation and reviewer-gated evidence policy remain separate. Existing
Graph batching, bounded paging, repeatable reads and live channels are retained.
Only Workflow Service and DEV mfe-delegation1.3.3 release; no platform changes.

## Stable session-scoped Case browsing (2026-10-23)

V10 private database projections freeze Case list order/membership/display for
paging. Tokens bind current actor/session/filters; current scope still filters
every read. Gateway's existing private lookup verifies persisted session without
idle activity. Existing recovery removes invalid-session/expired cache. DEV later
pages prompt Refresh; Refresh/filter changes create a new set and reset page1.
Resource cost is temporary DB storage/I/O, bounded by quotas/expiry; see ADR-024.

## Stable session-scoped Case browsing (2026-10-23)

V10 private database projections freeze Case list order/membership/display for
paging. Tokens bind current actor/session/filters; current scope still filters
every read. Gateway's existing private lookup verifies persisted session without
idle activity. Existing recovery removes invalid-session/expired cache. DEV later
pages prompt Refresh; Refresh/filter changes create a new set and reset page1.
Resource cost is temporary DB storage/I/O, bounded by quotas/expiry; see ADR-024.

## Case creator results (2026-10-23)

Case API V9 captures creator result intent with business status/history. Its
existing worker sends ordered UUID events to private gateway case-results intake
over current gateway trust. Validated creator/tenant/result uses existing shared
personal inbox batch receipts; retries and Clear all preserve deduplication.
Release gateway then gated Case API only. See ADR-023.

## Case creator results (2026-10-23)

Case API V9 captures creator result intent with business status/history. Its
existing worker sends ordered UUID events to private gateway case-results intake
over current gateway trust. Validated creator/tenant/result uses existing shared
personal inbox batch receipts; retries and Clear all preserve deduplication.
Release gateway then gated Case API only. See ADR-023.

## Durable Cases recovery and revisions (2026-10-23)

Case API V8 persists event work before ACK and notification revisions with each
successful status/history transaction. Leased retries never make decisions.
Current-scope revisions in REST headers and SSE signals repair missed delivery
across replicas. DEV Cases has retained retries/watchdog and no healthy protocol-2
60-second full-data refresh. Other-module/backend timers remain. A separate Case
migration gate precedes image replacement; serving Flyway is disabled. See ADR-022.

## Owner-managed availability and department reads (2026-10-22)

DelegationVisibility separates owner-only period writes from read-only review.
Verified supervisor/HOD/superadmin roles may read another owner's periods only
after current exact nonblank directory department matching. Search binds that
department in Graph before pagination; public audit/export and incoming-cover
queries constrain period-owner IDs before SQL count/order/paging. Normal users'
scope contains their own ID only, including alternate read paths. Existing live
connections recheck the same policy during heartbeat/invalidation; directory
failure closes cross-owner subscriptions. No new polling loop is introduced.
Workflow remains the authorization boundary; DEV mfe-delegation1.2.0 hides all
cross-owner write controls, exposes attention read failures and holds a native
processing modal throughout writes and refresh. This supersedes earlier supervisor
period-management permissions. Persisted schedules, snapshots, task authorization
and audit evidence remain unchanged. No schema or platform impact.

## Workflow/Cases live updates and RBAC (2026-10-22)

Group approval authoring uses authenticated group metadata (id/name/memberCount)
for independent selected-group bounds, unaffected by catalogue paging/search.
Server Validate/Publish re-resolve distinct members and reject either threshold
above that count. Draft values remain editable/incomplete, without clamping or
published changes. Runtime creator exclusion/directory/availability/deadlock and
fixed voter snapshot rules remain authoritative. No schema or platform change.

Approval-group catalogue choices are active LOCAL-source RBAC groups with enabled
members, filtered in
the owning gateway SQL before search/paging. Existing saved Entra/legacy group IDs
still resolve, preserving published workflows/snapshots. Local membership grants
no application role on its own. This refinement needs gateway and DEV editor/Cases
UI replacement only, with no schema/platform/Workflow Service change.

V21 captures native task/process/audit changes transactionally. Confirmed in-app
RabbitMQ fanout feeds authorized SSE invalidations and idempotent Case projection;
post-commit wakeups replace short dispatch loops while 60s durable recovery remains.
Gateway owns private RBAC lookup; Workflow validates Entra independently. Case API
owns creator/action SQL scope and private creator projection. Superadmin comes
from current RBAC, and only department equality can be excepted for delegation.
No cross-service database or ACT_* access. Global workflow operations stay at
their existing boundary. See [contracts and rollout](workflow-cases-live-rbac.md).

## Approval action presentation (2026-10-21)

Task canApprove is derived during existing reads without more database/Graph
requests. Matching validated Entra assignment is required for ordinary active
approval tasks; group tasks reuse canVote. No header/role-only grant or command
authorization change. Optional frontend capability hides other viewers' controls
and leaves full progress visible. Source then Cases release; no schema/platform.

## Explicit paused voting recovery (2026-10-21)

An Entra supervisor can replace only a BLOCKED, vote-free member snapshot under
the stage lock. Original CASE creator/directory and both unchanged thresholds
are revalidated. Public native MI voter creation precedes placeholder deletion;
full before/after evidence, reason, snapshot/status and engine changes commit
atomically. Invalid groups leave the stage untouched. Active/decided stages stay
fixed. Existing audit stores replaced evidence; no new ledger/schema/background
worker. Optional task capabilities keep old clients read-only. Source then Cases
release only. See group-voting.md and ADR-019.

## Minute-based current-start validation (2026-10-21)

New precise availability accepts the current whole minute and rejects earlier
minutes. Validation repeats after directory calls and locks before insert, so
the UI's current-time default works without accepting expired stale windows.
Exact end-exclusive authority, edit guards, events and 60-second fallback remain.
UI1.1.4 computes one-minute defaults locally in Singapore time; no additional
polling, API shape, schema, platform or configuration changes are needed.

## Pending-task audit projection (2026-10-21)

Public delegation list/export retain only events associated with active native
runtime tasks, including Needs attention. Read-only REPEATABLE_READ authorizes
and filters audit candidates first, resolves their task IDs through public
TaskService batches of 200, and applies membership before count, Singapore/status
ordering and paging. This avoids stale transfer projections and keeps CSV aligned.
Configuration-only/inactive task records remain in append-only storage; internal
historical reads and snapshot lookups remain unchanged. No engine table access,
new registry/cache/background work or platform/schema/config change. Workflow
Service precedes independent Delegation UI1.1.1; other services are unchanged.

## Timed delegation and event-driven reconciliation (2026-10-21)

V19/V20 stores absolute start/end instants and whole-day intent; Singapore defines
the user-facing zone and legacy-day conversion. Native task events and period
changes persist work in their own transaction. After-commit wakeup uses one
coalesced daemon executor per replica; it is not the durable source of truth.
Pending/expired leases and due transitions recover every60 seconds. Generation
checks preserve events arriving during processing. Transition discovery uses
25-row pages in a repeatable-read snapshot before assignment mutations, while
work leases/SKIP LOCKED coordinate replicas. Stable tasks do not generate work,
directory requests or audit rows. Only necessary cover operations and decisions
validate Entra; local cancellation/expiry never depends on Graph availability.
Decision authorization rechecks the exact window after external validation.

Operational DONE receipts expire after24h via hourly bounded deletion, independently
of immutable business audit. Historical audit times come from as-of snapshots.
Workflow Service SQL sessions display timestamptz in Singapore; RDS global defaults,
shared data boundaries, ports and AWS services are unchanged. V19/V20 and new settings
are the deployment impact. Enable timed creation after all replicas support it.
See ADR-020 and availability-delegation.md.

## Delegation revalidation recovery (2026-10-20)

Task assignment and cover eligibility are distinct. An outage can pause authority
while the task remains assigned to its recorded delegate. After full revalidation,
matching rule/period/owner/delegate recovery under the existing participant locks
restores the transfer projection and appends one TASK_COVER_VERIFIED event. It
does not invoke an engine assignment, emit TASK_DELEGATED or publish another
assignment alert. ACTIVE checks remain silent across days/replicas. Initial or
changed assignments retain the existing transactional assignment/audit/outbox
path; explicit reassignment remains authoritative. No schema, boundary or platform
change; only Workflow Service requires replacement.

## Ordered delegation audit reads (2026-10-20)

Audit ordering belongs to Workflow Service before paging: Singapore day newest
first, explicit native case-number presence, configured status priority, then
time/id newest first. Authorized date-group counts select only days intersecting
the requested page; distinct execution context is read in public history batches
of 200 and cached within that request. No duplicate registry or raw engine-table
join. Read-only repeatable-read provides a consistent count/classification/page
snapshot without blocking ordinary writes. Existing period-date projection stays
after page selection. CSV uses the same order and Status header; JSON outcome
remains compatible. Release Workflow Service and DEV Delegation UI only; no
platform impact or migration.

## Readable delegation audit projection (2026-10-20)

Workflow Service audit JSON includes optional historical periodFromDate and
periodToDate. The authorized/paged audit selection joins the latest same-period
lifecycle snapshot at/before the event using its existing period/time index.
No current-period lookup can change old event dates. Existing immutable rows,
raw identities/snapshots and CSV contract remain intact. DEV mfe-delegation 1.0.8
shows only original/delegate names, date range and task name. No platform or schema
impact; release Workflow Service then independent Delegation UI only.

# Architecture

Delegation excludes native root TEST executions before directory checks and records
one immutable skip per task/period under the existing owner lock. Legacy automatic
test assignments are returned only if still owned by that recorded cover. Audit
reads project native root origin and case number through public Flowable history,
with per-read caches, preserving generic business keys. No new persistence,
service boundary, platform configuration or migration is required.

Group voting compiles canonical task settings to native parallel Flowable
multi-instance tasks. Workflow Service owns V17 snapshots and V18 append-only
votes; a stage lock and engine transaction enforce one outcome. Original creator
comes from Case API over HTTP. Workbench RBAC supplies new group choices and
current membership for RBAC group references. Existing local group references
still resolve at runtime and grant no roles. Escalation is deferred. See
[group voting](group-voting.md) and [ADR-019](decisions/ADR-019-base-group-voting.md).

DEV/EKS delegation forwards the signed-in user's Entra access token through the
session-validated gateway. Workflow Service independently validates the token and
derives identity/roles for delegation reads/writes and task commands. Recovery-key
mounts are optional for installation but recovery commands still require them.
Migration Jobs remain separate gates. No schema change or cross-service database
access is added. See [authentication setup](delegation-eks-trust.md) and ADR-018.

Availability/delegation: Workflow Service owns effective-date policy, public Flowable assignments, durable work and audit; standalone DEV Workbench mfe-delegation owns UI. Java API provides verified identity and private inbox intake. Case API/shared Notification remain unchanged. See [feature boundary](availability-delegation.md) and [ADR-017](decisions/ADR-017-independent-availability-delegation.md).

Dependency-driven authoring review is implemented as a Phase 1/2 extension (2026-10-15): publication transaction -> durable work -> leased bounded scan -> independent locked parent reconciliation -> review projection and alert outbox -> authenticated Workbench watch subscriptions/inbox. XML remains canonical and published pins immutable. A separate review revision prevents stale acknowledgements; opening a draft freezes automatic XML updates without locking related definitions. See [ADR-016](decisions/ADR-016-workflow-dependency-review.md). V13/V14 application migrations are gated outside the serving process; runtime Flyway is disabled.

## Read-only incident display context (2026-10-15)

Workflow Service enriches incident list/detail DTOs with optional caseNumber,
activityName and activityType. Native root execution referenceType=CASE supplies
the case business key; rolled-back starts use their persisted origin/business
key. The exact published workflow version supplies BPMN names, event/task types
and boundary attachment labels. Read-scoped caches bound repeated lookups to the
current page. No case tables, process-variable payloads or engine tables are read
directly, and no new state is stored. Workbench displays this context and passes
case filters to Execution Monitor. Service ownership and Phase 1/2 are unchanged.

Non-case incident links use their immutable incident UUID as an exact read filter
instead of a workflow-key search. The existing incident-to-root/recovery linkage
or the exact failed-start record bounds both count and rows before pagination.
Missing/invalid targets never broaden the list. No additional state is stored.

## RabbitMQ DLQ application feature retired (2026-10-13)

The user requires Flowable job recovery only. DEV Workbench removes the RabbitMQ
Notification DLQ UI and redirects its old child route to Workflow Incidents.
Workflow Service's native recovery and existing execution/notification outcome
projection remain unchanged; this Source checkout needs no code/schema rebuild.
Shared Notification removes capture/replay application code, preserves archived
V2-V4 data and adds payload-free V5 intake outcomes to retain failure visibility.
Its broker safety queues and normal email delivery remain. SMTP retry retains its
separate authenticated service boundary. Personal case alerts/inbox/SSE and Phase
1/2 ownership remain unchanged. Earlier RabbitMQ DLQ UI instructions are historical
and superseded by this scope; see Notification ADR-002 and DEV workflow-incidents.md.


## Case approval route projection (2026-10-13)

DEV Workbench Cases derives Required/Pending from exact BPMN and existing
invocation-specific Workflow Service diagram history, excluding unselected
exclusive/conditional approval routes. Future sequential and parallel steps remain counted;
unknown alternative/loop totals are explicit. Source services/data ownership and
Phase 1/2 are unchanged. Only the Cases artifact needs deployment.

## Cases created-date search (2026-10-12)

Case API owns server-side text/date filtering and matching pagination counts.
Optional ISO date bounds represent whole Asia/Singapore calendar days, translated
to bound timestamp comparisons over the existing indexed created_at column.
Workbench Cases submits the filters and preserves them during paging/refresh;
no browser-only filtering, table migration or cross-service data access is added.

## Current local Workbench checkout (2026-10-12)

Local Workbench hosting now builds from
`C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on `dev`.
Workflow/Email are compiled into the Workbench SPA; Cases remains independently
built in root `mfe-cases`. The same gateway, Compose project, named volumes,
integration network and server-only credentials remain in use. Only ten Workbench
application containers were replaced; Source/Notification services and Phase 1/2
ownership are unchanged. Older donor-checkout/UI descriptions below are historical.

## Requested repository/composition target (2026-10-07)

The user requests one frontend repository containing one React application without
MFE and one backend repository containing the full Workbench Express gateway,
Workflow Service, Case API and retained Workbench APIs. Features become locally
imported route components with one root/router/auth/API context and one frontend
release. Backend services retain independent builds, data ownership and HTTP
contracts. Same-origin browser `/api` routing can remain after repo separation.
Shared Notification remains externally owned unless explicitly included.

This is a migration proposal, not the deployed architecture. See
[split analysis](frontend-backend-repository-split.md) and
[ADR-013](decisions/ADR-013-single-frontend-backend-repositories.md) for evidence,
stages and acceptance. Current Phase 1/2 layout is described below.

Status: Phases 1 and 2 implemented. Workflow Service and Case API remain in
`C:\Projects\WorkflowSystem\Source\services`. The Workbench frontend, UI
apps and browser gateway are in
`C:\Projects\WorkflowSystem\UI\WorkBenchGateway\workbench_appshell_gateway` on branch
`feature/workbench_gateway`. Source Compose runs the
two Java services plus Workflow PostgreSQL; Workbench Compose runs the UI and
gateway. Only the gateway reaches the APIs on the named
`workflow-platform-integration` Docker network.

## Phase 1 boundary

The platform separates the Workbench shell/gateway, seven UI apps, two Java services and PostgreSQL:

```mermaid
flowchart LR
    User[Case user or workflow author] --> Web[Workbench React frontend]
    Web --> Gateway[Workbench backend gateway]
    Gateway -->|case and configuration DTOs| Case[Case API]
    Gateway -->|design and runtime DTOs| Service[Workflow Service]
    Case -->|published MAIN catalogue and process start| Service
    Service -->|case status callback| Case
    Case --> CaseDb[(case_application schema)]
    Service --> App[(application schema)]
    Service --> Engine[Embedded Flowable 8 BPMN and DMN]
    Engine --> FlowableDb[(flowable schema)]
    App --> Pg[(PostgreSQL)]
    CaseDb --> Pg
    FlowableDb --> Pg
```

The diagram shows the current browser boundary. Phase 2 notification intent is
recorded in a Transactional Outbox and published to the separately deployed
shared Notification Service through RabbitMQ. This Workbench gateway is the
current browser entry point; the planned public external API boundary remains
a separate future phase.

## Design time

The browser creates BPMN 2.0 from a blank `Definitions + Process + BPMNPlane` document and DMN Decision Tables from a valid blank DMN document. BPMN and DMN XML are the canonical executable definitions. Draft XML is saved in application-owned tables without deploying it.

The migrated frontend apps retain Workbench's TODP-aligned shell and use its existing manifest mount/unmount loader, like Client 360/Inhouse/Master Search/PIF (Workbench ADR-003). All eight apps adapt to their mounted workspace using container queries, measured host heights, shared Workflow responsive overrides and separate Email styles. Open Shadow DOM isolates CSS, not security privileges. Lists use labelled mobile cards; forms, pagination and designer panels stack. Desktop lists retain internal scrolling and visible pagination. Existing client remotes keep their own layout. This presentation layer does not alter REST contracts, BPMN/DMN semantics or published immutability. Published BPMN remains read-only with saved details available through selection.

Workflow publication resolves application-level Reusable Flow metadata to executable Flowable Call Activity configuration and Business Rule Task metadata to a pinned published decision executable key. Decision publication rewrites the engine-facing decision key to `<logicalKey>__v<version>`, validates it through Flowable's DMN converter, and deploys it through `DmnRepositoryService`.

For optional directory-user outputs, Workflow Service's DirectoryRuleEngineExecutor
uses the exact pinned application's user-column metadata to interpret literal null
as an empty output during Flowable execution. DecisionUserOutputs returns explicit
null identity/contact outputs. The adapter creates an execution-local empty clause;
it never edits the cached model, persisted XML or immutable deployment. Direct and
BPMN evaluation share this handling; ordinary output expressions retain Flowable
behavior. This compatibility handling applies to existing published versions.

## Runtime

```mermaid
sequenceDiagram
    participant F as Frontend
    participant C as Case API
    participant W as Workflow Service
    participant E as Flowable
    participant P as PostgreSQL
    F->>C: POST case with requestTypeCode and payload
    C->>P: allocate scheme+year counter and persist case
    C->>C: resolve configured top-level workflow
    C->>W: start published MAIN workflow with case context
    W->>E: startProcessInstanceById
    E->>P: persist process/task/history
    W-->>C: exact definition version and process instance ID
    C->>P: persist CASE_WORKFLOW association
    E->>W: execute UPDATE_CASE_STATUS activity
    W->>C: PATCH business/workflow status
    C->>P: persist status and history
    F->>C: POST explicit workflow-state synchronization
    C->>W: GET pinned process and active tasks
    C->>P: persist generic approval/engine projection
    C-->>F: case response
```

Direct Flowable APIs are isolated behind application services/adapters. Controllers never read or change Flowable tables.

The Case API decides **which** published top-level workflow to start from request-type configuration. The Workflow Service and Flowable decide **how** that workflow executes. The frontend submits the request type and never chooses or directly starts Flowable for case creation.

## Module boundaries

- `../case_api_service`: business cases, immutable case numbers, request-type routes, business status, workflow associations and configuration audit.
- Workbench `frontend/workflow-platform`: six independently built UI apps from shared case operations/configuration and BPMN/DMN design/runtime source; case data comes from Case API. Email Templates is a seventh independently built app.
- `../workflow_service`: the engine-facing modules below and the published `MAIN` catalogue used by Case API.

- `workflowdefinition`: definitions, immutable versions, validation, publication and reusable dependencies.
- `decisiondefinition`: decision definitions, immutable versions, DMN validation/publication/evaluation and BPMN decision-task execution.
- `workflowexecution`: starting/querying application-facing process instances, history and runtime diagram data.
- `workflowtask`: user-task query, claim and completion.
- `internalactivity`: catalogue-backed actions, including an HTTP `UPDATE_CASE_STATUS` adapter; it never updates Case API tables directly.
- `common`: consistent API errors and cross-cutting web configuration.

## Persistence

Case API Flyway owns `case_application`: request types, effective-dated numbering versions, year counters, cases, workflow associations, status history and configuration audit. Workflow Service Flyway owns `application`, including workflow and decision definition/version tables. Flowable owns its BPMN and DMN tables in `flowable`. The services may share one PostgreSQL server locally, but neither service reads or writes the other's schema and Case API never accesses `ACT_*` tables.

The case primary key is a generated `BIGINT`; the unique human number is separate and persisted permanently. Its format is `{PREFIX}-{YYYYMM}-{SEQUENCE}`. Prefix is 1–5 uppercase alphanumeric characters and sequence is seven digits. `YYYYMM` uses case creation time for readability, while the atomic counter key is `(numbering_scheme_id, calendar_year)`, so a sequence continues across months and resets only in January. A prefix change creates a new effective-dated scheme/version and a new independent series; existing case numbers never change.

## Versioning

A workflow or decision definition has at most one editable draft. Publishing makes that version immutable. The authoring UI can label the next action simply as Edit, but that action creates a new draft copied from the last published version; it never mutates published XML. Definitions may be physically deleted only before their first publication. Published parent BPMN references an exact child Flowable process-definition ID using Flowable 8 `calledElementType=id`; a Business Rule Task references the selected decision version's deterministic executable key. Both bindings remain fixed until the parent is republished.

## Supported component contracts

The designer calls `/api/v1/workflow-definitions`, `/api/v1/decision-definitions`, `/api/v1/decision-evaluations`, `/api/v1/process-instances` and `/api/v1/tasks`. Runtime test pages use the process and task contracts to discover waiting approvals in a parent and its immediate child processes, claim an unassigned task, and complete it with an explicit approval result. Case pages use the same discovery but may directly complete only an exact-assignee task; they never accept a typed approver identity. The process response includes the application workflow-definition ID so the runtime page can navigate back to the exact originating workflow. Controllers exchange application DTOs and do not expose Flowable entities. The Nginx development container proxies these routes, Actuator and Swagger to the Workflow Service. It separately strips `/case-api` when proxying Case API and forwards that external prefix so Case Swagger redirects and OpenAPI resource URLs do not cross into Workflow Service.

Application-owned BPMN metadata uses an `app` namespace while a definition is a draft. At publication, the backend converts user-task, internal-activity, reusable-flow and decision-task metadata to executable Flowable extensions. User-task assignee and candidate-group values may be Flowable expressions that read process variables populated by a pinned DMN decision. Decision tasks execute through the platform-owned delegate and embedded Flowable DMN service, preserving explicit mappings and the pinned version without exposing Java/Spring details to authors.

Case operations use the Case API `/api/v1/cases`, `/api/v1/request-types` and `/api/v1/workflow-catalog/main` facade. Case API obtains the validated published-MAIN catalogue from Workflow Service through `/api/v1/internal/case-workflows/catalog` and starts through `/api/v1/internal/case-workflows/start`. The exact key, version and instance ID returned at start are snapshotted in `case_workflow`, so later route changes cannot affect an existing case. If start fails, the committed case remains `SUBMITTED` with workflow `PENDING_START` and can be retried.

Case list/detail screens issue an explicit POST synchronization command for active cases. The list itself uses the dedicated server-paged `/api/v1/cases/page` contract with stable newest-first ordering and synchronizes only visible records in bounded batches, rather than loading or refreshing the entire case table. At desktop widths, its row area scrolls within the available viewport while the table header and pagination remain visible. The table changes to labelled record cards below 900 px, with stacked controls below 600 px; these are CSS/semantic-markup transformations of the same paged records, not additional data paths. The original `/api/v1/cases` array response is retained only as a rollout-compatibility endpoint so an already-loaded frontend bundle does not fail when services are recreated independently. Case API reads the pinned process plus parent/immediate-child active tasks through Workflow Service APIs and records generic engine state: an active User Task is business `PENDING_APPROVAL` with workflow `RUNNING`; completion is `COMPLETED`, or `REJECTED` when conventional variable `approved` is false. Waiting for user input is active execution, so `SUSPENDED` is reserved for a real explicit process suspension. The command is separate from GET so reads do not mutate status. Case approval controls continue to use Workflow Service's task completion contract; one-click list approval/rejection is limited to exactly one exact-assignee task, while multiple active tasks are reviewed separately. Candidate-group claim requires future authenticated identity. Direct workflow-execution links are temporarily hidden from Case list/detail presentation without removing the runtime route. Case API never reads Flowable tables.

One User Task has one completion even when many users are eligible. Candidate groups therefore model an any-one queue. An all-must-approve policy is modelled with separate User Tasks; while task completion uses the shared conventional `approved` variable, sequential tasks with an approval/rejection gateway after each are the safe supported pattern. Dynamic multi-instance approval authoring and distinct parallel result aggregation are not exposed by the current designer.

## Transaction and failure boundaries

Draft saves modify only application state. Publication validates and deploys within the Workflow Service boundary, then records the immutable application version and exact Flowable definition ID/key. A validation, mapping, dependency or deployment failure prevents publication. Process, task and DMN evaluation commands use Flowable services inside explicit writable Spring transactions because Flowable records execution audit history.

Case creation commits the number and pending association before making the synchronous HTTP start call. Start success snapshots the actual workflow execution; start failure records the error without deleting the case. PostgreSQL's atomic upsert/returning statement serializes counter increments. Phase 2 adds the notification Transactional Outbox without replacing synchronous Case API start/status contracts.

## Phase boundary

Phases 1 and 2 are implemented. Workflow Service records explicit notification and reminder intent in its Transactional Outbox and publishes to shared RabbitMQ; the separately deployed Notification Service owns delivery. Workbench supplies browser authentication and API proxying. Complete domain authorization, authenticated contact lookup and the Phase 3 public external API contract remain future work. Notifications are explicit BPMN activities or boundary timers, not automatic User Task side effects.

## Explicit user actions and reminder deadlines

General tasks and Approval Tasks remain native BPMN User Tasks with explicit application action metadata. Recurring reminders compile at publication into bounded native Flowable boundary timers, with one pinned calendar version per task entry. A native interrupting deadline and terminate-all end event reject the entire root workflow after the regular interval or final grace period. Application audit and notification intent remain transactional. See [ADR-009](decisions/ADR-009-user-task-actions-and-reminder-deadlines.md). No new scheduler, database migration or Notification Service implementation is introduced.


## Case current-task assignees (2026-10-01)

Case detail now displays editable assignees for active general User Tasks and
disabled workflow-selected approvers for Approval Tasks, including legacy untyped
tasks. Assignment is per running task, including reusable children, through
Workflow Service PUT /api/v1/tasks/{id}/assignee; the server checks the exact
runtime completion action, uses Flowable APIs and records TASK_ASSIGNED in the
command transaction. Published BPMN and Case API persistence remain unchanged.
Phase 1/2 remain current; authenticated domain authorization and a user directory
remain future work. See [tracking](tasks/2026-10-01-case-task-assignees.md).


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


## Workflow creation keys and type selector (2026-10-01)

Workflow creation no longer asks authors for a Key. Workbench submits name,
workflow type and description; Workflow Service generates a stable key when key
is omitted. The name is Unicode-normalized, accents removed, ASCII words joined
with underscores and lowercased. Empty/non-Latin-only names use workflow; a
leading digit receives workflow_. The base is capped at 87 characters and
followed by the definition UUID without hyphens, keeping the complete key at
most 120 characters and satisfying BPMN's letter-first key rule. Same-name
workflows get independent keys without a check-then-allocate name counter.
Existing keys and metadata renames never change identity. Explicit valid keys
remain supported for existing API clients/fixtures; invalid explicit keys retain
request validation. Copy keeps its existing independent key policy.

The Workflow type choices now use scoped, compact selectable cards with the
radio beside its label, a shared radio name, visible focus, and a grid that
stacks when the workspace is narrow. Their CSS overrides the generic label/input
rules that had separated labels from full-width radio inputs. NewWorkflowPage
uses responsive-page and new-workflow-page; other form layouts are unchanged.
Current Phase 1/2 boundaries and version immutability remain unchanged.


## Readable case task labels (2026-10-01)

Workbench Case timeline now resolves general and approval task names from the exact runtime BPMN of each process represented in the loaded timeline, including child executions and older pages. Missing names use User task/Workflow step rather than activity IDs. Workflow headings omit internal keys; known local test assignees display names without changing persisted identities. Case task cards omit process IDs. Technical execution identifiers remain available in the collapsed execution-history Technical details. Tenant-qualified Entra identities resolve current directory names; other external identities retain their existing labels. This is a Workbench UI change only; service contracts, stored audit, authorization and Phase 1/2 remain unchanged. Tracking: docs/tasks/2026-10-01-readable-case-task-labels.md.


## Case detail section order (2026-10-01)

User-requested order is case summary, Case data, then main workflow diagram, followed by existing work/approval and timeline sections. This supersedes earlier guidance that the diagram must be immediately below the summary. Workbench CaseDetailPage and existing order assertions were updated; no service or contract changes.


## Cases search (2026-10-01)

GET /api/v1/cases/page accepts optional search (maximum 200 characters). Case API trims the term and applies a parameterized case-insensitive literal substring filter to case number, request type name/code, stored status and creator. Search count and rows use identical joins/filter with existing stable ordering, maximum page size 100 and zero-based pagination. Blank search preserves the existing contract; the legacy array endpoint is unchanged. Workbench Search/Clear reset to page zero while retaining page size and refreshing only visible cases in batches of five. No migration or Workflow/Notification Service change. Search does not query payload, workflow names or assignees. Source files: CaseController.java, CaseService.java, CaseServicePaginationTest.java. Current Phase 1/2 remains unchanged.


## DMN output-column editing (2026-10-01)

Workbench's editable DmnEditor now preserves inner event targets for its own Shadow DOM canvas before dmn-js/Inferno document-level handlers run. This fixes output-header rename popup positioning and premature popup dismissal during column removal. Double-click an output header to edit its display label/output variable name; right-click for native add/remove operations. Published viewers remain immutable and existing modeling/undo rules are unchanged. A real-modeler Shadow DOM regression reproduces the original popup failure and verifies rename/add/remove through saved DMN XML. No service/API/schema change. Source tracking: docs/tasks/2026-10-01-dmn-output-editing.md.


## Decision version history layout (2026-10-01)

The sibling Workbench Decision versions page now displays newest versions first
in a table with bounded internal scrolling and sticky column headings. Definition
audit previews the three latest records with expand/collapse; older changes keep
existing server paging and remain loaded after collapse. Exact published snapshot
links and draft navigation are preserved. Phase 1/2, APIs, database and DMN XML
are unchanged. See docs/tasks/2026-10-01-decision-version-history.md for files and
verification; implementation is in the owning Workbench checkout.

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.

DMN directory-backed user outputs support optional blank/null selections. Clearing
is a draft modeling command; enrichment returns null contacts for no selected user.
Workflow control flow remains responsible for skipping unused approval/notification steps.

### Generated decision keys (2026-10-02)

Create decision asks for Name and Description only. Workflow Service derives the
stable key from the name using the same convention as workflow creation: NFKD
normalization, removal of combining marks, lowercase ASCII words separated by
underscores, plus the definition UUID without hyphens. The base is capped at 87
characters so the full key stays within 120. Empty ASCII bases use decision;
numeric-leading bases use decision_. Duplicate names receive distinct keys.
Existing keys and published executable/version bindings never change.

POST /api/v1/decision-definitions accepts name and description with key omitted. Explicit
keys remain accepted for existing API clients, matching the workflow-create
compatibility contract; the visual authoring client does not submit them.

Editable DMN tables expose the native rule context menu through numbered row
buttons. Workbench replaces only the decisionRuleIndices provider, preserving
drag handles, modeling/undo and published read-only viewers.

### Workflow history table and incremental audit (2026-10-02)

Workflow versions now appear newest first in a semantic table with a fixed 220 px
scrolling viewport (capped at 50dvh), sticky headings and exact immutable-viewer
links. The Decision versions table retains its 320 px viewport and shares table
styling. Both audit timelines start with three records. Show more
reveals at most ten additional records per click until the oldest event. Server
paging is unchanged (25 records per request); cached records are reused and
Move to top retains the displayed history and paging cursor. Failed loads preserve the current visible
count and can be retried. Controls are disabled while fetching.

### Responsive Workflow and Email workspaces (2026-10-02)

All eight mounted apps bound their outer surface to the measured workspace
height. Workflow/Decision, Case, Execution, Case Configuration, Calendar and Email
lists scroll internally, with sticky desktop column headings and labelled mobile
cards. List headings/actions and pagination remain outside the scrolling records.
Narrow execution filters have their own bounded area; phone pagination stays in
one column without wrapping controls outside the viewport.

Forms, histories and detail pages scroll inside the workspace. BPMN palettes,
properties and DMN tables adapt within the available space; long runtime IDs and
template keys wrap. Email configuration/preview columns stack, versions scroll
within a bounded region, and the mobile editor keeps its save actions reachable.
Scrollable lists and editor/detail content are keyboard focusable. Workspace
width breakpoints remain container queries rather than whole-window queries.
REST paging, workflow semantics and immutable published versions are unchanged.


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

## Automatic directory name search (2026-10-05)

The shared DMN, BPMN assignee and notification/reminder user picker now searches
as the author types, after a 300 ms pause. Search/Enter and pagination run
immediately. Changed text resets the page and continuation; stale responses are
ignored and selecting a user remains explicit. Workflow Service Entra search uses
Graph $search for candidates, then requires the typed phrase in its displayed
order: sin hao and tan sin match Tan Sin Hao, while hao sin does not. Case and
repeated whitespace are ignored. Mail/sign-in name retain prefix matching. Active-user
filtering, bounded server paging, escaped clauses, strict cursor query validation,
stable selected IDs, contact resolution and existing authorization remain.
Local fixture substring behavior is unchanged. Configuration is unchanged; rebuild
Workflow Service and all six shared Workflow UI images for this source update.
See docs/entra-user-directory.md for setup and Graph word-search limitations.

Ordered name matching amendment: name words must remain contiguous and in the
entered order, ignoring case/repeated whitespace. Workflow Service post-filters
bounded Graph candidate pages; sin hao matches Tan Sin Hao and hao sin does not.
Continuation remains valid even on empty candidate pages, and the picker explains
Next when more candidates remain. Graph counts are estimates before phrase filtering
unless the complete result fits on the first page. Automatic typing lookup remains.
See Source/docs/entra-user-directory.md for the exact paging/search contract.

## Workflow draft save preserves canvas (2026-10-05)

The BPMN designer keeps its live modeler when Save draft or the save performed
by Validate succeeds. The opening XML is loaded only when a draft is opened or
created; returned draft metadata still updates the optimistic lock/version.
Saving therefore preserves the current zoom, pan, selection and undo history.
Initial opening and the explicit Fit control retain fit-to-viewport behavior.
Implementation is in Workbench frontend/workflow-platform/src/pages/DesignerPage.tsx.
Current Phase 1/2, XML persistence and published immutability remain unchanged.

## Actionable decision/start failures (2026-10-05)

A Business Rule Task with no matching DMN rule now fails explicitly with HTTP 400
and DECISION_NO_MATCH instead of dereferencing a null result. The safe message
identifies the selected decision name/version, workflow step and any absent mapped
workflow-variable names, and directs the author to check mappings/rules. Submitted
values are excluded. Flowable audit-trail rule matches distinguish no match from a
valid matched rule with blank outputs; those outputs remain nullable. Engine
evaluation failures and multiple results use DECISION_EVALUATION_FAILED and
DECISION_MULTIPLE_RESULTS with the same safe decision/step context. Raw engine
exceptions are never presented as rule explanations.
Wrapped ApiException causes retain their controlled status/code/message; unknown
errors keep generic responses and correlated server logs. Start failures still
roll back engine work and write a durable PROCESS_START incident separately; a
controlled failure's code/reason is retained with the original trace ID.

Case API parses the Workflow Service error envelope into readable lastError text
with the code and validated diagnostic reference. It states that the case remains
pending start and never embeds raw HTTP JSON, HTML, stack traces or transport
exception messages. Unstructured/internal responses use a bounded generic reason.
Timeout/unavailable responses advise reconciliation before retry because an HTTP
outcome can be uncertain. Existing case identifiers, state, retry command, workflow
version pins and Phase 1/2 boundaries remain. No migration or automatic case retry.

## Execution user names and diagram navigation (2026-10-06)

The Workbench-owned Process Execution UI resolves Entra IDs to current directory
names in process-variable tables, task assignees and timeline identity labels.
The shared field/value renderer also handles nested/array identity values. It
uses the existing authenticated Workflow Service directory API with per-view
request deduplication and a five-call concurrency limit; unavailable names do
not block execution/history rendering. Stored IDs remain unchanged and available
in title attributes. Display names are current directory data, not historical
identity snapshots; this lookup never changes approval authority or attribution.

Process Execution now enables read-only diagram navigation with Zoom in, Zoom
out and Fit controls. Pan/drag is enabled only while zoom differs from the fitted
scale; Fit locks it again. Ordinary wheel input at Fit scrolls the page, while
deliberate Ctrl/pinch zoom remains available. RuntimeViewer's default stays fixed
for Case detail and keeps accessible executed-child selection/highlights. No
BPMN/DMN, backend, database or published definition changes. Phase 1/2 and service
boundaries remain unchanged. Rebuild the six Workbench shared-source UI images.

## Directory names throughout view pages (2026-10-06)

All Workflow view surfaces now display current names for tenant-qualified Entra
user IDs through the existing authenticated Workflow Service directory API.
This includes Case list/detail assignment options, completed and pending approval
people, case/process timeline sentences, variables and nested data, definition
and configuration audit actors, incident history/resolver labels, published-version
publisher labels, read-only BPMN assignees and literal DMN output cells. Email
Template configuration, versions and history also resolve creator identities
through the injected Workbench client. Ordinary values and process expressions
retain their existing meaning; original IDs remain in storage and hover titles.

Shared Workflow routes scope name caching to the mounted page, deduplicate IDs
and permit at most five concurrent lookups. Email Templates retains an independent
build and its own bounded view cache. Missing directory names display User name
unavailable without blocking inspection. Names are current directory data, not
historical snapshots or task authority. No service/schema, published XML, stored
identity or notification delivery changes. Phase 1/2 remains current. Rebuild the
six shared-source Workflow UI images plus email-template-editor for this change.
## Reusable invocation configuration (2026-10-06)

ADR-011 adds per-element values to native Call Activity inputs. The parent owns override metadata; a child-local engine variable stores values resolved at invocation. A task-created engine listener applies task fields through Flowable APIs, while notification/reminder adapters read effective attributes. Application diagram/history projection overlays the snapshot on exact pinned XML without altering stored definitions or cached engine models. Workbench offers parent previews and contextual runtime definition links. Native child execution, dependency cycles and version pinning remain unchanged.

Testing reminders use the existing absolute Flowable timeDate boundary timer and outbox. The backend flag defaults off outside local Compose. Initial elapsed seconds selects one timing mode for a series, including repeat/final grace and deadline; normal calendar pinning is used only for business-day timing. No scheduler, database table, schema migration or shared Notification Service change is introduced. This remains Phase 1/2 maintenance.
## Authenticated failed-execution recovery (2026-10-06)

Execution Monitor combines native root history with unresolved rolled-back start
incidents. There is no duplicate execution registry. A scoped verified Workbench
sup operation supplies a server-only recovery credential; Case API uses a separate
credential and remains the owner of case start input/association updates. A
failed start creates a new root on the same published version, whereas dead-letter
recovery resumes the existing native job. Row locks, a case-reference mutex and
native historic reference checks serialize/reconcile recovery. Job success resolves
the incident; queueing alone never proves success. Flyway V9 adds safe origin and
recovery-link metadata plus the application mutex, without cross-schema reads or
submitted payload storage. Diagram/Timeline/Incidents remain inspection surfaces.
General domain authorization and Phase 3 remain future work; this explicitly
authorized Phase 1/2 extension is described in execution-recovery.md and ADR-012.

## DLQ recovery and operational status (2026-10-06)

The Workbench `/workflow/dead-letters` module now lists shared Notification Service broker-DLQ captures (the 2026-10-07 correction supersedes its initial Flowable job scope). Native Flowable dead-letter retry is available from Execution Monitor; the compatibility workflow API remains. See the Notification DLQ correction below. Case/Execution status projection described here remains implemented.

Process detail and Execution Monitor both return `FAILED` while any incident under
the root, including reusable descendants, is unresolved. The UI labels this **Error**.
`engineStatus` retains the underlying RUNNING/WAITING/SUSPENDED/COMPLETED state.
Case API persists `case_workflow.workflow_status=FAILED` plus the safe `last_error`,
while preserving/recalculating its business status. Cases display the Error overlay
without adding a business ERROR enum or erasing approval state. Successful recovery
recalculates the current business and engine status; another unresolved incident
keeps the Error overlay.

Flyway V10 adds incident `RETRY_QUEUED` and append-only `RETRY_REQUESTED` events.
Queueing never resolves an incident: only native job success does. A later native
failure or dead-letter transition is recorded again, and scanner reconciliation
skips already-recorded current dead letters. Retry controls rely on actual native
job availability and are disabled while queued, resolved or suspended.

CaseWorkflowReconciler performs at most 25 sequential Case synchronizations per
scheduled pass: ten failures from the Workflow Service's paged CASE/FAILED HTTP
contract, five previously stored errors (so successful recovery clears them), and
ten running/suspended/failed cases in a rotating keyset sweep. Each lane advances
independently and duplicate IDs are synchronized only once per pass. Prioritized
failures must match the case's current pinned instance; failed starts remain under
the existing Case start-recovery contract. The delay defaults to 15 seconds
(`case.workflow-sync.delay-ms`); set `case.workflow-sync.enabled=false` to disable
it. Large datasets converge over multiple passes, not within one fixed 15-second
window. Workflow unavailability retains stored state until a later pass. Case
synchronization uses row locking plus the previously read updated_at to avoid
replacing a newer projection. GETs remain read-only. Mounted operational pages
refresh visible status every 15 seconds; detail-page refresh does not reset diagram
zoom, selected child diagrams or expanded/paged timeline history.

## Notification DLQ correction (2026-10-07)

The user refined the DLQ module to show only actual RabbitMQ notification dead letters. `/workflow/dead-letters` is now **Notification DLQ**, still independently served on port 5185, and calls the shared Notification API `/api/v1/dead-letters/page` plus selected-record `/replay`. The shared Notification Service was explicitly included in this task. It durably saves actual queue entries before ACK and keeps retry/intake history; RabbitMQ depth can become zero while database records remain. Queued retry and accepted intake never imply email sent; the module shows delivery status separately. Arbitrary workflow errors, native Flowable dead-letter jobs and SMTP failures without broker dead-letter capture do not create records.

Flowable recovery moves to Execution Monitor with **Retry workflow step**, using the existing protected native recovery dialog/command. Case/Execution Error projections and automatic Case reconciliation remain in place. Notification replay alone does not resolve native workflow incidents or change case business outcomes. The subsequent notification-outcome projection resolves only its own notification incident after confirmed delivery settlement (see Source docs/notification-outcomes.md). Source's Flowable dead-letter-jobs API is retained for compatibility and operational diagnostics, not used by the Notification DLQ page.

The Workbench gateway requires verified `sup`, discards browser-supplied `X-Notification-DLQ-Key`, and adds a server-only file credential to Notification replay paths. Initialize `services/notification_email_service/.local/dlq-replay.key` with that repository's `deployment/initialize-dlq-replay.ps1` before both Compose stacks start. Missing keys fail closed. Notification V2 is additive and no databases are reset. See `services/notification_email_service/docs/dead-letters.md` and ADR-001 for schema, API, states and recovery semantics.

## RabbitMQ DLQ timestamp (2026-10-07)

The list now shows **RabbitMQ DLQ time** (`brokerDeadLetteredAt`) from the first `x-death` entry matching the configured notification send queue, as the only timestamp shown in the main table. **Last captured** (`lastSeenAt`) remains stored for capture history and API compatibility. RabbitMQ orders its death groups by recency, and AMQP 0.9.1 `time` is the first dead-letter time for that queue/reason group; it must not be described as an unconditional latest failure timestamp. See [RabbitMQ 4.1 documentation](https://www.rabbitmq.com/docs/4.1/dlx#dead-lettered-effects-on-messages). The displayed broker time is updated when a new occurrence is captured; retries use the existing exact-command path and do not invent timestamps.

Additive Notification Flyway **V3** stores nullable `broker_dead_lettered_at` on the current record and each captured append-only event. Metadata/detail/history APIs serialize UTC instants and the UI formats them in the viewer's local timezone. Missing/malformed/unrelated headers show **Unavailable**, without substituting the application capture date. Earlier V2 captures discarded their broker headers, so their original timestamps cannot be reconstructed from stored command bodies; they remain NULL. No synthetic backfill, replay or new failure is triggered by this change. Paging, sort order, status and authorization remain unchanged.

## DLQ email-details boundary (2026-10-07)

The Workbench Notification DLQ adds a View email dialog through Notification Service `GET /api/v1/dead-letters/{id}/email`. Subject/content are read from exact matching accepted delivery rows, or clearly labelled as a current-template preview when intake never succeeded. Missing templates prevent rendered previews, but known Workflow legacy inline subject/body can be shown as clearly labelled captured text. Workflow Service and Case API do not read Notification tables or acquire email rendering/storage. The main list shows only broker DLQ time; last capture time remains persisted. This remains Phase 1/2; no Source service or schema change is needed.

## Notification delivery status projection (2026-10-07)

Phase 1/2 now includes downstream notification failures in application execution Error status, even after engine completion. Read docs/notification-outcomes.md and ADR-014 for the bounded status-only Notification API contract, per-command incidents, sticky retry/outage behavior and final-delivery resolution. Additive Workflow Flyway V11 extends only application.notification_outbox. Never restart a workflow to recover a notification; keep SMTP/replay in Notification Service and native incidents independent. Case API retains business outcomes and projects workflow FAILED/last_error through its existing bounded HTTP reconciler. Rebuild Notification Service, Workflow Service, Case API and Workbench cases/executions UIs; preserve populated databases. Existing authoring/versioning/start boundaries remain unchanged.
## DLQ recipient recovery integration (2026-10-07)

Phase 1/2 now exposes protected selected-recipient recovery in the independently owned Notification DLQ module. Accepted intake stays in Needs attention until all primary deliveries are SENT or policy SUPPRESSED. The module adds paged delivery details and newest-100 capture/replay/intake/manual-retry history. SMTP retry requeues only a selected FAILED delivery, preserves its previous error until success and never restarts the workflow or republishes its command. Existing notification-outcome reconciliation clears only that notification incident after final settlement; other incidents and case business outcomes remain intact.

Implementation and additive V4 belong to services/notification_email_service; UI/gateway changes belong to WorkBenchGateway. Rebuild Notification, Workbench backend and dead-letters-ui only. No Source code/schema or Case/Execution UI rebuild is needed for these three controls. See services/notification_email_service/docs/dead-letters.md for scoped API, canonical command matching, supervisor credential protection and retry history. Source continues using only the bounded status-only outcome API.
## Case interaction inbox extension (2026-10-08)

Workflow Service captures native User Task creation/assignment in additive V12
`application.case_interaction_outbox` within the Flowable transaction. A separate
worker resolves assigned users or all enabled mapped Entra candidate members,
finds the owning CASE root through public engine APIs, and delivers to Workbench's
existing personal inbox. Workbench commits receipts/inbox batches atomically and
streams authenticated per-user snapshots to its shared navbar. Case API and
shared email Notification Service retain their existing ownership. See
[ADR-015](decisions/ADR-015-case-interaction-inbox-sse.md) and
[configuration, reconnection and scale limits](case-interaction-notifications.md).
## Global workflow incident UI (2026-10-12)

DEV Workbench's `/workflow/dead-letters` now reads the existing global
`/api/v1/incidents` and per-record history APIs rather than treating broker DLQ
captures as the full incident list. All statuses/categories are included by
default. This uses `application.execution_incident` and append-only event history,
including rolled-back starts without a native process. Flowable dead-letter
availability and recovery still use public engine APIs. The separate Notification
recovery screen is retained at `/workflow/dead-letters/notifications`; no domain
service/schema, notification delivery or inbox/SSE change is introduced.
