# Case interaction inbox and SSE

2026-10-23: Case API V9 independently captures final business-status updates for
the original creator. Private gateway case-results intake validates identity/
tenant and reuses shared inbox receipts, including retry after Clear all. Existing
task creation/assignment alerts retain their separate recipients. No email or
Workflow Service change. See ADR-023 for result states, ordering and rollout.

2026-10-23: Case API V9 independently captures final business-status updates for
the original creator. Private gateway case-results intake validates identity/
tenant and reuses shared inbox receipts, including retry after Clear all. Existing
task creation/assignment alerts retain their separate recipients. No email or
Workflow Service change. See ADR-023 for result states, ordering and rollout.

Implemented 2026-10-08 as an opt-in extension to the current Phase 1/2 services.
The Workbench implementation is in
`C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on `dev` (local
Workbench hosting moved on 2026-10-12; Source and its SSE override were retained).
Shared Notification Service is unchanged: this feature sends no email and does
not use its templates, SMTP, RabbitMQ queues or delivery ledger.

## Recipients and trigger

Flowable `TASK_CREATED` and `TASK_ASSIGNED` events write an intent in
`application.case_interaction_outbox` in the engine command transaction (Flyway
V12). Rolled-back commands cannot create alerts. The worker uses public Task,
History and Repository APIs and the native top-level `CASE` reference to find the
owning case, including tasks in nested reusable children. Designer test processes,
completed tasks and superseded assignment events are skipped. Existing active
tasks are reconciled in batches of 100 after enabling the feature.

If the task has an assignee, notify that user only. Otherwise expand every
candidate group and notify the union of all enabled members, once per user.
Entra assignments use `entra-<tenant UUID>-<user object UUID>`; Keycloak assigned
users use `keycloak:<user ID>`. Email addresses, default actors and ambiguous
names are never guessed. Entra group object UUIDs can be used directly. Named
workflow groups require `CASE_NOTIFICATIONS_GROUP_MAP`, a JSON object such as
`{"approvers":"<Entra group UUID>"}`. This maps recipient lookup only; it does
not configure task claim permissions, application roles or module access.

Entra expansion follows Microsoft Graph transitive user membership pages, excludes
disabled accounts and deduplicates users across groups. Configure the existing
`USER_DIRECTORY_PROVIDER=entra` adapter with backend-only credentials and
application permissions for user reads and group membership reads (for example
`User.Read.All` plus `GroupMember.Read.All`, with admin consent). Hidden membership
may require `Member.Read.Hidden`. See the [Graph membership API](https://learn.microsoft.com/en-us/graph/api/group-list-transitivemembers?view=graph-rest-1.0).
The local directory does not expose group membership; such tasks remain pending
for retry until a supported provider/mapping is available. Membership expansion
is bounded at 100 pages of 100 and fails without partial publication if unavailable
or over that bound.

## Delivery and authentication

The worker claims 10 intents per tick (default two seconds), rechecks task state
after directory lookup, and posts recipient batches of 100 to Workbench
`POST /api/notifications/internal/cases`. A dedicated random file credential
is mounted read-only into both servers; browsers never receive it. Workbench
validates tenant, recipients, action and case ID and constructs the case link.
No browser authentication bypass grants access to this internal endpoint.

Workbench commits each batch and duplicate receipt atomically to its existing
personal inbox. Receipts survive Clear all, preventing an interrupted delivery
retry from recreating dismissed alerts. Outages retry indefinitely with backoff
up to five minutes; abandoned processing leases become eligible after 120
seconds. Earlier intents superseded by a later assignment are skipped. No outbox
or receipt retention cleanup is implemented yet; capacity/retention must be
planned before high-volume use.

The shared Workbench navbar fetches `/api/notifications/stream` using its existing
bearer/session-aware Axios client. It receives an authoritative inbox snapshot,
then changed snapshots and heartbeats. Reconnection restores current state, not
an event-by-event replay; durable REST paging retains older alerts. Each stream
checks only its user's inbox every two seconds, so delivery is near-real-time
with bounded polling at the gateway, not database push. Capacity is capped at six
streams per user and 2,000 total per gateway process. Each connection lasts at
most four minutes or the token lifetime and reconnects with a fresh token.

Streaming never touches the session idle clock or creates a missing session.
Sessions created after this release store stable provider/user ownership so token
refresh does not change the account binding. Older sessions are accepted only
with their original session subject; they may require signing in again after
refresh. Logout/revocation closes the stream; account changes abort old requests.
The bell refreshes its complete first page when open and links to the case only
when that module is available to the user. Notifications grant no approval or
claim authority. The case/task APIs remain authoritative if an alert refers to a
task that subsequently completed or was reassigned; existing alerts are history
and are not automatically removed on completion.

## Configuration and local deployment

Defaults keep capture disabled. Set `CASE_NOTIFICATIONS_ENABLED=true`,
`CASE_NOTIFICATIONS_WORKBENCH_URL`, `CASE_NOTIFICATIONS_KEY_FILE` and optional
`CASE_NOTIFICATIONS_GROUP_MAP`; credentials must remain server-side. Workflow
directory and Workbench must use the same Entra tenant.

For this local stack create a random base64url credential in ignored
`.local/case-notifications/gateway.key`. Mount that same file through Workbench
`deployment/local.env` (`CASE_NOTIFICATIONS_KEY_FILE_HOST`). Do not replace
existing credentials or edit tracked `.env` files.

```powershell
# Source checkout; retain this override on later Workflow Service deployments.
docker compose -f docker-compose.yml -f deployment/compose.case-notifications.local.yml config --quiet
docker compose -f docker-compose.yml -f deployment/compose.case-notifications.local.yml build workflow-service
docker compose -f docker-compose.yml -f deployment/compose.case-notifications.local.yml up -d --no-deps --no-build workflow-service
# Workbench checkout; builds/replaces only gateway and combined SPA.
./deployment/deploy-local.ps1 -Services backend,frontend
```

Flyway V12 is additive; preserve populated databases. No Case API, Cases MFE,
Email editor-specific image or shared Notification Service rebuild is required.
For diagnostics query only `application.case_interaction_outbox` status and
`last_error` (safe code); never manipulate Flowable `ACT_*` tables. Unmapped users,
groups or Graph permission failures remain pending. A running healthy service is
not proof that the external directory mapping and signed-in browser flow work.

## Verification

Regression coverage includes engine transaction rollback/reassignment, assigned
priority and group unions, Graph pagination/disabled users/unsafe links, nested
case ownership, completed/superseded task skipping, safe retry codes, credential
and tenant validation, PostgreSQL atomic receipts and replay after Clear all,
signed JWT session ownership/refresh/revocation, stream privacy/parsing/abort,
and live bell bursts/account switching. See HANDOFF for actual run results and
deployment acceptance limitations.

Recommended group convention: use stable business codes such as case-approvers
in workflows and maintain the corresponding Entra object IDs in server deployment
configuration. Membership changes belong in Entra, not workflow XML or frontend
code. Do not auto-resolve by display name or hardcode individual group members.
The user has not yet confirmed organisational group mappings; the local map
remains empty. Author new assigned tasks with the existing directory user picker;
legacy/default assignee strings cannot be resolved and remain pending for retry.
Newer intents take priority over historical backfill. Backfill resolves CASE
ownership before capture, excluding old designer/load-test executions.
