# RabbitMQ notifications: backend client

## Multi-pod inbox, 2026-11-18

Sharedservices uses PostgreSQL transactional revision triggers and one dedicated LISTEN session per
inbox instance to broadcast committed changes. Incoming RabbitMQ commands and browser SSE formats
remain unchanged. The gateway has no direct inbox database connection.
`InboxRevisionReconciler` privately checks unique connected owners in batches of 200 every 15 seconds
plus up to 20% jitter. Configure `INBOX_REVISION_CHECK_INTERVAL_MS` or Helm
`sharedInbox.revisionCheckIntervalMs` (1000–300000 ms). First observations/changed revisions use the
existing session/recipient/role-checked refresh. Failed batches do not advance their checkpoints.
Unchanged revisions cause no summary refresh and disconnected owners cause no requests.

Install sharedservices' owner-run V3 on the CURRENT inbox database, deploy its listener/API, then the
gateway. Preserve URLs/credentials, private service keys and all deployment overlays. The active local
source is search-db/sharedservices/public; older Workbench instructions below are historical. See
sharedservices `services/notification_inbox_service/docs/runbooks/multi-pod-inbox.md` for rollout/capacity/rollback.
Earlier no-periodic-check notes below are superseded: the periodic recovery reads small revisions,
not full inboxes. Browser heartbeat, authentication and idle-session behavior remain unchanged.

2026-10-22 local integration: Source's workflow/case initializer extends private
broker definitions with `workflow-changes`, durable CASE projection and separate
least-privilege case/live queues. New in-app RabbitMQ and unchanged shared inbox
are healthy on separate ports/volume; email broker is preserved. Workflow/Cases
live proxy routes stream through the existing authenticated API without idle
touches. API replacement completed under the explicitly approved
-WorkflowCasesOnly -InboxRabbit mode, retaining common gates while deferring the
PDPA permission check. PIF cutover/backup guards remain and its legacy writer is
retained stopped. No PDPA database was created.

As of 2026-10-21, `services/notification_inbox_service` owns the reusable RabbitMQ consumer,
notification APIs, inbox data, receipts and workflow subscriptions. Its independent image and
private API run on port 8083. Sharedservices `notifications/local-infra` owns the existing broker and volume.
The email Notification Service remains independently owned.

The backend retains only business-side durable producer outboxes, a publish-only RabbitMQ
connection, a private HTTP client and authenticated browser SSE. No notification queue is consumed
or declared by the backend. Its existing notification REST routes derive the verified owner and
current Workflow access before calling the shared API; browsers receive no service credentials.

The base local Compose file now includes shared API/producer client settings and private mounts,
so ordinary API releases preserve this configuration. `compose/compose.inbox-rabbitmq.yml` remains
a compatible client-only override. Initialize/deploy sharedservices first; backend deployment
does not recreate shared services.

`INBOX_SERVICE_URL` and `INBOX_SERVICE_KEY_FILE` select shared ownership. `INBOX_RABBITMQ_ENABLED`
enables the producer outbox relay. If the shared service is unavailable, operations fail closed and
producer intents remain durable; the backend never falls back to archived tables on an error.
Legacy direct-SQL code remains temporarily for explicit rollback and isolated tests. In shared
mode the backend delegates all inbox-table operations to the service. The original tables stay
active at the same source; producer outbox tables remain backend-owned.

Shared service owner-key invalidations wake gateway streams. As of 2026-10-22,
there is no periodic bell-summary reconciliation. Summaries load on initial
connection, recipient changes, successful private feed reconnection and explicit
requests. Each successful private feed registration signals currently connected
owners once, recovering changes missed during disconnection without durable SSE
replay. The private feed registers before its first heartbeat; only then does
the gateway reconcile. Failed connections do not trigger summary fetches.

Browser bell heartbeats run every 20 seconds, below the existing 45-second local
proxy read timeout. They check session/token validity and send SSE comments without
summary/database queries or idle touches. Event reads check validity before and
after fetching. Subscribe before the initial read and retain concurrent signals;
initial errors unsubscribe and preserve HTTP errors for browser retry backoff.
Recipient isolation, account changes and read/clear behavior remain. The existing
private feed reconnect guard (2s, no requests while already connected), private
heartbeat and four-minute stream rotation remain; they are not bell-summary polls.
No shared Inbox/SMTP service, schema, credential or platform configuration change.
There is no application DLQ replay UI. Current Workflow producers may continue using their existing
private gateway HTTP endpoints; those now persist through the shared service. RabbitMQ producer
cutover in the separate Workflow repository remains independently deployable.

See the shared service README, facts, message contract and local cutover runbook in
`services/notification_inbox_service/`. Original notification IDs, UTC timestamps, read state, receipts,
subscriptions, broker messages and credentials are preserved by verified source comparison.

The datasource remains the original search-db/workbench/public, explicitly required by the user.
The shared service uses a restricted login for the existing inbox tables; this backend continues
to use the same physical source for its other tables and producer outbox. No storage move is required.
