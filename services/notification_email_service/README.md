# Notification Service

Published template versions are immutable. Personal authoring creates one active
draft per editor and template; another editor has an independent draft. Opening
Edit resumes the owner's active draft or starts from the latest publication.
Saving a draft does not change delivery's published template. Independent
publication appends a version and keeps earlier versions unchanged. Apply
`V9__immutable_published_templates.sql` through the existing migration gate to
enforce the published rows' UPDATE/DELETE prohibition in PostgreSQL as well.

## PIF EAM approval request

The existing migration gate applies `V10__pif_eam_approval_request_template.sql`
and publishes `pif.eam-approval-request` version 1. PIF's dev workflow pins that
version and supplies `orderReference` and `approver` (`EAM` or `client`) to render
each request. PIF supplies recipients in the send command. The template asks
either party to approve and requires no action once either party has approved.
Deploy this template through the dev pipeline before publishing the workflow.

## Shared notification storage (2026-11-03)

Email now uses database **sharedservices**, schema **notification**, through its
existing `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` settings. In-app notifications share
the database with separate public tables and a separate restricted login. Gateway
and browser calls continue through the owning service APIs.
See [database creation, restore and cleanup](../database/README.md). Restore existing
email data/history before applying migrations; do not start against empty storage
as a substitute for migration. The original local Postgres volume is retained under
the opt-in `legacy-database` Compose profile. Set the existing database password
explicitly when running local Compose. DEV uses endpoint-only RDS lookup,
without database creation or password rotation.
V6 remains SES delivery tracking; template drafts are V7. Check alternate historical
V6 draft installations before applying this lineage; never blindly repair history.

## Published template metadata for Workflow review

`GET /api/v1/templates/published-page?afterKey=&size=100` returns latest published
summaries in exclusive ASCII-key order, at most100 keys. It excludes saved drafts
and email content. Workflow's existing recovery worker consumes this read API for
Needs review and personal inbox alerts; Notification does not issue callbacks.
Draft saves, published versions, delivery rendering and other catalogue contracts
are unchanged. Release Notification before Workflow's V23/V24 migration/image and DEV
frontend. This projection requires no additional Notification schema, environment
variable, credential, background task or platform resource.

## Save draft and Publish (2026-10-29)

Email Template authoring now supports unfinished, durable drafts and explicit
publication. Drafts are stored separately; existing immutable template versions,
workflow pins, accepted notifications and delivery content remain unchanged.
The normal catalogue and all sending/version resolution remain published-only.
The authoring catalogue uses `GET /api/v1/templates?includeDrafts=true`.

`PUT /api/v1/templates/{key}/draft` accepts content, optional `baseVersion` and
`lockVersion` (0 when creating; use the returned revision thereafter). Blank or
unfinished content is allowed within existing size limits. `GET .../{key}/draft`
reopens it. `POST .../{key}/draft/publish` accepts the current `lockVersion`,
validates required content and Mustache, atomically creates the next immutable
version and removes the draft. Stale saves/publishes return409. Default catalogue
responses retain their original shape; the authoring list adds `hasDraft` and
uses `latestVersion:0` for a draft-only key. Legacy `POST .../{key}/versions`
continues immediate immutable publication. Workflow consumes the published
metadata projection above for dependency review; draft saves never trigger it.

Apply additive V7 before replacing the serving image. Serving Flyway is disabled;
use the built image's non-serving migration entry point with the existing DB
environment and configuration:

```powershell
docker compose run --rm --no-deps --entrypoint java notification '-Dloader.main=com.uobkh.notification.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose up -d --no-deps --no-build notification
```

Use the actual running service's Compose files/overlays and a verified DB backup,
not a fresh default stack. V7 creates only a draft table and revision sequence;
it does not rewrite existing templates. The dev chart adds a gated migration Job
using the existing image. Both pods connect as the prefixed `notification_email_role` IAM login.
The migration runs as the schema owner. The serving pool switches to the prefixed `notification` role.
The callback in `afterMigrate.sql` grants the configured runtime role schema USAGE,
table SELECT/INSERT/UPDATE/DELETE and sequence USAGE/SELECT after every migration,
including when no versions are pending. A missing configured runtime role fails the gate.
Permit the Job's
`app.kubernetes.io/name=notification-migrate` label in any operator-managed DB
egress policy before cloud release. No cloud rollout is implied. Rollback keeps
V7 and all drafts; the previous image can still read/send published versions.

## RabbitMQ DLQ application feature retired (2026-10-13)

The user requires native Flowable recovery only. Notification Service no longer
captures broker DLQ entries into application tables or exposes /api/v1/dead-letters
metadata, previews, history or replay. The unused DLQ classes and UI-facing
contracts are removed. Broker exchanges/queues and bounded rejection routing remain
unchanged so rejected commands are not discarded or reconfigured destructively.

Email intake, templates, recipient groups, durable deliveries, SMTP retries,
idempotency and the bounded /notifications/outcomes contract remain. Additive V5
stores only validated producer-owned intake status and canonical request hash;
it replaces DLQ capture as the source of new intake-failure projection, without
storing message bodies or consuming the broker queue. Historical V2-V4 records and
migration checksums remain intact. Outcome reads retain historical failures and
recognize successful matching intake/delivery without modifying archived records.
Conflicting reuse of an accepted ID cannot poison its actual delivery result.

Generic /deliveries/{id}/retry retains supervisor-plus-server-key protection via
NotificationRecoveryAuthorization and X-Notification-Recovery-Key. Use
NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE; the legacy key-file environment name remains
an alias. Existing local key files are retained. Run mvn -B -ntp clean verify with
real PostgreSQL/RabbitMQ Testcontainers, build the jar-copying Notification image,
apply V5 in a separate gated migration step, then replace notification only with
docker compose up -d --no-deps --no-build notification. Preserve database, RabbitMQ,
SMTP and all unrelated services. No drop/truncate/history rewrite is part of this
release. Old DLQ descriptions below are historical and superseded.

Deploy the Gateway change from `workbench_gateway_api` branch
`task/notification-route-access` before or with this Notification release. It
attaches `X-Notification-Recovery-Key` to `GET /api/v1/deliveries`. Until that
Gateway change is deployed, the delivery list returns HTTP 403 through Workbench.


Reusable email service: producers ask it to send a versioned template to explicit addresses and recipient groups
over RabbitMQ or HTTP, and it renders, delivers with retry and keeps a send log.
[docs/project.md](docs/project.md) describes how it works, its contracts, data model and environments.

## Prerequisites
- JDK 21 and Maven (no wrapper in this repository)
- Docker, for the local stack and for the Testcontainers integration tests

## Quick start

The image only copies the jar, it never compiles ([docs/platform/container-image.md](../../docs/platform/container-image.md)):

```powershell
mvn -B -ntp verify
powershell -File deployment/initialize-notification-recovery.ps1
docker compose up -d postgres rabbitmq mailpit
docker compose build notification
docker compose run --rm --no-deps --entrypoint java notification '-Dloader.main=com.uobkh.notification.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose up -d --no-deps --no-build notification
```

| Local endpoint | URL |
|---|---|
| API and Swagger | http://localhost:8082, http://localhost:8082/swagger-ui.html |
| Mailpit (every sent email lands here) | http://localhost:8025 |
| RabbitMQ console (`admin` / `admin_local_only`) | http://localhost:15672 |

Then create a template and group, and send (PowerShell). The recipient-group PUT
requires a verified Workbench email-template editor. Set `$authoringHeaders` to a
PowerShell hashtable containing `Authorization` with the user's bearer token and
`X-Session-Id` with the matching active Workbench session. Notification verifies
both through its configured Gateway and records the verified editor in the audit.

```powershell
$api = "http://localhost:8082/api/v1"
Invoke-RestMethod -Method Post "$api/templates/pif.client-trade-notice/versions" -ContentType application/json -Body (@{
  description = "PIF client trade notification"
  subject     = "Trade notification - {{instrument}}"
  textBody    = "Dear {{recipient.name}},`n`nA {{orderType}} order for {{quantity}} {{instrument}} is being prepared for {{tradeDate}}.`nReference: {{caseNumber}}"
} | ConvertTo-Json)

Invoke-RestMethod -Method Put "$api/recipient-groups/pif.trade-ops" -Headers $authoringHeaders -ContentType application/json -Body (@{
  description = "Trade operations desk"
  members     = @(@{ email = "trade-ops@example.com"; name = "Trade Ops" })
} | ConvertTo-Json)

Invoke-RestMethod -Method Post "$api/notifications" -ContentType application/json -Body (@{
  notificationId = "pif:demo-1"
  template       = @{ key = "pif.client-trade-notice" }
  recipients     = @{ to = @(@{ email = "client@example.com"; name = "Acme Corp" }); groups = @("pif.trade-ops") }
  data           = @{ instrument = "AAPL"; orderType = "buy"; quantity = 1000; tradeDate = "2026-09-25"; caseNumber = "PIF-202609-0000001" }
  correlation    = @{ source = "pif"; caseNumber = "PIF-202609-0000001" }
} | ConvertTo-Json -Depth 5)
```

The emails appear in Mailpit at http://localhost:8025.

### Publishing to RabbitMQ locally

The local broker loads [`rabbitmq/definitions.json`](rabbitmq/definitions.json): one user per service with
production-like permissions, and no `guest`.

| User | Password | Can |
|---|---|---|
| `admin` | `admin_local_only` | Everything; use it for the console at http://localhost:15672 |
| `notification-service` | `notification_local_only` | This service's own exchanges and queues |
| `pif-service`, `workflow-service` | `pif_local_only`, `workflow_local_only` | Publish to the `notification` exchange only |

Producer users have the `management` tag locally so tests can publish through the HTTP API; production producers
don't. Publish as a producer and set `user_id` to that same user, for example from Postman:
`POST http://localhost:15672/api/exchanges/%2F/notification/publish` with Basic Auth `pif-service` /
`pif_local_only` and the body

```json
{
  "routing_key": "notification.send.v1",
  "payload_encoding": "string",
  "properties": { "content_type": "application/json", "delivery_mode": 2, "user_id": "pif-service" },
  "payload": "{\"notificationId\":\"pif:PM-1:client:1\",\"template\":{\"key\":\"pif.client-trade-notice\"},\"recipients\":{\"to\":[{\"email\":\"client@example.com\"}]},\"data\":{\"instrument\":\"AAPL\",\"orderType\":\"buy\",\"quantity\":1000,\"tradeDate\":\"2026-09-25\",\"caseNumber\":\"PIF-1\"},\"correlation\":{\"source\":\"pif\"}}"
}
```

A missing `user_id` goes to the dead-letter queue as `UNKNOWN_PRODUCER`; a `user_id` other than the logged-in user
is refused by RabbitMQ with `406 PRECONDITION_FAILED`.

### Dev broker users (EKS)

Every user of the dev broker `notification-rabbitmq` must come from definitions loaded at boot. The broker keeps
its data on a persistent volume, so a user added by hand with `rabbitmqctl` survives a restart but not the loss of
that volume, and removing an entry from `rabbitmq.extraUsers` does not delete the user: delete it with
`rabbitmqctl delete_user`. The broker loads every file in
`/etc/rabbitmq/definitions`, which an init container fills on each start:

- `00-base.json`: key `definitions.json` of Secret `notification-dev-credentials` (admin, `notification-service`,
  `pif-service`, `workflow-service`), written by dev-deploy-script. Unchanged by this chart.
- `10-<user>.json`: one per entry in `rabbitmq.extraUsers` ([`deployment/dev.yaml`](deployment/dev.yaml)), with the
  password read from the Secret key the owning service already uses and stored only as a salted hash. Today that is
  `inbox-service` from `shared-inbox-credentials` key `broker.password` (the in-app inbox's consumer).

A missing or blank extra password skips only that user (the init container logs a warning naming it) so the broker
still starts; a user already in the base definitions is left to them. After rotating an extra user's password, restart
the broker: `kubectl -n dev rollout restart deploy/notification-rabbitmq`, which drops in-flight messages. To add
a broker user for another service, add an `extraUsers` entry pointing at that service's Secret; never copy its
password into Git or `notification-dev-credentials`. Check with `bash deployment/test-dev-broker.sh` (helm, and
Docker for a real broker boot with synthetic passwords).

## Common commands

```powershell
mvn -B -ntp verify                       # all tests, then target/notification-service-<version>.jar
mvn -B -ntp test -Dtest=TemplateRendererTest   # one test class
docker compose logs -f notification      # service log, including dead-letter reasons
docker compose down -v                   # stop and delete the local database
```

`NotificationFlowIntegrationTest` uses Testcontainers (PostgreSQL + RabbitMQ) and is skipped when Docker isn't
running. The unit tests need no Docker.

## Links

| What | Where |
|---|---|
| How it works, contracts, message formats, schema, environments, risks | [docs/project.md](docs/project.md) |
| Command contract | [schema](contracts/notification.send.v1.schema.json), and the [publishing and consumption standard](contracts/notification.send.v1.md) |
| Configuration reference | [docs/project.md](docs/project.md#configuration) |
| Org rules and guides | [../../AGENTS.md](../../AGENTS.md), [../../docs/](../../docs/) |

## Notification DLQ module (2026-10-07)

Notification Service now durably parks only actual RabbitMQ DLQ commands before ACK, supports paged metadata/history and protected per-record replay, and distinguishes accepted intake from email delivery. See [contracts, states, security and setup](docs/dead-letters.md) and [ADR-001](docs/decisions/ADR-001-durable-notification-dead-letter-parking.md). V2 is additive; preserve populated volumes and the existing V1 migration. Initialize the private gateway key before Compose startup.

## RabbitMQ DLQ timestamp (2026-10-07)

The list now shows **RabbitMQ DLQ time** (`brokerDeadLetteredAt`) from the first `x-death` entry matching the configured notification send queue, as the only timestamp shown in the main table. **Last captured** (`lastSeenAt`) remains stored for capture history and API compatibility. RabbitMQ orders its death groups by recency, and AMQP 0.9.1 `time` is the first dead-letter time for that queue/reason group; it must not be described as an unconditional latest failure timestamp. See [RabbitMQ 4.1 documentation](https://www.rabbitmq.com/docs/4.1/dlx#dead-lettered-effects-on-messages). The displayed broker time is updated when a new occurrence is captured; retries use the existing exact-command path and do not invent timestamps.

Additive Notification Flyway **V3** stores nullable `broker_dead_lettered_at` on the current record and each captured append-only event. Metadata/detail/history APIs serialize UTC instants and the UI formats them in the viewer's local timezone. Missing/malformed/unrelated headers show **Unavailable**, without substituting the application capture date. Earlier V2 captures discarded their broker headers, so their original timestamps cannot be reconstructed from stored command bodies; they remain NULL. No synthetic backfill, replay or new failure is triggered by this change. Paging, sort order, status and authorization remain unchanged.

## DLQ email details (2026-10-07)

Notification DLQ now places **View email** directly below Retry. It opens a read-only, keyboard-accessible dialog showing recipient-specific subject, plain-text content and an isolated HTML preview. Only **RabbitMQ DLQ time** appears in the list; last_seen_at remains persisted and available through the existing metadata/history API. Missing broker time remains Unavailable.

The selected-record `GET /api/v1/dead-letters/{id}/email` is owned by Notification Service and uses the existing authenticated Workbench Notification proxy. It returns a limited email projection, never the private command, raw data map or CC/BCC. Exact stored delivery content is used only when both notification ID and canonical request hash match. Before intake, the referenced template and current recipients render a clearly labelled preview; a rendering/group failure shows unfilled template content, and a missing template shows captured Workflow legacy inline text when available, otherwise an explanation; invalid commands and unverified producers remain unavailable. There are at most 100 email variants per read, with an explicit limit notice. Explicit template versions stay pinned; an unversioned command uses the currently resolved version, labelled as a preview.

Reading does not accept, publish, replay, send or modify history. Stored accepted content stays authoritative even when newer template versions exist. Email HTML uses an empty iframe sandbox and restrictive CSP, so scripts and remote assets do not load. No migration is required. Rebuild only Notification Service and dead-letters-ui: the new dialog stylesheet is imported only by the DLQ route. Replay authorization and Case/Execution recovery boundaries remain unchanged.

## Notification outcome reads (2026-10-07)

Read-only POST /api/v1/notifications/outcomes accepts notificationIds (at most 100, each nonblank and at most 100 characters), deduplicates IDs and returns status/failed/settled/recoveryAction plus a hashed observation. No private command, email content, addresses or raw SMTP error is returned. Unknown IDs remain unsettled PENDING. Broker-verified producer identity/source/ID prefix bounds DLQ attribution. Captured DLQ and primary SMTP errors (including retry backoff) remain failed until all primary deliveries settle as SENT or explicit policy SUPPRESSED. Accepted intake and queued replay are intermediate, unresolved outcomes. SMTP failures still never create broker DLQ records.

Workflow Service consumes this contract over the existing network boundary to project its own application incidents and Case workflow Error status, preserving engine history and business outcomes. It cannot send or retry through this read API. No Notification migration is required. Workflow owns additive V11 and its polling configuration; see Source docs/notification-outcomes.md and ADR-014. Build/test Notification with mvn -B -ntp verify before targeted Compose deployment. Verified this change: 44 tests passed with real PostgreSQL/RabbitMQ infrastructure and a recording SMTP sender, including private bounded outcome reads, replay settlement and SMTP retry persistence.
## Delivery recovery and history (2026-10-07)

Needs attention (ACTIVE) includes accepted commands until every primary recipient is SENT or policy SUPPRESSED. RESOLVED is now labelled Sent / suppressed; accepted intake, sending, retrying and partial failure are intermediate outcomes. SENT means SMTP acceptance, not confirmed inbox receipt. SMTP failures without an actual broker capture still never create DLQ records.

View delivery details uses GET /api/v1/dead-letters/{id}/deliveries?page=0&size=25 (size 1-100). It shows primary recipient, status, safe error, attempts in the current cycle, next attempt and sent time. Matching requires registered original producer plus exact notification ID and canonical request hash; conflicting IDs cannot expose or retry another command's deliveries. Invalid/unaccepted commands show an explanation. Reads do not send or mutate anything.

POST /api/v1/dead-letters/{id}/deliveries/{deliveryId}/retry returns 204 after atomically requeuing only that FAILED recipient. SENT recipients cannot be retried; SMTP recovery never republishes the AMQP command. Retry resets the attempt budget, retains the previous error until successful delivery and leaves Case/Execution Error unresolved meanwhile. Both this route and the existing /api/v1/deliveries/{deliveryId}/retry require verified Workbench sup identity and the same private server credential as broker replay. Browser-supplied credentials are stripped. Direct unauthenticated SMTP retry is no longer supported.

View retry history reads the existing newest 100 append-only events with actor, time and safe summary. Capture, broker retry, accepted intake and manual recipient retry remain distinct outcomes. Notification Flyway V4 extends the permitted action kinds with DELIVERY_RETRY_REQUESTED; it changes no stored records and preserves the immutability trigger. Requeue and its history event commit in one transaction. Automatic SMTP attempts are represented by current delivery details rather than fabricated history events.

Rebuild only Notification Service, Workbench backend and dead-letters-ui. Workflow/Case status reconciliation is already implemented and needs no service rebuild or schema change for these recovery controls. Preserve databases and infrastructure. See docs/dead-letters.md for the complete contract.
## Primary recipients in the Notification DLQ list (2026-10-07)

The main list now includes Recipients with saved names and email addresses. recipientInfo is additive on list/detail metadata: source COMMAND, DELIVERY or UNAVAILABLE; primary items, total count and requested group keys. Before intake, registered valid captured commands show their deduplicated explicit primary recipients even when a template/group is missing, plus recorded unresolved group keys. Current group membership is never guessed. After exact notification-ID/canonical-hash matching, saved delivery recipients and names are authoritative. A conflicting accepted command cannot substitute its recipients. Malformed or unverified publisher records remain visible with recipient information unavailable. Reads never render, accept, send or write history.

The projection returns at most 100 primary recipients per record with the full known explicit/delivery count. CC/BCC, command bodies and template data stay excluded. Workbench displays two recipients initially and offers compact disclosure for the remaining returned entries; larger accepted sets use existing paged delivery details. Command source is labelled as requested and not accepted. Recipient rows do not change DLQ membership, broker timestamps, retry authorization or Case/Execution status. DeadLetterRecipientService and DeadLetterRecords own this read-only projection; no new migration. Build/test Notification, then rebuild Notification and dead-letters-ui only.
## Captured legacy inline email body (2026-10-07)

View email previously returned UNAVAILABLE as soon as template resolution failed, even when the captured Workflow command already contained legacySubject and legacyBody. The read-only email projection now returns CAPTURED for a broker-verified workflow command referencing workflow.legacy-inline with valid bounded string fields when its template is missing. It displays only that original subject/plain-text body and explicit recipients, with a missing-template/not-accepted warning. Group membership is not guessed, and text is never interpreted as HTML. Arbitrary template data, malformed/unverified commands and commands without inline content retain the unavailable explanation.

Exact ID/hash-matched saved delivery content still takes priority. Restoring the pinned template remains required for actual intake/retry; viewing does not create a template, accept, replay, send or change DLQ/Case/Execution status. Subject/body bounds and the 100-recipient cap remain. No migration or producer command/hash change is introduced. Notification Service is the runtime fix; Workbench's existing dialog already supports the response, with CAPTURED added to its erased TypeScript union and regression coverage. The DLQ module production build is verified, but other UIs/gateway/Source/Case images need no rebuild.
Initialize missing SMTP recovery credentials with deployment/initialize-notification-recovery.ps1.
Existing local key files remain valid; the original header is accepted only by
the protected generic SMTP retry endpoint for rollout/rollback compatibility.
