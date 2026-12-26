# Local directory selection in DMN (2026-10-02)

Phase 1/2 extension. No Entra connection, sign-in simulation, domain authorization,
database migration, Case API change or shared Notification Service source change.

## Try it in Workbench

1. Open Decisions, create a draft (or Edit a published decision to create its next draft).
2. Double-click an output header. Set its variable name to `approverUser` and Type to **User (directory)**.
3. Add a rule and click its **Select user** cell. Search the local directory and click the user's name, email or row to select immediately.
   Users without email are shown but cannot be selected; disabled users are omitted.
4. Save and reopen the draft, then Validate and Publish.
5. In the BPMN Business Rule Task, pin that published decision version and explicitly map:
   `approverUser -> approverUser`, `approverName -> approverName`,
   `approverEmail -> approverEmail`. Keep the normal explicit input mappings.
6. Set the later User Task/Approval Task Assignee to `${approverUser}`.
7. Add an explicit Send notification activity using recipient `${approverEmail}`,
   recipient name `${approverName}` and a published template key/version.
   For example, place it before the waiting User Task. It queues notification intent
   as the workflow enters that part of the model; broker acceptance is not delivery.
8. When the task/notification is inside a reusable child, explicitly pass all three
   variables through the Call Activity's input mappings.

Assignment or reassignment alone does not send an email. Runtime changes to a general
task's assignee do not reevaluate an earlier DMN decision or rewrite its output variables.
Approval assignees remain workflow-selected and cannot be changed from Case controls.

The current Case list/detail assignment dropdown and Browse users picker use the same
backend catalogue. Existing historical assignees remain visible. Legacy fixture code
is retained only to display historical identity names; it no longer supplies choices.

## Configuration and data

Workflow Service's `UserDirectory` is the shared backend contract for paged search
and lookup. The implemented providers are `local` and `disabled`; Entra/Graph is a
future adapter, not an implemented integration.

- Normal configuration defaults to `USER_DIRECTORY_PROVIDER=disabled`.
- Source local Compose explicitly sets `USER_DIRECTORY_PROVIDER=local`; native
  `local` profile also enables it unless the environment overrides it.
- Default fixture file: `services/workflow-service/src/main/resources/directory/local-users.json`.
- Optional external resource: `USER_DIRECTORY_LOCAL_USERS=file:/config/local-users.json`;
  supply that file through your deployment's read-only mount. Stable IDs must remain
  unchanged when names/email change. Rebuild for packaged changes, restart for external changes.
- Fields: `id`, `name`, `email`, `enabled`. IDs are separate from email and restricted
  to 1–120 letters/digits/`@._-`; IDs must be unique. Missing email is allowed in the
  catalogue for negative testing but prevents selection/publication/execution.
- Six usable users have IDs `local-alice` through `local-frank` and `@example.com`
  addresses, compatible with the existing shared Notification local allowlist.
- `local-no-email` is searchable but not selectable; `local-disabled` is excluded.

These are test identities, not login accounts or evidence of an authorized approver.
No authentication bypass configuration was introduced or changed. Do not enable the
local directory in production. Entra requires a backend Graph adapter, permissions/
consent and identity-based task authorization before treating these IDs as real users.

## API and DMN contract

Through Workbench's existing authenticated Workflow gateway:

- `GET /api/v1/directory/users?search=&page=0&size=25`: `provider`, `items`,
  `page`, `size`, `totalElements`. Page is nonnegative, size 1–100, search <=200 characters.
- `GET /api/v1/directory/users/{id}`: active user with email; stable errors
  `DIRECTORY_USER_UNAVAILABLE`, `DIRECTORY_USER_EMAIL_MISSING`, `DIRECTORY_DISABLED`.

The canonical output remains `typeRef="string"`. A moddle extension persists
`directory:userSelection="directory"` under
`https://uobkh.example/workflow-platform/dmn`. Each rule stores a quoted stable ID;
email and display name are not copied into immutable rule XML. Native modeling
commands preserve the normal undo/redo and column lifecycle. Published viewers stay read-only.

Publication validates the column metadata, literal selections, active recipients and
companion-output naming conflicts. Execution enriches the result from the **exact**
published application's DMN XML selected by the engine executable key. No Flowable
tables are queried. Both direct evaluation and BPMN execution resolve the current
directory contact each time. Existing unmarked decisions retain their output behavior.

For an output name ending in `User`, remove that suffix and add `Name` / `Email`
(`approverUser` yields `approverName` and `approverEmail`). Otherwise append the suffixes
(`owner` yields `ownerName` and `ownerEmail`). These are extra evaluation outputs,
not visible companion columns; authors explicitly map them in BPMN. A colliding
column/companion name, invalid selection expression or unsupported marker prevents
publication. An unavailable recipient at execution fails the command rather than
sending to a stale or guessed address. No matched rule leaves contact outputs null.

General assignment retains the existing legacy-ID API contract; new `local-` IDs
are checked against the configured directory before Flowable assignment. Entra
and comprehensive assignment authorization are deferred.

## Files

Source: `directory/{DirectoryUser,UserDirectory,LocalUserDirectory,UserDirectoryController}.java`,
`DecisionUserOutputs.java`, DMN service/adapter/delegate, version repository,
WorkflowTaskService, application configuration, fixtures and Compose.
Workbench: `dmn/userSelection.js`, DmnEditor, DirectoryUserPicker, CaseTaskAssignee,
DmnReadOnlyViewer, API types/client, PropertiesPanel help and styles.
Regression coverage: directory unit tests, current-email/metadata tests, actual
Flowable DMN/workflow/outbox acceptance and real dmn-js Shadow DOM interaction tests.

## Verification and repeatable demonstration

- Workflow Service: 47 tests, 46 passed / 1 infrastructure test skipped. The Java 21
  suite ran in a Maven container; Docker-dependent PostgreSQL acceptance was not run.
- Workbench Workflow UI: 121 tests passed across 40 files.
- Decisions TypeScript/production build and six independent UI Docker builds passed.
- Workflow Service image built; only Workflow Service and six shared-source UI
  containers were recreated with `--no-deps`. Case API, gateway, databases and
  shared Notification containers were not rebuilt.
- Workflow Service health UP. Seven Workflow module manifests, SHA-384 asset
  integrity and mount/unmount/remount checks passed; four existing remote manifests passed.
- Local end-to-end demo: `local-alice` was assigned, the shared Notification Service
  delivered the rendered email to `alice@example.com` in Mailpit, and the approval completed.
- Browser visual verification unavailable: browser bridge rejected the connection.
  Automated real-modeler interaction is distinct from rendered browser verification.

From Source run `node scripts/verify-local-directory.mjs` against the existing local
stacks. It creates clearly labelled immutable demo decision/workflow/template versions,
starts one TEST execution, checks assignment and Mailpit delivery, and completes it.
Each run leaves its labelled definitions and test message for inspection; it never
deletes inbox messages or existing data. Output includes the Workbench URLs.
Open Mailpit at http://localhost:8025.

Next: open the demo in Workbench, choose Edit decision, change the user in the new draft,
publish, and explicitly adopt its version in a new workflow draft. Entra remains future
work. No commit/push or existing published-definition mutation.

### Optional approvers and clearing a selection (2026-10-02)

Runtime correction (2026-10-06): Flowable 8 rejects literal null in string-typed
results. DirectoryDmnConfiguration/DirectoryRuleEngineExecutor now use the exact
pinned application metadata to handle only cleared directory-user entries as
empty outputs without mutating cached models or published resources.
DecisionUserOutputs returns explicit null ID/Name/Email values. Rebuild Workflow
Service; existing published decisions do not require republishing. See ADR-010.

Click a selected user cell, then **Clear selection** in the user picker. The cell
returns to Select user; save the draft to retain the change. Clear uses the normal
DMN modeling command and stores the FEEL null expression. Initially blank user
cells are also accepted at publication. Empty selections evaluate to no user,
name or email; non-empty selections still require an available directory user.

For condition-dependent approvals, explicitly route around unused approval and
Send notification activities, for example using approvalCount. Empty selections
do not automatically skip tasks or notifications. Published versions stay immutable.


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
[setup, usage and troubleshooting](../entra-user-directory.md).
