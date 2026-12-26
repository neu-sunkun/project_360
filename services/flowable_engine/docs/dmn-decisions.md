# DMN Decisions

Successful publication now queues direct workflow dependency review; draft saves do not. Workbench shows affected drafts as Needs review. Untouched prepared drafts select the latest published decision; opened or saved author drafts preserve their XML and require apply/keep review. Publication never changes a published workflow or execution pin. See [dependency review](workflow-dependency-review.md) and [ADR-016](decisions/ADR-016-workflow-dependency-review.md).

## Purpose

Phase 1 supports reusable DMN Decision Tables for deterministic business rules. Authors create and edit tables visually with dmn-js; the Workflow Service owns lifecycle, validation, publication and execution through Flowable DMN.

## Lifecycle and versioning

A decision definition has a stable application key and at most one editable draft. Saving a draft stores canonical DMN XML in the `application` schema and does not deploy it. Publishing validates and deploys the draft, makes the version immutable, and records the Flowable deployment and definition identifiers.

When no draft exists, opening the decision displays the latest published Decision Table in a read-only viewer. Authors can inspect its inputs, outputs and rules without creating a new version. **Edit decision** creates and immediately opens the next versioned draft; it never changes the published table.

A decision definition can be deleted only before any version has been published. Published decisions stay protected so existing workflow pins and Flowable decision history remain valid.

The engine-facing decision key is `<logicalKey>__v<version>`. For example, application decision `approvalRouting` version 2 deploys as `approvalRouting__v2`. This makes a BPMN version's binding deterministic. A newer decision version does not alter an already-published workflow.

## BPMN integration

Authors add a Business Rule Task and select a published decision plus an exact version. They must declare:

- input mappings from process variables to DMN input names
- output mappings from DMN output names to process variables

The draft BPMN retains application IDs and mappings in the `app` namespace. At publication, the Workflow Service verifies that the selected version is published and converts the task to an executable platform-owned delegate configuration. Authors never enter a Java class, Spring bean or Flowable deployment ID.

### Dynamic approval assignment

A decision can also select who is allowed to perform a later User Task. The recommended work-queue pattern is:

1. Add a DMN output such as `approverGroup` with a value such as `MANAGERS` or `COMPLIANCE`.
2. On the Business Rule Task, map decision output `approverGroup` to process variable `approverGroup`.
3. On the User Task, set **Candidate group** to `${approverGroup}`.
4. At runtime, an authenticated member of that group claims the task before completing it.

If the decision returns one exact user, use output/process variable `approverUser` and set **Assignee** to `${approverUser}`. This exact-assignee form enables direct approval from a Case page without asking the user to type an identity. When the approval User Task is inside a reusable workflow, also map parent `approverGroup` (or `approverUser`) to the child variable of the same name on the Call Activity. Published workflow versions keep their existing mappings; changing this configuration requires editing and publishing a new workflow version.

A candidate group can contain many eligible users, but the task completes after one claimant decides. It is not an all-members approval. DMN may return several fixed outputs such as `approver1`, `approver2` and `approver3`, which BPMN maps to three User Task assignee expressions. Because the current completion UI writes one conventional `approved` variable, the safe all-must-approve pattern is sequential tasks with an Exclusive Gateway after each decision; approved continues and rejected ends the flow. Dynamic multi-instance approval and distinct parallel result aggregation are not currently exposed by the designer.

## Approval Routing reference scenario

The acceptance scenario uses inputs `amount`, `riskLevel` and `customerType` and output `approvalType`:

| Rule | Result |
|---|---|
| `amount < 10000`, `riskLevel = LOW`, `customerType = STANDARD` | `NONE` |
| `amount >= 10000`, `riskLevel = LOW`, `customerType = STANDARD` | `MANAGER` |
| `riskLevel = HIGH` | `COMPLIANCE` |

For `MANAGER`, the parent BPMN invokes a separately published reusable Manager Approval process with a native Flowable Call Activity. The parent waits while the child user task is active, receives the mapped `approved` output, and then continues.

## Boundaries

- DMN XML is canonical internally but normal authors use dmn-js rather than editing XML.
- Only Decision Tables with one decision per definition are supported in Phase 1.
- Direct evaluation returns a single output map.
- Decision execution uses Flowable APIs and never accesses `ACT_DMN_*` tables directly.
- Notifications, queues and other asynchronous side effects remain Phase 2 work.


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

### Optional approvers and clearing a selection (2026-10-02)

Click a selected user cell, then **Clear selection** in the user picker. The cell
returns to Select user; save the draft to retain the change. Clear uses the normal
DMN modeling command and stores the FEEL null expression. Initially blank user
cells are also accepted at publication. Empty selections evaluate to no user,
name or email; non-empty selections still require an available directory user.

For condition-dependent approvals, explicitly route around unused approval and
Send notification activities, for example using approvalCount. Empty selections
do not automatically skip tasks or notifications. Published versions stay immutable.

### Optional directory output runtime compatibility (2026-10-06)

Use **Clear selection** for an unused approver. Its canonical DMN expression is
`null`; the API and mapped process variable represent no user as null, rather than
an empty-string identity. Initially blank user cells have the same meaning.

Flowable 8 rejects literal null as a typed string result. Workflow Service now
handles it only for columns explicitly marked **User (directory)**, using the exact
pinned decision's metadata and Flowable's existing empty-output behavior. It returns
explicit null ID, Name and Email outputs without contacting the directory for that
selection. Ordinary string columns are unaffected. Cached engine models, published
XML and version pins remain unchanged, so existing published decisions benefit
after rebuilding/restarting Workflow Service. No UI rebuild or republishing is needed.

For example, a margin rule can select Margin Approver and Contract Approver while
leaving Credit Approver cleared. The workflow still requires an explicit margin
route that skips credit approval; null does not skip a task automatically.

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

### DMN rule-row actions (2026-10-02)

In a decision draft, click the numbered row control (for example 3 ▾) to open the
existing row menu. Choose Remove rule to delete that row; Add rule above/below,
copy/paste and other native actions remain available. Row controls are keyboard
focusable native buttons; Enter/Space activate the menu without adding a rule.
Deletion uses dmn-js commands and supports Ctrl/Cmd+Z undo. Save the draft to
persist the row change. Published viewers remain read-only.

### Designer validation after saving (2026-10-02)

A successful BPMN or DMN draft save clears validation results from the previous
diagram snapshot. Failed saves retain those results and show the save error.
Validate reruns checks and displays the current results; saving alone does not
mean the draft is valid or publishable. Validation/publication rules are unchanged.

### Workflow history table and incremental audit (2026-10-02)

Workflow versions now appear newest first in a semantic table with a fixed 220 px
scrolling viewport (capped at 50dvh), sticky headings and exact immutable-viewer
links. The Decision versions table retains its 320 px viewport and shares table
styling. Both audit timelines start with three records. Show more
reveals at most ten additional records per click until the oldest event. Server
paging is unchanged (25 records per request); cached records are reused and
Move to top retains the displayed history and paging cursor. Failed loads preserve the current visible
count and can be retried. Controls are disabled while fetching.

### Audit footer controls (2026-10-02)

The audit footer follows the last visible record on every expansion. Show more
adds ten additional records; the final batch contains only remaining real records
when fewer than ten remain. The initial preview stays at three. Move to top stays hidden until Show more successfully reveals additional records. It is a
link in that footer: it scrolls and focuses the Definition audit heading inside the
mounted workspace without changing the URL, visible records or paging cursor.
The former Show latest 3 collapse control is removed. Applies to both workflow
and decision definition audits.

### Responsive decision workspace (2026-10-02)

The Decisions list keeps its heading/Create action visible while its keyboard-
focusable table/cards scroll. DMN authoring and exact-version read-only views fit
the measured workspace; table and designer content scroll internally. Create and
history pages adapt at desktop/tablet/phone widths. Audit expansion and immutable
publication behavior are unchanged.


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
