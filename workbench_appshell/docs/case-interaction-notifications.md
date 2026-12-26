# Case interaction notifications and SSE

Cases transport correction (2026-10-22): the shared hostFetch bridge now selects
the authenticated Axios fetch adapter with responseType=stream for SSE and passes
the readable body directly to the parser. Previously it buffered events until
connection completion, delaying case rows even while the separate bell worked.
Existing invalidations trigger coalesced authorized REST refresh immediately;
60s/focus recovery and cancellation remain. The Cases built-artifact test proves
a row changes before the fixture HTTP stream closes and unmount cancels it.
Only mfe-cases needs deployment for this correction. No backend/schema/platform
change; this does not repair old cases with unresolved workflow associations.

2026-10-22: case screen status/group progress additionally consume scoped domain
invalidations through the authorized Case/Workflow gateway proxies. The shared
inbox RabbitMQ transports case alerts separately from email. Current creator/action
case visibility is enforced server-side before paging and on direct reads; UI
capabilities still govern action presentation. Short page loops are replaced with
live/focus refresh and a 60s fallback. Global workflow operations remain unchanged.

Implemented 2026-10-08 in the existing Workbench personal inbox and shared navbar.
Workflow Service owns transactional task-event capture and background recipient
resolution; Workbench owns durable inbox receipts and the browser stream. Shared
Notification Service, SMTP/templates, Case API and the independent Cases artifact
are unchanged. Workflow/Email retain their SPA build boundary.

Assigned user first: if an assignee exists, notify only that identity. Otherwise
notify all enabled members of every candidate group, deduplicated across groups.
The current group adapter uses Entra transitive membership. Named workflow groups
need a server-side JSON `CASE_NOTIFICATIONS_GROUP_MAP` in Workflow Service, mapping
each name to its real Entra group object ID. Direct group UUIDs are also supported.
The existing directory application needs user and group membership read permissions
with admin consent (for example User.Read.All and GroupMember.Read.All). Hidden
memberships can need Member.Read.Hidden. These mappings resolve recipients and do
not configure application roles or task claim authorization. Missing mappings or
permissions stay pending for retry; user/email/default-name identity guessing is
not supported. See [Graph membership documentation](https://learn.microsoft.com/en-us/graph/api/group-list-transitivemembers?view=graph-rest-1.0).

## Delivery contract

Workflow Service V12 captures TASK_CREATED/TASK_ASSIGNED in the engine transaction;
rollback produces no alert. The bounded worker follows native CASE root references
including reusable children, skips completed/non-case/superseded tasks and
backfills existing active tasks. It posts batches of up to 100 recipients to
POST /api/notifications/internal/cases with X-Case-Notification-Key, a dedicated
random credential mounted read-only into both servers. No browser token or auth
bypass substitutes for that credential. Workbench validates recipients, tenant,
action and case ID, constructs /workflow/cases/:id, and atomically commits alerts
and workbench_case_notification_receipts. Receipts survive Clear all so delivery
retries cannot resurrect dismissed alerts. Outages retry with backoff in Source.

GET /api/notifications/stream requires a verified bearer and existing same-account
Workbench session. The host Axios fetch adapter retains token/session interceptors
and receives notifications snapshots plus heartbeat comments. On reconnect it
receives current persisted state, not individual historical event replay. Existing
REST paging/read/clear and export notifications remain supported. Gateway checks
the recipient-scoped database summary every two seconds and pushes changed snapshots;
it is near-real-time bounded polling internally. Six streams per user and 2,000
total per gateway process are supported. A stream closes by four minutes or token
expiry, then reconnects with a fresh token. Existing nginx buffering is disabled
and two-second heartbeats fit its 45-second idle timeout.

SSE never creates/touches session activity and closes on revocation/idle expiry.
New sessions bind provider/user ownership independently of refreshed token iat.
Legacy sessions may need signing in again after token refresh. Account changes
abort old streams and ignore late responses. An open bell reloads its whole first
page after a new snapshot, including bursts above the eight-item summary limit.
Clicking opens the case in the same Workbench layout after module access checks;
case/task endpoints still enforce actual access. Old alerts remain history after
task completion/reassignment; they confer no action permission.

## Local setup and release

Workflow Service defaults CASE_NOTIFICATIONS_ENABLED=false. Source's optional
deployment/compose.case-notifications.local.yml enables it, mounts ignored
.local/case-notifications/gateway.key and targets host.docker.internal:4000.
Use that override on later Workflow Service deploys to retain capture. The
Workbench local Compose override mounts the same file using
CASE_NOTIFICATIONS_KEY_FILE_HOST in ignored deployment/local.env. Generate a
random base64url server secret, never copy its contents into VITE_* or tracked
.env files. The backend runtime setting is CASE_NOTIFICATIONS_KEY_FILE.
Set group mappings in Source's ignored .env (or an external environment) and keep
its directory tenant aligned with Workbench ENTRA_TENANT_ID. Protect this route
with private networking/TLS in production; this is local test composition.

Build/deploy Workflow Service (additive migration V12), Workbench backend and
combined frontend only. Case API, mfe-cases and shared Notification Service do
not need rebuilds. Workbench command:

```powershell
./local-deployment/deploy-local.ps1 -Services backend,frontend
```

The Source deployment and diagnostic commands are in
C:/Projects/WorkflowSystem/Source/docs/case-interaction-notifications.md.
Persisted outbox and receipt rows have no retention cleanup yet; plan capacity
before heavy use. Directory expansion is limited to 100 pages of 100 users and
fails/retries beyond that bound. SSE does not independently update case content
or deliver OS/browser push while the application is closed; persisted alerts are
available on the next sign-in.

## Verification and remaining acceptance

Tests cover signed-token stream ownership/refresh/revocation; recipient privacy;
credential/tenant/input checks; PostgreSQL receipt atomicity, rollback and replay
after Clear all; stream UTF-8 framing, cancellation and authentication failure;
live bell bursts, case navigation and account changes; and Source engine rollback,
reassignment, reusable-child ownership, safe retry and Graph pagination.
Actual run results and deployment are recorded in HANDOFF.md. Real Entra browser
sign-in, organisational group mappings/Graph consent and a live business task
acceptance run remain separate from synthetic test evidence. Notification delivery
does not prove or change candidate-group claim authorisation.

Recommended group convention: use stable business codes such as case-approvers
in workflows and maintain the corresponding Entra object IDs in server deployment
configuration. Membership changes belong in Entra, not workflow XML or frontend
code. Do not auto-resolve by display name or hardcode individual group members.
The user has not yet confirmed organisational group mappings; the local map
remains empty. Author new assigned tasks with the existing directory user picker;
legacy/default assignee strings cannot be resolved and remain pending for retry.
Newer intents take priority over historical backfill. Backfill resolves CASE
ownership before capture, excluding old designer/load-test executions.
