# Phase 1 Application APIs

Stable Case paging: GET /api/v1/cases/page?stable=true[&snapshot=<UUID>] retains
existing page fields plus optional snapshotToken/snapshotRevision. Current scope,
verified actor and exact Workbench session bind cache reads. Filters must match;
changing filters requests a new snapshot. X-Case-Revision is the saved revision,
not current live state.410 CASE_SNAPSHOT_EXPIRED requires explicit Refresh; never
reuse across logins. Legacy stable=false remains unchanged. See ADR-024.

Stable Case paging: GET /api/v1/cases/page?stable=true[&snapshot=<UUID>] retains
existing page fields plus optional snapshotToken/snapshotRevision. Current scope,
verified actor and exact Workbench session bind cache reads. Filters must match;
changing filters requests a new snapshot. X-Case-Revision is the saved revision,
not current live state.410 CASE_SNAPSHOT_EXPIRED requires explicit Refresh; never
reuse across logins. Legacy stable=false remains unchanged. See ADR-024.

Case result producer integration: gateway POST /api/notifications/internal/case-results
requires the existing private gateway key. Body: eventId UUID, caseId positive
decimal string, caseNumber, creatorId canonical original identity, status
APPROVED/REJECTED/COMPLETED/CANCELLED. Gateway constructs safe inbox text/link;
200/201 means durable acceptance. Public Case DTOs are unchanged. See ADR-023.

Case result producer integration: gateway POST /api/notifications/internal/case-results
requires the existing private gateway key. Body: eventId UUID, caseId positive
decimal string, caseNumber, creatorId canonical original identity, status
APPROVED/REJECTED/COMPLETED/CANCELLED. Gateway constructs safe inbox text/link;
200/201 means durable acceptance. Public Case DTOs are unchanged. See ADR-023.

Case snapshot GETs (`/cases/page`, `/cases/{id}`) add optional X-Case-Revision,
sampled before data reads and derived only from current authorized scope. Case
SSE change/revision frames add `{protocol:2,revision:<opaque SHA-256>,changed:true}`.
`GET /api/v1/cases/revision` returns the authenticated scoped token without case
payloads. It exposes no global counter and grants no permission. Older clients
and servers retain compatible shapes. See ADR-022.

Delegation period POST/PUT/cancel now require the authenticated owner; all other
actors, including supervisor/HOD/superadmin, receive403. PUT also verifies the
stored period owner independently of ownerId. Cross-owner GETs require one of
those reviewer roles and current exact nonempty Entra department equality.
Normal users' period/attention/audit/export/covering scope is self-only; reviewers
gain department-owner reads only. `/delegation/users` returns existing-compatible
`items` plus `nextCursor`, filtered by department before Graph paging; continuation
binds department/search. Public audit/export and covering apply owner scope before
SQL count/paging. Live delegation subscriptions use the same read authorization.
Payload shapes and immutable evidence remain compatible; earlier broad supervisor
write/read permissions below are superseded. See availability-delegation.md.

Case APIs require verified Entra identity and
creator/current-action visibility (superadmin sees all). Direct case-linked
execution/task reads enforce the same scope. Group search accepts `search/page/size`
and returns active LOCAL-source RBAC IDs/names with positive enabled-member counts, filtered before
paging; existing Entra RBAC and legacy local IDs remain executable.
`GET /api/v1/changes` and Case API `GET /api/v1/cases/changes` are authorized SSE
invalidation feeds. Service-only case workflow endpoints live under
`/api/v1/internal/case-workflows` and require `X-Case-Service-Key`; they cannot
perform user decisions. Private original-creator projection is
`GET /api/v1/internal/cases/{id}`. No public bypass is added. See
[full contracts and configuration](workflow-cases-live-rbac.md).

Task GET/list responses add `canApprove`, a presentation hint for the current
validated assigned Entra user on an active approval task. Group tasks reuse
`groupVoting.canVote`; unassigned/suspended/non-approval/unverified reads return
false. It adds no queries and grants no command authorization. Older clients
ignore the field; new Cases hides ordinary controls when the field is absent.

`PUT /api/v1/tasks/{taskId}/approval-group` takes `stageId`, `groupId` and a
nonblank `reason` (up to 1000 characters); success204. Requires independently
validated Entra sup identity and the exact active BLOCKED placeholder with zero
votes. Original thresholds/creator exclusion remain. Invalid/stale/insufficient
groups return409 without changes. Existing execution audit records old/new
group/member/task snapshots and reason transactionally. Optional task
`groupVoting.groupId/groupName/canChangeGroup` fields support the UI; ordinary
assignment/claim/complete contracts and vote rows remain unchanged.

New precise delegation saves allow the current whole minute for startsAt, matching
the minute-based picker. Earlier minutes/prior dates are rejected with
DELEGATION_BACKDATED. The start is checked again after eligibility/locking before
insert; a default that has become a prior minute must be refreshed. Exact expiry
and existing active-period edit rules remain unchanged. Payload shapes are unchanged.

`GET /api/v1/delegation/audit` and `/audit/export` now restrict all filters,
totals, ordering and rows to events linked to active, pending native Flowable
tasks. Needs attention and other event statuses can be included while their task
is still active; outcome ACTIVE alone does not establish task liveness. Events
without tasks and completed/cancelled/suspended/missing tasks remain stored but
are not publicly listed/exported. No full-history override is exposed. Response
shape, authorization, status filter codes, CSV columns and snapshot evidence
remain unchanged. See [delegation policy](availability-delegation.md).

Delegation metadata adds periodTimes; exact times are accepted only when enabled.
SavePeriod accepts startsAt/endsAt ISO instants with explicit offset and allDay=false,
or legacy fromDate/toDate inclusive dates for all-day requests. Responses retain
dates and add startsAt/endsAt/allDay. Start is inclusive, end exclusive; endpoints
must be whole minutes and ordered. Exact period edits cannot be replaced by a
legacy date-only edit. Candidate filtering also accepts startsAt/endsAt and uses
exact interval overlap. Audit JSON adds optional periodStartsAt/periodEndsAt from
historical snapshots; existing date filters/CSV columns are preserved. New raw
snapshots include explicit Singapore-offset timestamps. See ADR-020.

Delegation verification recovery appends action TASK_COVER_VERIFIED with outcome
SUCCEEDED and before/after status NEEDS_ATTENTION -> ACTIVE while effectiveAssignee
remains unchanged. Repeated successful checks append nothing. Existing generic
action/status filters, audit DTOs and CSV support this without a contract change;
the recovery does not publish another assignment alert. Initial assignment still
uses TASK_COVER_APPLIED / ACTIVE. See [delegation policy](availability-delegation.md).

Delegation audit list/export now order by Asia/Singapore day descending, verified
case-number presence first, then ACTIVE, NEEDS_ATTENTION, SUCCEEDED, RETURNED,
SUPERSEDED, APPROVED, REJECTED, REVIEWED, CLOSED, SKIPPED (unknown values last).
Exact time and id descending break ties. Ordering applies before server paging.
CSV renames its Outcome header to Status in the same column position; JSON field
and filter parameter outcome remain unchanged. Counts/authorization still use
identical filters, and historical period dates remain immutable read projections.

Delegation audit JSON adds optional ISO calendar-day periodFromDate/periodToDate.
They describe the saved schedule at/before the event, never today's edited dates.
No snapshot means null; older clients can ignore them. IDs, before/after values,
authorization/paging/filters and the CSV column contract remain unchanged.

Delegation audit items add optional `executionOrigin` and `caseNumber` projections
from native root history. CSV appends the same two fields. Existing businessKey
filters and values are unchanged; TEST or generic API keys are not case numbers.
Automatic test-cover skips use action `TASK_COVER_SKIPPED_TEST`, outcome `SKIPPED`
and reason `TEST_EXECUTION`. See [delegation policy](availability-delegation.md).

Group voting adds `GET /api/v1/approval-groups`, authenticated metadata-only
`GET /api/v1/approval-groups/{id}` (id/name/memberCount), and
`GET /api/v1/process-instances/{id}/group-voting`. Task DTOs add optional
`groupVoting`, including authenticated `canVote`. Existing task completion accepts
`approved` and optional `approvalComment`; voting rejects extra variables and
checks the assigned validated Entra identity. Original creator comes from Case
API, never task/start variables. See [contracts and limits](group-voting.md).
Validate/Publish compare each threshold with current distinct group membership;
unavailable membership blocks validation. Draft save stays permissive. Runtime
creator/directory exclusions can reduce voters further and still pause the stage.

Delegation APIs under `/api/v1/delegation` require an independently validated Entra user token, personal or supervisor authorization, and the current revision for edits and cancellation. Delegated decisions require verified identity and live eligibility. Workflow Service resolves roles through Workbench RBAC. Audit is server-paged/exportable. See [contracts and constraints](availability-delegation.md).

## Workflow dependency review

- Workflow definition responses add optional-compatible `needsReview`; lifecycle `status` remains unchanged. List ordering is review, draft, other, then newest update and stable ID.
- `POST /api/v1/workflow-definitions/{id}/draft/open` atomically reconciles an existing draft and freezes automatic XML changes; returns `{revision,draft,updates}`. It does not create an ordinary draft just to view published content.
- `GET /api/v1/workflow-definitions/{id}/dependency-review` reads that snapshot without mutating anything.
- `POST .../{id}/dependency-review` accepts `{bpmnXml,lockVersion,reviewRevision,applyUpdates}`. It preserves the submitted live canvas, patches only matching dependency version attributes when requested, and acknowledges current updates. Stale revisions return409 `DEPENDENCY_REVIEW_CHANGED`.
- `POST .../{id}/publish` accepts `{lockVersion,reviewRevision}`. Legacy empty bodies retain compatibility but cannot publish pending reviews. Validation, exact version binding and audit stay enforced.
- Workbench owns authenticated `GET/PUT /api/notifications/workflow-watches/{workflowId}` (`{watching:boolean}`) and server-key-only `POST /api/notifications/internal/workflows`. It derives the subscriber from the session and reuses the personal inbox/SSE. See [dependency review](workflow-dependency-review.md).

## Exact incident execution filter (2026-10-15)

GET /api/v1/process-instances accepts optional incidentId (UUID). This intersects
other server filters and pagination with the owning execution: a reference-less
rolled-back start matches that incident's failureId exactly; a runtime/child
incident matches its recorded root; a recovered start follows its recorded recovery
process. No new registry/schema is created. Unknown IDs return404
EXECUTION_INCIDENT_NOT_FOUND and malformed UUIDs return400; neither falls back to
all executions. Empty matches have zero pages. Existing no-parameter callers and
recovery authorization remain unchanged. Release Workflow Service before the SPA.

## Incident display fields (2026-10-15)

Global, per-process and detail incident responses add nullable caseNumber,
activityName and activityType alongside unchanged businessKey/activityId fields.
caseNumber requires explicit CASE origin on the root execution or recorded failed
start; arbitrary TEST/API business references are not classified as cases. Labels
come from the exact published workflow version. A boundary event includes its
attached task's saved name when available; unnamed events use a readable type.
Unavailable context returns null without hiding the incident or its raw IDs.
This is additive and requires no migration, Case API or Notification change.

## Cases created-date search (2026-10-12)

`GET /api/v1/cases/page` accepts optional `createdFrom` and `createdTo` in
`YYYY-MM-DD` format, together with the existing `search`, `page` and `size`.
Both dates include the full Singapore day. Either bound may be omitted; using
the same date at both ends searches one day. Start after end or years outside
1..9999 returns HTTP 400 `INVALID_CREATED_DATE_RANGE`; malformed/impossible date
parameters return HTTP 400 `INVALID_REQUEST`. Count and rows use the same
parameterized filters, with stable `created_at DESC, id DESC` paging.

Example: `/api/v1/cases/page?page=0&size=25&search=Contract&createdFrom=2026-10-11&createdTo=2026-10-12`.
No-filter requests and the compatibility array endpoint are unchanged. Deploy
Case API before the Cases UI. No gateway registration or schema change is needed.

Phase 1 has separate Case API and Workflow Service contracts. They are application/internal boundaries, not the future public API Gateway contract. Through the frontend proxy, Workflow Swagger is `/swagger-ui.html` and Case Swagger is `/case-api/swagger-ui.html`. The proxy forwards `/case-api` as `X-Forwarded-Prefix`, and Case API honors framework forwarding headers so its Swagger redirect, assets and OpenAPI configuration remain under the Case API prefix.

## Case API

Case API owns business cases and business-facing status. Base path: `/api/v1/cases` on port 8081.

- `POST /` — create a case from `requestTypeCode` and optional `payload`; callers cannot supply case number, sequence or workflow key
- `GET /page?page=0&size=25` — list cases using zero-based server-side pagination; size defaults to 25, is capped at 100, and the response contains `items`, paging metadata and the full result count
- `GET /` — legacy array-list compatibility for already-loaded Phase 1 clients; new callers must use `/page`
- `GET /{id}` — load one case including the pinned workflow association
- `POST /{id}/workflow/retry` — retry a `PENDING_START`/`FAILED` workflow start without deleting the case
- `POST /{id}/workflow/sync` — explicitly read the pinned process and active parent/immediate-child tasks from Workflow Service, then persist generic approval/engine status
- `POST /api/v1/internal/cases` — an explicitly granted service opens a case with `{requestTypeCode, applicationName, externalReference, payload}`. Source and creator derive from the verified service. An existing external reference for the same request type and application returns the original case. The response contains `{caseId, caseNumber, processInstanceId, startError, created}`.
- `PATCH /api/v1/internal/cases/{id}/workflow-status` — Workflow Service's status callback (service JWT `case.status.service`): bound process only, permitted transitions only, repeats deduplicated. See [pif-service-integration.md](pif-service-integration.md)

Request-type configuration uses `/api/v1/request-types`:

- `GET /` — list request types with `payloadFields` and all immutable numbering versions
- `POST /` — always returns HTTP 409 `CONFIGURATION_PUBLICATION_SELECTION_REQUIRED` for an editor; create and update request types through configuration authoring (`/api/v1/configuration-authoring`), where an omitted or null `payloadFields` on a new request type defaults to `[]`
- `POST /{id}/numbering-schemes` — create a future scheme version; the prior open period is closed the day before
- `PUT /{id}/workflow-route` — change the route for future cases after validating a published `MAIN` workflow
- `GET /api/v1/workflow-catalog/main` — Case API facade over Workflow Service's published-MAIN catalogue

Case creation resolves the effective scheme and route server-side. The generated value is `{PREFIX}-{YYYYMM}-{seven-digit sequence}`; its counter is keyed by scheme and year, not month. Workflow start failures return the persisted case with `SUBMITTED` / `PENDING_START` and an error message.

Both case creation routes reject undefined top-level payload fields with HTTP 400
`UNDEFINED_CASE_FIELD` before saving a case, allocating its number, or starting
the workflow. A type with an empty `payloadFields` list accepts omitted or empty
case data. The internal route retains `RESERVED_CASE_VARIABLE` for platform-owned
names. See [Case workflow retry behavior](case-api.md#case-data-fields).

Both services currently accept `X-Actor` as audit context. It is not authentication. Configuration endpoints require an administrative role once real authorization is introduced.

## Workflow Service

Directory-user decision outputs with no selection return explicit JSON null for
the user ID and its Name/Email companions, in both direct evaluation and explicitly
mapped BPMN variables. An empty-string user ID is not a no-selection value. Cleared
DMN user cells may retain literal null internally; see docs/dmn-decisions.md for the
Flowable runtime compatibility handling. Existing published versions are supported.

## Workflow definitions

Base path: `/api/v1/workflow-definitions`

- `POST /` — create a `MAIN` or `REUSABLE` definition with blank BPMN draft; omit `key` for server-generated name-based identity, or supply an explicit valid key for compatibility
- `GET /` — list definitions; optional `type` and `status` filters
- `GET /reusable-versions` — list published reusable versions for Call Activity selection
- `GET /{id}` and `PUT /{id}` — definition details and metadata update
- `DELETE /{id}` — delete a definition only when it has never been published; published definitions return `409 PUBLISHED_WORKFLOW_DELETE_NOT_ALLOWED`
- `GET /{id}/draft`, `PUT /{id}/draft`, `POST /{id}/drafts` — load/save/create the next draft
- `POST /{id}/validate` and `POST /{id}/publish` — validate and publish
- `GET /{id}/versions` and `GET /{id}/versions/{version}` — immutable version history
- `GET /{id}/audit` — paginated definition audit history

Through Workbench, signed-in users can read the definition list and `/reusable-versions` metadata. The unfiltered definition list includes MAIN and REUSABLE names, and Start Case uses `?type=MAIN`. Definition detail, version history and audit history require a verified active Workbench session and either `workflow-editor` or `workflow-publisher`.

The optional `X-Actor` header is audit context only; it is not authentication.

Workflow authoring reads email templates via `GET /api/v1/notification-templates` for published template summaries and `GET /api/v1/notification-templates/versions` for version content. Both require a verified active Workbench session and either `workflow-editor` or `workflow-publisher`.

## Decision definitions

Base path: `/api/v1/decision-definitions`

- `POST /` — create a decision definition with a blank DMN Decision Table draft
- `GET /` — list decision definition metadata
- `GET /{id}` — load a decision definition and its current draft, including DMN
- `DELETE /{id}` — delete a definition only when it has never been published; published definitions return `409 PUBLISHED_DECISION_DELETE_NOT_ALLOWED`
- `PUT /{id}/draft` and `POST /{id}/drafts` — save the current draft or create the next version
- `POST /{id}/validate` and `POST /{id}/publish` — validate and publish through Flowable DMN
- `GET /{id}/versions` and `GET /{id}/versions/{version}` — list versions or load one version, including DMN
- `GET /{id}/audit` — paginated definition audit history
- `GET /published-versions` — list versions available to BPMN Business Rule Tasks

Decision detail, version history and audit history require a verified active Workbench session and either `decision-editor` or `decision-publisher`. Both decision catalogues return metadata and are available to signed-in Workbench users. The protected workflow and decision reads require Workbench RBAC, and the service resolves roles from Workbench.

Base path: `/api/v1/decision-evaluations`

- `POST /` — evaluate a published decision by stable application key and explicit version; omit the version to use the latest published version

The evaluation response contains the application decision key/version and the single-result output map. The API never accepts or exposes a Flowable deployment ID as the caller's decision selector.

## Process instances

Base path: `/api/v1/process-instances`

- `POST /` — start a published MAIN workflow by application key and optional version
- `GET /{id}` — status, variables, active activities and parent/child links; `workflowDefinitionId` identifies the originating application workflow for UI navigation
- `GET /{id}/history` — ordered activity history
- `GET /{id}/diagram` — BPMN plus completed/active element IDs for highlighting
- `GET /{processInstanceId}/workflow-versions/{definitionId}/{version}` — return `{ "bpmnXml": "<BPMN XML>" }` for a published version reachable from a visible case's root execution. `bpmnXml` is a string and the only response field. The execution ID may identify the root or a child, `definitionId` is a workflow UUID, and `version` is its positive integer version. The service follows the root's deployed version and at most 64 levels of exact BPMN Call Activity pins recorded at publication. This endpoint uses the same Workbench identity, session and case visibility checks as the runtime diagram. A hidden, missing or non-case execution returns `404 PROCESS_NOT_FOUND`, and an unreachable or missing version returns `404 WORKFLOW_VERSION_NOT_FOUND`. Malformed version parameters return `400 INVALID_REQUEST`. Upstream access failures return 503 with `RBAC_UNAVAILABLE` for Workbench RBAC or `CASE_ACCESS_UNAVAILABLE` when case access cannot be verified.

`GET /api/v1/workflow-catalog/main` returns published `MAIN` workflow keys and latest versions. Case API uses this to validate request-type routes. A workflow definition remains eligible when it has a published version plus a newer draft.

Case API is the owner of initial workflow selection for business cases. Workflow Service starts the exact requested published process and returns the actual definition version/instance ID; it does not inspect Case API tables.

## User tasks

Base path: `/api/v1/tasks`

- `GET /case-page?processInstanceIds=id1,id2` — additive Case list task read for
  1-100 process IDs. Returns `[{processInstanceId,available,tasks}]` using existing
  task DTOs, fresh action hints and verified read authorization. Nested reusable
  tasks are discovered through public Flowable call history without diagrams or
  process variables. Successful RBAC/responsibility reads are request-local only.
  Limits: 1000 process instances/request, 64 nesting levels, 500 tasks/tree and
  5000 returned tasks. Denied, failed or oversized trees return `available:false`
  with no tasks, preserving other available entries. Empty/blank/oversized request
  lists return400. Approval commands retain independent authorization. Existing
  single-process task reads remain supported.

- `GET /` — list; optional assignee, candidate group and process filters; each task includes resolved candidate groups
- `GET /{id}` — get one task, including resolved candidate groups
- `PUT /{id}/assignee` - assign/reassign active general work; body `{ "assignee": "user-id-or-email" }`; returns TaskResponse. Approval/legacy tasks reject edits (409); suspended tasks reject edits (409); missing/completed tasks return 404; blank or over-120-character values return 400.
- `POST /{id}/claim` — claim for an assignee
- `POST /{id}/complete` — complete with variables

The Phase 1 runtime approval console uses these APIs directly. Its conventional completion variables are `approved` (boolean), `approvalComment` (string) and `approvedBy` (string). Because Phase 1 has no real authentication/authorization, its typed test-user claim is for local testing only; a production boundary must obtain the actor from authenticated identity and verify candidate membership.

The Case detail screen uses the same task APIs for its approval cards after Case API synchronizes the case. It displays the resolved assignee and candidate groups. Case screens do not accept a typed claimant: Approve/Reject is enabled only when the published workflow resolved an exact assignee. The Case list exposes direct Approve and Reject only for exactly one such active task; multiple active tasks link to per-task review. Unassigned candidate-group tasks require future authenticated membership and claim.

Candidate groups provide any-one-of-many eligibility for a single task completion. They do not record multiple votes. Required multiple approvals are represented as separate User Tasks and gateway synchronization in the current supported BPMN model.

Assignment and notification are separate concerns. A User Task may resolve a fixed assignee or candidate group from process variables, including DMN outputs, but Phase 1 does not send email, Teams or in-application notifications.

## Workflow-to-case status

The BPMN **Update case status** catalogue action reads the `caseId` process variable supplied at start and calls Case API's private service status route over HTTP as Workflow Service (no user session). Authors select a controlled business status and optional current-step label; they do not enter URLs or implementation classes. Place the activity wherever a workflow must project a meaningful business status. This is synchronous Phase 1 behavior, not RabbitMQ.

## Errors

Errors use one JSON envelope containing timestamp, HTTP status, stable application code, safe message, trace ID and optional validation details. Invalid JSON returns 400, missing resources return 404, concurrent draft modification returns 409, and unexpected details are logged server-side rather than exposed.

## Task completion action

Task DTOs include additive `completionAction`: APPROVAL, COMPLETE, SUBMIT_INFORMATION, REVIEW or ACKNOWLEDGE, derived from the exact runtime BPMN. General work completion uses the existing task-completion endpoint with `taskAction` and optional `taskComment`; SUBMIT_INFORMATION also requires nonblank `submittedInformation`. General tasks reject any payload containing `approved`, and an explicit `taskAction` must match the configured action. Legacy tasks without metadata continue to return APPROVAL. Existing claim/authentication boundaries are unchanged.

Assignment changes emit TASK_ASSIGNED with previous/new assignee and completionAction in the same transaction; an unchanged assignee emits no event. This endpoint does not complete work, alter case ownership, change published BPMN or replace authenticated task authorization.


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


## Cases search (2026-10-01)

GET /api/v1/cases/page accepts optional search (maximum 200 characters). Case API trims the term and applies a parameterized case-insensitive literal substring filter to case number, request type name/code, stored status and creator. Search count and rows use identical joins/filter with existing stable ordering, maximum page size 100 and zero-based pagination. Blank search preserves the existing contract; the legacy array endpoint is unchanged. Workbench Search/Clear reset to page zero while retaining page size and refreshing only visible cases in batches of five. No migration or Workflow/Notification Service change. Search does not query payload, workflow names or assignees. Source files: CaseController.java, CaseService.java, CaseServicePaginationTest.java. Current Phase 1/2 remains unchanged.

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.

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
## Reusable invocation override contracts (2026-10-06)

Draft XML may store `app:elementOverrides` on a Call Activity as a JSON list of `{elementId, property, value}`; references and allowed fields are validated against the selected published child version (maximum 500 entries, no duplicate element/property pair). Values are literals or single `${parentVariable}` references. Engine-owned `__reusableOverrides` is rejected in public start/completion input and reserved mapping targets. The existing process diagram/history/timeline endpoints project effective invocation names/configuration while exact workflow-version endpoints continue returning immutable template XML. The contextual definition UI verifies that its process belongs to the requested workflow/version before showing runtime diagram XML.

Reminder metadata adds reminderTesting, reminderDelaySeconds, reminderRepeatSeconds and reminderFinalSeconds. Seconds require `REMINDER_TEST_SECONDS_ENABLED`; disabled runtime requests return REMINDER_TESTING_DISABLED. Invalid resolved delays return REMINDER_DELAY_INVALID. Scheduled audit metadata includes timingMode=TEST_SECONDS, seconds and dueAt; it contains no recipient payload. API paths, Case API contracts and notification.send.v1 remain unchanged.
## Execution recovery (2026-10-06)

GET /api/v1/process-instances now accepts FAILED in addition to ACTIVE/COMPLETED.
It includes unresolved start incidents without a processInstanceId and returns
failureId, failureMessage and recoveryAction. Active roots with unresolved
incidents show FAILED while preserving their underlying engine wait state.

POST /api/v1/process-instances/failures/{failureId}/restart accepts variables and
confirmLegacyTestApi, requires the dedicated gateway credential plus its verified
sup role, and uses the original published workflow version. Case-origin starts
are forbidden through this endpoint. Case API owns the browser command
POST /api/v1/cases/{caseId}/workflow/retry?failureId={failureId} and calls the
separate internal `POST /api/v1/internal/case-workflows/failures/{id}/restart` endpoint with its own credential and saved data.
Case key/business reference/correlation are validated before recovery.

Recovery of a dead-letter job resumes the existing instance; queueing is audited
separately and resolution waits for engine success. Repeated resolved-start
requests return the recorded recovered instance. Failed commands append safe
failure history after rollback. No starting variables are stored in audit or
incidents. See [execution recovery](execution-recovery.md) and ADR-012 for setup,
the sup role, server-only credentials and legacy-origin handling.

## DLQ recovery query and incident-aware runtime

`GET /api/v1/dead-letter-jobs?status=ACTIVE&page=0&size=25` returns paged recovery
records: items, page, size, totalElements and totalPages. Status is ACTIVE (default),
ALL or RESOLVED; page is nonnegative and size is 1-100. Items include failureId,
root/process IDs, workflow identity/name/version, root businessKey and native
origin/reference, failedStep, safe failureMessage, failureCount, lastOccurredAt,
resolvedAt, recoveryStatus and canRetry. Recovery states are AWAITING_RETRY,
RETRY_QUEUED, RESOLVED or UNAVAILABLE. Event membership preserves history even if
an intermediate retry failure is categorized ASYNC_JOB. Paging orders by
last_occurred_at DESC, id DESC; native job APIs determine retry availability.

Retry uses existing `POST /api/v1/process-instances/failures/{failureId}/restart`
with an empty variables object. Supervisor authorization and internal credentials
remain unchanged. This resumes a native job, not a new process.

Process detail adds failureId, failureMessage, recoveryAction, recoveryStatus and
engineStatus. Its status and the Execution Monitor summary are FAILED whenever
root/descendant incidents remain unresolved, even if native history is complete.
Execution summaries also return recoveryStatus. Case sync persists FAILED and its
safe lastError separately from the Case business state. See execution-recovery.md
for background reconciliation timing and visible status refresh.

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
## Case interaction notification contract (2026-10-08)

Workbench owns `POST /api/notifications/internal/cases`, protected by a dedicated
`X-Case-Notification-Key` file credential, and browser `GET /api/notifications/stream`,
protected by a verified bearer and existing account-bound Workbench session.
Internal batches contain event UUID, numeric case ID, case number, task name,
completion action and up to 100 explicit provider/user/tenant recipients.
Returns 201 when alerts were added, 200 on duplicate acceptance, 400 for invalid
content, 401 for wrong credential and 503 for missing configuration/persistence.
SSE emits `notifications` snapshots and `session-expired`; heartbeat comments
keep proxies alive. No event-by-event replay promise is made. Existing inbox
summary/list/read/clear contracts remain intact. This is Workbench intake, not
a Notification Service API or Case API mutation. See
[full contract and configuration](case-interaction-notifications.md).
## Workflow Incidents UI (2026-10-12)

DEV Workbench now uses `GET /api/v1/incidents?page=0&size=25` as its global incident
list. Omit optional `status`, `category` and `severity` to include every recorded
incident, including resolved records and failures without an engine process.
`GET /api/v1/incidents/{id}` supplies its recorded occurrence/recovery history.
No new backend contract or migration is required. `/workflow/dead-letters` opens
Workflow Incidents; retained Notification DLQ recovery is at
`/workflow/dead-letters/notifications`. Native recovery and protected credentials
remain unchanged. The older broker-only page descriptions below are historical.

### Task action authority

For external cases, task responses include `externalApplication`. In Cases, claim, complete, group voting and approval-group changes return 403 `CASE_HANDLED_EXTERNALLY`. Admin and superadmin can reassign eligible tasks to a canonical Entra user. Other users receive 403 `TASK_REASSIGN_FORBIDDEN`. Approval tasks preserve the 409 `TASK_ASSIGNEE_READ_ONLY` rule. `GET /api/v1/workflow-task-roles` supplies role codes and labels for Designer under the same access rule as approval-group lookup.

Service task decisions use `POST /api/v1/internal/task-operations/authorize` before saving and `POST /api/v1/internal/task-operations/complete` to deliver the authorized command. See [generic service integration](generic-service-integration.md).

Task responses include boolean `canComplete` and `canReassign` alongside `canApprove`.
These verified-user presentation hints do not authorize commands; `canApprove` is
false for CASE creators and reflects group voting's existing `canVote` when present.
The user-command routes reject disallowed actions with HTTP 403 and codes:
`TASK_NOT_ASSIGNEE`, `TASK_NOT_CANDIDATE`, `TASK_SELF_APPROVAL_FORBIDDEN`,
`TASK_CLAIM_FOR_OTHER_FORBIDDEN`, `TASK_REASSIGN_FORBIDDEN`,
`TASK_CREATOR_NOT_TRUSTED` (unknown or unlisted creator),
`TASK_CREATOR_UNAVAILABLE` (Case API lookup or case verification failed),
`TASK_SERVICE_BOUND` (public completion of a service-owned task or public claim
or reassignment of a service-owned approval or review), or
`TASK_AUTHORIZATION_UNAVAILABLE` (root origin cannot be verified).
Unknown/percent-encoded raw task IDs return HTTP 404 `TASK_NOT_FOUND` from the
visibility filter; active and historic task ancestry are scoped before dispatch.
Reassignment of an approval without `app:delegatedService` returns HTTP 409
`TASK_ASSIGNEE_READ_ONLY` when the viewer otherwise has reassignment authority.
See [task authorization](workflow-cases-live-rbac.md#task-command-authorization-2026-11-18)
for assignee, candidate, creator, supervisor and TEST-starter rules.

Task authorization review: `POST /api/v1/process-instances` returns 403
`PROCESS_ORIGIN_FORBIDDEN` for TEST requests with any case-insensitive `draft:`
originReference, and for CASE origin in every authentication mode. Published-version TEST
starts remain supported without personal tester privileges. Public workflow create
and copy reject the reserved `authoring_test_` key prefix (case-insensitive), with
400 `WORKFLOW_KEY_RESERVED` in the service and normal validation errors at the DTO
boundary. Dedicated personal-draft test and internal Case starts remain separate.
Case API uses the authenticated internal start route. Workbench RBAC is always
active, and candidate-group commands require current membership verification.
Unverified role headers never grant supervisor privileges. Supervisor self-assignment
requires candidacy; ordinary hand-off to other users remains allowed. Unknown and
invisible task IDs both return 404 `TASK_NOT_FOUND`, message `Task not found`.
TEST APPROVAL canReassign is false, matching the existing assignment action lock;
claim-for-a-chosen-test-user uses its independent verified TEST-starter policy.
