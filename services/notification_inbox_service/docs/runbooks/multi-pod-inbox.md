# Multi-pod inbox: PostgreSQL revisions and LISTEN/NOTIFY

## Ownership and transport

Notification bodies, receipts, watches and client intake remain in the existing inbox database.
The active local datasource was verified as `jdbc:postgresql://search-db:5432/sharedservices`, schema
`public`, login `workbench_inbox_service`. This enhancement changes no URL, password, schema,
broker, queue, producer contract or gateway credential. Retain existing deployment overrides;
older Workbench defaults are historical.

Owner-run `V3__inbox_revisions.sql` adds `public.workbench_inbox_owner_state(owner_key,revision,updated_at)`.
Statement-level INSERT/UPDATE/DELETE triggers on `workbench_notifications` bump affected owners'
revisions and send small owner/revision signals on `workbench_inbox_changed`. Everything commits
or rolls back together. No-op updates and suppressed duplicate inserts generate no revisions.
Clear retains revision rows and existing deduplication receipts. Case/delegation batches use one
set-based, receipt-atomic statement and bump each affected owner once per batch.

Each inbox pod has one dedicated PostgreSQL session derived from the already configured Hikari
URL, username, password and driver properties. It does not reserve an application-pool slot.
LISTEN needs session semantics: direct PostgreSQL or a session-compatible proxy, never PgBouncer
transaction pooling for this connection. No alternative database URL setting is introduced.

LISTEN commits before existing private feeds are closed for reconnection/resync. Signals reach every
listening inbox pod, which forwards them to its own private SSE clients. Listener loss is retried;
successful reconnection closes old feeds so gateways reconcile their connected owners. `/ready`
requires database access, the V3 table/triggers, an active command consumer and a responsive listener.
Serving startup never performs DDL; `/health` remains process liveness.

Private SSE keeps its existing `inbox-changed` owner-only shape. Per-connection delivery workers
coalesce repeated owners, retain at most 256 pending owners, and close overflowing feeds for resync.
A blocked gateway cannot block the database listener or other gateways. At most one virtual task
runs per feed; the existing 100-feed admission limit remains per pod. Signals contain no notification
body and confer no authority. Existing gateway session, role and recipient checks remain in place.

## Persisted recovery

Protected `POST /api/v1/inbox/revisions` accepts `{"owners":["fixture:alice"]}` (1–200 keys) and returns
`{"revisions":{"fixture:alice":7}}`; an absent state row returns zero. It requires the existing
`X-Inbox-Key` and is not exposed as a browser API.

Each gateway checks unique connected owners in batches of 200 every 15 seconds plus up to 20% jitter.
`INBOX_REVISION_CHECK_INTERVAL_MS` permits 1000–300000 ms; Helm exposes `sharedInbox.revisionCheckIntervalMs`.
Checks never overlap and do no work for disconnected owners. Changed revisions invoke the existing
authorised summary refresh. First observations also refresh to cover gaps after initial registration.
Unchanged revisions cause no summary reads; failed/malformed batches do not advance their checkpoint.
Successful feed connections and initial browser reads still reconcile immediately. Recovery restores
current state, including read/clear changes, rather than replaying every historical intermediate event.

## Ordered rollout and rollback

1. Verify the CURRENT deployed inbox URL/database/login. Retain credentials, deployment overlays,
   rollback images and notification/receipt fingerprints. Do not restore an old Workbench source.
2. Install V3 using the existing database owner before replacing applications. Locally, from `in-app/`:

   ```powershell
   ./deployment/apply-inbox-revisions.ps1 -DatabaseContainer workbench_appshell-search-db-1 -Database sharedservices -DatabaseOwner workbench
   ```

   The helper has no legacy defaults, creates no login and rotates no password. SQL must run in one
   transaction (`psql -1 -v ON_ERROR_STOP=1`), taking a short notification-table lock with a five-second
   lock timeout. It backfills only the new table and is safe to rerun without resetting revisions.
   Runtime receives SELECT on the state table; owner-controlled trigger functions pin their search
   path and cannot be called directly by runtime. Existing messages/receipts are never rewritten.
3. Deploy the tested inbox image, then the gateway recovery image, retaining existing settings/mounts.
   Old writers already participate through the database triggers. Check readiness, the listener session,
   protected reads and private SSE. The existing feed format remains compatible during the transition.
4. After multi-instance verification, set inbox Helm `replicas` to the required positive count.
   Rolling updates use `maxUnavailable: 0`, `maxSurge: 1`; budget surge connections too. The checked-in
   default stays one so an application release does not silently expand existing capacity.
5. Roll back to one inbox replica before restoring older application images/configuration. Leave the
   additive table/triggers installed; preserve all notifications, receipts and broker/database volumes.

Cloud owner execution and deployment remain operator-owned; chart preparation is not an EKS rollout.

## Capacity and verification

Budget the existing five-connection pool plus one listener per inbox pod, including surge. Each write
adds a revision upsert per affected owner. Same-owner writers serialize on that small row; the state
table retains one row per owner, including empty inboxes, instead of a growing event history.
Broadcast traffic grows with inbox replicas. Recovery load grows with connected owners divided by
batch size and interval, without scanning message history or creating a timer per browser tab.

Monitor commit-to-browser latency, revision latency/failures, database connections/lock waits,
listener readiness/reconnects and `pg_notification_queue_usage()`. Keep listener sessions out of long
transactions and tune intervals/replicas against measured workload. Database outages still delay
reads, writes and recovery; no fallback to legacy storage exists.

Java 21 tests run two independent HTTP applications, pools and LISTEN sessions on one disposable
PostgreSQL database and RabbitMQ broker. They cover cross-pod broker/HTTP changes, read/clear,
dedup/no-op behavior, rollback, automatic listener reconnect after database-session termination,
restricted privileges, migration reruns, 100-item batch coalescing and concurrent writes. Slow-client
tests verify isolation/bounds. Gateway tests cover batches, gaps/failures, disconnected-user cleanup,
malformed responses, no overlap and existing session/permission/SSE behavior.

References: [PostgreSQL NOTIFY](https://www.postgresql.org/docs/current/sql-notify.html),
[LISTEN ordering](https://www.postgresql.org/docs/current/sql-listen.html),
[PgBouncer compatibility](https://www.pgbouncer.org/features.html).

## Local release evidence, 2026-11-18

22 inbox tests and 135 gateway tests passed, with no failures or remaining skips. The previously
optional Case-result/shared-inbox and cross-gateway Redis-session checks ran against isolated fixtures.
An additional smoke test ran two separate Docker application processes on a fresh disposable database
and broker: the same broker command reached both feeds, read/clear changes crossed processes, revisions
remained correct, and both competing command consumers were active. All fixture containers were removed.
Both Helm suites passed. Local inbox/gateway images were updated on their retained runtime bases;
the API jar differs from the prior live jar only in `Notifications` and the new revision reconciler.
Every other API class/resource/dependency entry is byte-identical. Email, frontend and domain service
source/images were not modified by this enhancement.

All local environment values, mount sources/permissions and runtime users matched before/after.
Fingerprints matched for all six original inbox/receipt/watch/outbox tables. The live LISTEN session
uses the same sharedservices database/login; the notification queue has one healthy consumer and no
pending/dead-letter messages. Protected summary/revision reads, missing-key rejection, private SSE,
gateway liveness/browser auth guard and shell/Cases/CDB assets passed read-only live probes.
The local replica count stays one; two independent application instances were verified in disposable
integration tests and the Helm replica restriction is removed. EKS rollout, interactive Entra acceptance
and a production-volume capacity benchmark were not performed.
