# Shared inbox service facts

Folder/image/version: `services/notification_inbox_service/`, `workbench-shared-inbox`, `inbox-v1.0.0`. Spring Boot 4.1.2, Java 21.
No parent POM or code imports from backend/frontend/email services. SQL is in `InboxRepository` using
JdbcClient named parameters; `InboxService` owns validation. PostgreSQL transactional revision triggers
and a dedicated listener distribute committed invalidations to every inbox instance.

**2026-11-18:** The [multi-pod runbook](runbooks/multi-pod-inbox.md) supersedes older single-process
delivery, reconciliation and datasource notes below. The active local source is search-db/sharedservices/public
after the storage split; this release preserves it. Database triggers persist revisions and notify
all inbox instances. Dedicated listeners forward signals to local SSE; gateways check revision batches
for active owners every 15 seconds plus jitter. New protected endpoint: `POST /api/v1/inbox/revisions`
with 1–200 owner keys. Apply V3 using the existing database owner before rollout. `/ready` now also
requires that migration and an active PostgreSQL listener.

## Draft publication alerts, 2026-11-24

The Gateway calls `POST /api/v1/inbox/workflow-submission` with an event ID, kind, definition ID,
definition name, revision, creation time and 1–500 recipient keys. The response is the number of
new rows. Submission receipts deduplicate by source, event type, event ID and recipient, including
after Clear all. The inbox stores the event creation time and validates recipient keys with the
same owner-key format used by reads. Generic broker notifications cannot create these event types.

Summary, list, Mark as read, Mark all as read and Clear all use the Gateway's current
`publishWorkflows` and `publishDecisions` flags for the corresponding submission types. Workflow
review alerts use `review` for the same operations. Omitted flags default to false. Definition
names are trimmed and checked for control and format characters. Alert titles are clipped to 120
Unicode code points.

## Ownership and API

Private HTTP base `/api/v1/inbox`. Every call requires `X-Inbox-Key` from `INBOX_GATEWAY_KEY_FILE`.
The trusted gateway derives `owner`, `review`, `publishWorkflows` and `publishDecisions` from verified users and current application roles;
browser-supplied identities, roles and keys are never forwarded. Internal callers are privileged;
restrict the port to trusted services and loopback locally, and use TLS/private networking in cloud.

| Endpoint | Body / behavior |
|---|---|
| POST `/summary` | `{owner,review,publishWorkflows,publishDecisions}`; unread count and eight-item snapshot |
| POST `/revisions` | `{owners:[...]}`; 1–200 keys, private revision lookup for gateway recovery |
| POST `/list` | `{owner,review,publishWorkflows,publishDecisions,limit,offset}`; limit 1–50, stable creation/ID paging |
| POST `/mark` | `{owner,review,publishWorkflows,publishDecisions,id}`; only that owner's authorized notification |
| POST `/mark-all` | `{owner,review,publishWorkflows,publishDecisions}`; returns count of visible rows marked read |
| POST `/clear` | `{owner,review,publishWorkflows,publishDecisions}`; removes visible rows, retains every deduplication receipt |
| POST `/publish` | Generic validated notification with registered source and module-bounded path |
| POST `/client` | Existing supported Master Search/PDPA event envelope |
| POST `/batch` | `{items}` of validated normalized Case/delegation events, maximum 100 |
| POST `/watch-get`, `/watch-set` | `{owner,review,workflowId,watching?}`; Workflow access required |
| POST `/workflow-event` | Original workflow-review event; recipient subscriptions resolved here |
| GET `/changes` | Protected service SSE; only `inbox-changed` owner-key invalidations and heartbeats |

Change-feed invalidations follow the inbox transaction's commit. Gateway rechecks its own sessions
and reloads only each verified user's summary. Missed/other-replica invalidations recover via the
gateway revision checks every 15 seconds plus jitter; the change feed has no notification content or historical replay.
Streams close before graceful HTTP shutdown. The backend does not need a notification queue consumer.

## Data and transport

The datasource is the original **search-db / workbench / public**, explicitly required by the user.
Inside Docker the JDBC URL is `jdbc:postgresql://search-db:5432/workbench`; host access uses the
existing mapped port 5435. This service owns `workbench_notifications`,
`workbench_client_notification_receipts`, `workbench_case_notification_receipts`,
`workbench_workflow_watches` and `workbench_workflow_review_receipts`. Unique receipt keys and IDs
preserve duplicate suppression after Clear all. Runtime uses restricted login `workbench_inbox_service`;
the gateway accesses other Workbench data and its producer outbox, and delegates all inbox operations.
Physical database/schema reuse is a user-required exception to the repository's default own-schema rule.
The gateway's CARS/export/inbox producer outboxes remain with the business writes that own them.
Their acknowledgement means a durable intent or broker confirmation, not that a user has read it.

This service declares and consumes only the retained `workbench-inbox` exchange/queues. Gateway and
Workflow broker users are publish-only, with no management tag or configure/read permission.
`INBOX_RABBITMQ_USERNAME` identifies the consumer; `INBOX_GATEWAY_BROKER_USER` identifies gateway
client events, and `INBOX_RABBITMQ_WORKFLOW_USER` identifies Workflow events. Never trust replay headers
or a payload field as publisher authority. Three bounded attempts precede broker DLQ parking.
In EKS dev the consumer runs on the notification release's broker, which recreates `inbox-service` and its
`workbench-inbox` grants at every start from this release's `shared-inbox-credentials` `broker.password`
(`rabbitmq.extraUsers` in `../../notification_email_service/deployment/dev.yaml`). The gateway and Workflow inbox publishers are not
provisioned there yet: dev's gateway delivers over HTTP, and Workflow's live channel needs the reviewed grant
union in flowable-engine's `contracts/messaging/broker-access.md` first.
Database failures roll back receipts and inbox rows together. No application DLQ replay UI is added.

For another module, register its source/path in `INBOX_SOURCE_ROUTES_FILE` (or `INBOX_SOURCE_ROUTES`),
add a publish-only broker account and map its username to the source in `INBOX_MODULE_PRODUCERS` JSON.
It can publish `kind=notification` only for that source. It cannot emit client/Workflow events for
another publisher. Gateway may publish generic notifications for its registered modules.

## Local infrastructure

`services/shared_services/notifications/local-infra/docker-compose.yml` from the repository root owns the broker. Existing broker
passwords, node name, data volume and console port are preserved during migration. The service
Compose file owns only the notification API, uses the existing external Workbench network and mounts
private credentials from `services/notification_inbox_service/.local/`. No source, credential or mounted database is imported by
the backend build. Existing search-db storage and credentials for other modules remain unchanged.
Host and Compose timezones do not change persisted UTC instants.

Tests use synthetic isolated PostgreSQL/RabbitMQ fixtures selected by `INBOX_TEST_DATABASE_URL` and
`INBOX_TEST_RABBITMQ_PORT`. Default test credentials are fixture-only. Never use a shared broker:
integration fixtures reset their own schema and fixed test queues. The backend has independent
regression tests for the remote facade, sessions/RBAC, producer outbox and browser SSE.

## Local verification, 2026-10-21

Java 21 verification: 10 shared-service tests passed; backend regression suite had 65 passes and
two environment-dependent skips. Real isolated PostgreSQL/RabbitMQ tests covered intake, rollback,
DLQ recovery, read/clear deduplication, source-scoped reuse, private API authorization, subscriptions
and owner-only change-feed signals. The original datasource was confirmed from the backend's actual
configuration before reconnecting. Current/original hashes matched for all five tables; 13 inbox
rows and four client receipts were preserved. Runtime uses search-db/workbench/public with its
restricted service login; the temporary alternate database is stopped, not a runtime dependency.
Live checks confirmed `/ready`, gateway health, protected inbox reads, unauthenticated rejection,
shell/Cases assets, one shared-service consumer and empty pending/DLQ queues. Interactive Entra
sign-in and cloud rollout were not performed by this verification.

## Notifications layout and Spring Boot 4 verification, 2026-10-21

The relocated notification sources passed one Java 21 reactor `clean verify`: 41 email tests and
10 in-app tests, with no failures or skips. Real isolated PostgreSQL/RabbitMQ fixtures covered broker
intake, private HTTP/change-feed access, read/clear deduplication, subscriptions, transactional rollback
and DLQ recovery. The failure fixture also confirmed exactly three intake attempts under Spring AMQP 4.
Both Docker images built from their new module contexts. All 78 tracked email files were accounted
for after relocation; email Java/resources/tests were unchanged.

The active inbox and broker were recreated with the same Compose project names and the new bind-mount
paths. Inbox started on Spring Boot 4.0.2 and passed readiness, authenticated synthetic-owner reads,
missing-key rejection and private SSE heartbeat checks. Broker status showed one consumer and no
pending or dead-letter messages. Before/after read-only fingerprints matched for all five original
inbox tables, including notification IDs, read state and receipts; no database provisioning was rerun.

Gateway liveness and shell/Cases assets passed. Its aggregate `/ready` reports unavailable external
Workflow, Case, email, Finance and HR upstreams; these independently configured stacks were not changed
or started by this work. Interactive browser sign-in and cloud deployment were not performed.
