# Shared Services
Each notification service keeps its own documentation beside its source.

| Service | Folder | Purpose | Facts |
|---|---|---|---|
| Notification Service | `../notification_email_service/` | Templated email to addresses and recipient groups, over RabbitMQ or HTTP | [../notification_email_service/docs/project.md](../../notification_email_service/docs/project.md) |
| Inbox Notification Service | `../notification_inbox_service/` | RabbitMQ notifications, durable inbox and private HTTP/change-feed APIs | [../notification_inbox_service/docs/project.md](../../notification_inbox_service/docs/project.md) |


## Layout
`AGENTS.md`, `docs/` and `.standards-*` are org-managed, synced and git-ignored: one copy for every service.
The two notification services live directly under `services/`. `notifications/pom.xml` aggregates both builds without becoming their parent or creating
cross-service dependencies. Both services use Spring Boot 4.1.2 and Java 21.
Each service folder holds its own `src/`, `pom.xml`, `Dockerfile`, `docker-compose.yml`, `deployment/`,
`contracts/` (the messages it accepts) and `docs/project.md`, with its own image, database schema and version
tag (`notification-v0.2.0`): no shared parent POM, no shared table ownership, no cross-service imports.

## Data access
SQL lives only in `*Repository` classes annotated `@Repository`, beside the service that uses them in its feature
package (`recipient/RecipientGroupRepository`). Repositories hold queries and row mapping on `JdbcClient` with
named parameters; services own transactions, validation, status rules, errors and audit, and never import
`org.springframework.jdbc`, `java.sql` or `javax.sql`. Each service enforces this with a `DataAccessBoundaryTest`
(see `../notification_email_service/`); copy it into a new service.

## Documentation

Markdown here is read by everyone with repository access and is sent to the model provider in every agent
session, so it holds nothing you would not put in code: no credentials beyond the local-only values already in
`docker-compose.yml`, no internal hostnames the code does not already reveal, no client data, and no real
records. Examples use `example.com` and invented names. Secret scanning in CI covers `.md` files like source.

## Adding a service
Beyond [onboarding-checklist.md](onboarding-checklist.md), which assumes one service per repository:

- [ ] Create `<service>/` (notification channels go under `notifications/`), and **add a row to the table above** linking to its `docs/project.md`.
- [ ] Write `<service>/docs/project.md` and `README.md`; keep repo-wide rules here, not copied there.
- [ ] Put accepted messages in `<service>/contracts/`, named by the conventions below.
- [ ] Register any new producer below and in the consuming service's list, and add its RabbitMQ user and
      permissions to the local broker definitions.
- [ ] Give it its own schema, image and `<service>-vX.Y.Z` tag, a path-filtered CI job, and a `CODEOWNERS` entry.

## Messaging conventions
Reference: [notification.send.v1](../../notification_email_service/contracts/notification.send.v1.md).

All services share one broker, one vhost per environment. Isolation comes from naming and permissions, not from
separate brokers: a service owns the exchange and queues carrying its name, consumes only its own queues, and
reaches another service only through that service's exchange. Never consume another service's queue.

| What | Format | Example |
|---|---|---|
| Command / event name | `<service>.<verb>.v<N>` / `<service>.<noun>-<past tense>.v<N>` | `notification.send.v1`, `notification.delivery-failed.v1` |
| Exchange | `<service>`: direct, durable, declared by its owner | `notification` |
| Command queue and routing key | the command name | `notification.send.v1` |
| Event queue | `<consumer>.<event name>`, one per consumer | `workflow.notification.delivery-failed.v1` |
| Dead letters | exchange `<service>.dlx`, queue `<queue>.dlq` | `notification.send.v1.dlq` |
| Contract file | `<service>/contracts/<message name>.schema.json` | `../notification_email_service/contracts/notification.send.v1.schema.json` |
| Idempotency key | `<producer key>:<business id>[:<qualifier>]`, sent with `correlation.source` | `pif:ORD-123:client:1` |
| Template and group keys | `<owner>.<name>` | `pif.client-order-notice` |

- A breaking change is a new version with its own queue; the old one runs until every producer has moved.
- One command queue per message version, shared by all producers. The owning service declares its own exchanges
  and queues; an event consumer declares only its own queue.
- Bodies are UTF-8 JSON, `content_type=application/json`, persistent, `message_id` = the idempotency key.
- Each service connects as its own RabbitMQ user, which may only write to the exchanges it publishes to
  (configure `^$`, read `^$`) and holds no management tag outside local development. Producers set `user_id` to
  that user: the broker rejects a mismatch, and consumers accept only registered users whose messages carry that
  user's producer key.

| Producer key | RabbitMQ user | Service |
|---|---|---|
| `pif` | `pif-service` | workbench `pif-service` (HTTP today; user reserved) |
| `workflow` | `workflow-service` | `flowable-engine` Workflow Service |

## Local development and environments

`notifications/local-infra/docker-compose.yml` now owns the local inbox broker, preserving its existing volume,
node name and loopback AMQP/management ports 5673/15673. `../notification_inbox_service/docker-compose.yml` owns the inbox API
on 8083. At the user's explicit request its database connection stays on the original
`search-db/workbench/public`; a restricted login and exclusive inbox-table ownership preserve the
service boundary within that shared physical source. The email service's original self-contained stack
is unchanged; consolidating that unused local broker is a separate deployment task. The legacy
`workbench-inbox.notify.v1` topology is retained for compatibility; see the inbox ADR and contract.
