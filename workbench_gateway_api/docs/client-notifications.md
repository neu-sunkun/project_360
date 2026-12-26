# Client notifications: durable delivery and live bell updates

2026-10-23 creator results: new private POST /api/notifications/internal/case-results
reuses X-Workflow-Service-Key and EXECUTION_RECOVERY_GATEWAY_KEY_FILE trust.
Body: stable eventId UUID, positive caseId string, bounded caseNumber, persisted
canonical creatorId and APPROVED/REJECTED/COMPLETED/CANCELLED status. Validate
Entra tenant/current configuration or supported Keycloak identity. Unsupported
owners fail closed. Fixed case-result text/link goes through existing shared
batch receipts under case-result:<UUID>; Clear all retains deduplication. No
browser recipient selection, arbitrary text/link, email or shared-service change.
Source Case API owns transactional capture/ordered retries (V9/ADR-023). Release
this gateway first, retaining approved helper guards and overlays; no new schema,
configuration, network host, credential, timer or platform service is required.

2026-10-22: bell summaries are fetched on initial connection, inbox events,
successful shared feed reconnection and explicit requests. The former 2-second
summary loop is removed. The browser SSE heartbeat is 20 seconds and performs only
session/token checks plus a comment frame, with no summary read/idle touch. Initial
read/subscription races and signals during in-flight reads remain coalesced and
recoverable. Reconnection resyncs connected owners; see [current stream contract](inbox-rabbitmq.md).

Local Workflow/Cases rollout (2026-10-22): the explicitly selected CLI argument
`--workflow-cases-only` runs the common inbox/export gate and defers only the CARS
PDPA permission check. No arguments retain the full gate; unknown arguments fail
before any database access. `scripts/deploy-local.ps1 -WorkflowCasesOnly` requires
`-InboxRabbit`; PIF backup/cutover guards remain. This does not prepare PDPA or
claim its features are available. No PDPA schema/data/code was changed.

Client notifications use the existing personal Workbench inbox and authenticated
SSE connection. The default uses direct local intake. Optional [RabbitMQ transport](inbox-rabbitmq.md)
adds a durable broker outbox before inbox intake; the browser continues using SSE.

```text
PDPA consent + audit + CARS outbox (one transaction)
                         |
                 bounded retry dispatcher
                         |
Export completion / full PDPA download -> persistent export-job delivery flag
                         |
           shared inbox + client receipt (one transaction)
                         |
            recipient-scoped change signal -> SSE -> bell
```

## What changed

- Create, update and delete each capture one `cars.pdpa_notification_outbox`
  intent in the **same PDPA transaction** as consent and audit changes. Failed
  writes create no intent; failed intent capture rolls the whole operation back.
  Gold and centralised-address data remain read-only.
- `PdpaNotificationOutbox` wakes after commit, leases up to 20 pending intents
  per pass, and retries failures with bounded backoff. Expired leases recover
  after a worker restart. A failed inbox connection does not discard a consent
  confirmation or undo an already committed operation.
- Master Search keeps its existing persisted completion flag. A full PDPA report
  transfer now sets a persistent download flag on its export job. HEAD requests,
  partial transfers and repeated downloads do not enqueue another confirmation.
  Delivery retries run independently of long-running CSV generation.
- `Notifications.receiveClient()` validates the server-owned envelope and saves
  the receipt and inbox row atomically. `workbench_client_notification_receipts`
  survives **Clear all**, so an acknowledgement failure cannot recreate a
  dismissed notification. Existing alerts are not deleted or migrated.
- Inbox commits wake that recipient's connected streams immediately on the
  serving API instance. Each stream rechecks its session and reloads only its
  authenticated owner's inbox. No notification content is broadcast to another
  user. The 20-second heartbeat checks session health without a summary query;
  successful private feed reconnections reconcile connected owners. Direct SQL
  writes bypass events and require explicit refresh or reconnection. This is
  near-real-time delivery, not a guaranteed latency SLA.
- The shell already uses SSE for all sources, not a 30-second notification poll.
  Its reconnect backoff can reach 30 seconds **after connection failures**.
  Export progress polling remains separate and unchanged. Read-on-view,
  highlights until close, safe links, paging and clear confirmation are retained.
- The old client `bestEffort()` / `pdpaChanged()` fire-and-forget publication path
  is removed. The shared inbox/controller remains: Cases, Delegation, Workflow
  watches and the bell depend on it. Remote service publishers retain their
  existing authenticated HTTP endpoints; co-located client producers do not
  make a redundant HTTP call back into the same API process.

## Database gate and local release

Apply the CARS outbox SQL **before** releasing the new producer. A database
administrator creates the table; do not grant schema CREATE or any gold writes
to the application role. For this local Docker database:

```powershell
# From workbench_backend; changes only the new CARS notification outbox.
Get-Content -Raw .\src\main\resources\sql\pdpa-notification-outbox.sql |
  docker exec -i workbench_appshell-search-db-1 psql -v ON_ERROR_STOP=1 -U workbench -d pdpa
docker exec workbench_appshell-search-db-1 psql -v ON_ERROR_STOP=1 -U workbench -d pdpa -c "GRANT SELECT, INSERT, UPDATE ON cars.pdpa_notification_outbox TO workbench_pdpa_writer"
docker compose -p workbench_backend build api
docker compose -p workbench_backend run --rm --no-deps --entrypoint java api '-Dloader.main=com.workbench.tools.MigrateClientNotifications' -cp /app/backend.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose -p workbench_backend up -d --no-build --no-deps --wait api
```

The migration command adds only inbox receipts and the export download timestamp,
then verifies the runtime PDPA role's SELECT/INSERT/UPDATE privileges. The guarded
API deployment helper runs this gate before replacing a container; existing
operator/LAN overrides and independent stack ownership still apply. Production
must use its own reviewed database migration credentials and deployment settings.

All migrations are additive/idempotent. An old API image remains compatible with
the added tables/column; leave pending intents intact during rollback and resume
dispatch with the new API afterwards. Do not drop the shared inbox or its receipts.
Outbox/receipt retention is not automated; plan an explicit retention policy
separately rather than deleting audit data or retry tombstones.

## Validation

- `NotificationSignalsTest`: owner isolation, immediate SSE wake-up before the
  periodic fallback, session revocation and subscription cleanup.
- `ClientNotificationsPostgresTest`: rollback, retry, source lease recovery,
  inbox/receipt atomicity, user isolation and no resurrection after Clear all.
- `PdpaPostgresTest`: existing family/audit rules plus intent capture/rollback.
- `ExportNotificationPostgresTest`: completed exports and report transfer rules,
  persisted retries, deduplication and unchanged CSV expiry/cancellation.
- Shell `NavBar.notifications.test.tsx`: all five current client confirmation
  types arrive via SSE, keep their links and preserve view/highlight behaviour.

Database tests write only generated disposable fixtures. Live checks must not
create/edit/delete a real consent or impersonate a signed-in user.
