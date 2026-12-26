# Inbox Notification Service

Reusable in-app notifications. This independently built service owns RabbitMQ consumption,
notification persistence, deduplication receipts, read/clear operations and workflow subscriptions.
The Workbench backend is a producer and authenticated browser gateway; it serves SSE and calls this
service through its private HTTP API. Producers retain their own transactional outboxes.

```text
Module transaction/outbox -> RabbitMQ -> shared Inbox Service -> its PostgreSQL inbox
                                      -> private change feed -> gateway -> authenticated browser SSE
Browser read/clear -> gateway verifies user/session -> shared Inbox API
```

Email templates/SMTP remain in the sibling [email service](../notification_email_service/README.md). Existing queue names
and message identities are preserved. Inbox tables have one runtime owner, this service; there are
no sibling-source imports. Both channels use Spring Boot 4.1.2/Java 21.

Local endpoint: `http://localhost:8083`. `/health` is liveness; `/ready` checks inbox database access and
an active RabbitMQ consumer and PostgreSQL change listener. All `/api/v1/inbox/*` endpoints require the server-only `X-Inbox-Key`.
Never put that credential in an MFE, browser request or tracked environment file.

Build using Java 21 and Maven: `mvn -B -ntp verify`, then `docker compose build inbox`.
The Dockerfile copies the verified jar and runs as a non-root user. Preserve the CURRENT deployed
datasource and overrides: the active local storage-split runtime uses **search-db / sharedservices / public**
and the existing `workbench_inbox_service` login. This enhancement changes no URL or credential.
Older Compose defaults/initializers describe historical Workbench storage; retain the active overrides.
Apply only the additive owner-run V3 revision gate on the current source before deploying the multi-pod
image. Runtime never performs migrations.

Multiple inbox pods exchange owner-only signals through PostgreSQL LISTEN/NOTIFY. Persisted revisions
and bounded gateway checks recover missed signals without continuously polling full inbox summaries.
See the [multi-pod design, rollout, rollback and capacity runbook](docs/runbooks/multi-pod-inbox.md).

See [service facts and API](docs/project.md), [migration decision](docs/decisions/ADR-001-shared-inbox.md),
[cutover runbook](docs/runbooks/local-cutover.md) and [message contract](contracts/workbench-inbox.notify.v1.md).
