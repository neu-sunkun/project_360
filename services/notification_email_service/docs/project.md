# Notification Service

## Shared storage

Current email storage is `sharedservices.notification`; inbox uses the same database
with separate `public.workbench_*` tables. Runtime and migration Job use the same
database settings and existing notification role/Secret. Database creation and
existing-data transfer are explicit administrator gates documented in
[notification database setup](../../database/README.md). The default host-side
connection is port 5435 on the existing shared database server; port 5434 is the
retained legacy email database for rollback only.

## Published metadata and Workflow dependency review (2026-10-29)

GET templates/published-page accepts an exclusive afterKey cursor and size1-100,
returning latest published metadata in ASCII-key order. Drafts and template bodies
are excluded. Workflow's existing recovery worker sweeps this endpoint and owns
review preparation and personal inbox alerts. There is no Notification callback,
new credential, scheduler or additional schema for this projection. Release
Notification first, Workflow after its V23/V24 gate, then DEV frontend. Preserve
all existing trust, immutable version, sending and draft authoring contracts.

## Email template draft lifecycle (2026-10-29)

Templates have separate authoring drafts and immutable published versions.
Save draft permits incomplete content and records a revision; reopening restores
the saved visual design, subject and fallback. Publish requires the current
revision, complete subject/fallback and valid Mustache. It creates the next
published version and removes the draft atomically with audit. Revisions are not
reused across draft lifetimes. Concurrent or old editors fail with409 without
overwriting newer work.

Drafts use the additive V7 notification_template_draft table and revision
sequence. Existing published rows and version numbers are untouched. The
ordinary template catalogue/version APIs and exact/latest sending resolution
still read only notification_template. Administration opts into the combined
catalogue with includeDrafts=true; hasDraft identifies pending authoring and
latestVersion=0 means unpublished. Legacy direct version creation retains its
existing immediate-publication semantics. Publication is visible to Workflow's
dependency review through the metadata projection above; saving a draft is not.

Apply V7 using tools.MigrateApplication in a separate gate, then replace only
Notification Service followed by the DEV frontend. Serving Flyway is disabled;
the dev chart runs the same gate as a pre-install/pre-upgrade Job. Preserve all
existing DB, broker, SMTP, Secrets, runtime overlays and rollback images. No new
port, credential, periodic worker, or public origin is introduced. New Job pods
need existing DB egress; operator-managed policies must include the migration
label before cloud release. Old images remain compatible with published data
after rollback, while new drafts remain stored for a later upgraded release.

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

Facts not obvious from the code. Repo rules: [../../shared_services/docs/project.md](../../shared_services/docs/project.md). Org rules:
[../../../AGENTS.md](../../../AGENTS.md). Quick start: [README](../README.md).

Reusable email service: a producer sends a versioned template to explicit addresses and/or recipient groups; it
renders one email per recipient, delivers with retry, and keeps a send log. The same `notification.send.v1`
command arrives over RabbitMQ (exchange `notification`, from Workflow Service's outbox) or HTTP
(`POST /api/v1/notifications`). Intake only stores; `DeliveryDispatcher` sends later.

**Source of truth:** the [contract schema](../contracts/notification.send.v1.schema.json) and
[standard](../contracts/notification.send.v1.md) for the command, its fields, publishing, consumption and
rejection codes; `db/migration/V1__notification_tables.sql` for columns and indexes; `application.yml` for
settings and defaults; `/swagger-ui.html` for endpoints and response shapes.

## Invariants
- Intake validates, checks idempotency, resolves, renders and inserts rows in one transaction; email is sent only
  by the dispatcher. A message is acked only after intake commits, and errors a retry cannot fix are
  dead-lettered, never requeued in a loop.
- Keep `RequestHash` stable: a change breaks retries of in-flight commands. `RequestHashTest.canonicalFormIsPinned`
  fails on it; never edit its expected JSON to pass. New optional fields must serialize as empty when unused.
- The listener trusts only the broker-validated `user_id` (`getReceivedUserId()`, not `getUserId()`), never the
  body. `x-original-user-id` counts only on this service's own messages, or a producer could pose as another.
- The dispatcher claims rows with `FOR UPDATE SKIP LOCKED` + lease, renews the lease before sending, and guards
  every update with `status='SENDING'` and its own attempt number, so a reclaimed row is never sent twice. A row
  whose worker stopped on its last attempt ends `FAILED`.
- Delivery `status` follows the primary recipient only. CC/BCC are allowlisted individually, suppressed when the
  email is, `REJECTED` without failing it, and a retry carries only copies still `PENDING`.
- Template versions are immutable. `DELIVERY_MODE` defaults to `ALLOWLIST`; never default it to `LIVE`. No domain
  logic here (for example resolving PIF clients): producers send addresses or group keys. Schema changes use additive Flyway migrations; preserve V1 checksums and populated local databases. V2 adds durable DLQ parking/history; see [dead-letters.md](dead-letters.md).

## Producers
Naming, the `user_id` rule and producer keys are repo-wide
([../../shared_services/docs/project.md](../../shared_services/docs/project.md#messaging-conventions)); accepted users are configured in
`notification.messaging.producers`. Flowable holds references, not personal data: a BPMN step names a template
key and a recipient spec, the Workflow Service resolves addresses from Case API and publishes through its outbox,
and process variables never carry distribution lists.

| Producer | Transport | `notificationId` |
|---|---|---|
| Workbench `pif-service` | HTTP, retried with the same ID | `pif:<orderId>:client:<n>`, `pif:<orderId>:internal` |
| `flowable-engine` Workflow Service | RabbitMQ, transactional outbox | `workflow:<outbox row ID>` |

## Behaviour worth knowing
- **Statuses:** notification `IN_PROGRESS` → `SENT` / `PARTIALLY_FAILED` / `FAILED` / `SUPPRESSED`, derived from
  its deliveries; delivery `PENDING` → `SENDING` → `SENT` / `FAILED`, or `SUPPRESSED`; copy `PENDING` → `SENT` /
  `REJECTED`, or `SUPPRESSED`.
- **Retries:** 5 attempts, 30s doubling to 30m (~8 minutes to `FAILED`); an operator retries a `FAILED`
  delivery through the API. Dead-lettered *commands* live in RabbitMQ, not in the database.
- **Rendering happens at intake**, so later template or group changes never alter a stored email; a missing
  variable fails the request rather than sending a blank.
- **Tables:** `notification` (one per command; unique `notification_id` + `request_hash`), `notification_delivery`
  (one per recipient: the unit of sending and audit) + `_copy`, `notification_template` (insert-only versions),
  `recipient_group` + `_member`, `configuration_audit` (append-only).
- **Email:** `X-Notification-Id` and `X-Notification-Delivery-Id` tie a message to the send log, BCC appears only
  in the SMTP envelope, and the SMTP `Message-Id` is stored as `provider_message_id`.
- **Transport:** `DELIVERY_TRANSPORT` is `SMTP` (default; Mailpit locally) or `SES`. SES sends the same MIME
  message through the SES v2 API (`ses:SendEmail`, HTTPS to `email.<region>.amazonaws.com`) with the pod's IAM
  role via the default AWS chain and `AWS_REGION`; never SMTP credentials or access keys. When the sending
  identity is in another account, `SES_ROLE_ARN` names a role there: the pod's role only assumes it (STS,
  session `notification-send`), and SES is called with its auto-refreshed temporary credentials. SES accepts or refuses
  the whole message (no partial send): `MessageRejected`/`BadRequest` fail the delivery at once, throttling and
  other errors are retried. The SES message ID is `provider_message_id`. In the SES sandbox, every recipient must
  be a verified identity too.
- **Delivery tracking (SES):** `status` `SENT` only means SES accepted the email. With `SES_CONFIGURATION_SET` and
  `SES_EVENTS_QUEUE_URL` set, the configuration set publishes Delivery, Bounce, Complaint, DeliveryDelay and Reject
  events to SNS, SNS delivers them to a standard SQS queue in this account, and `SesEventPoller` (one long-polling
  thread per replica, the pod's own role) records them: every event in `notification_delivery_event` (V6), and the
  primary recipient's `outcome` (`DELAYED` < `DELIVERED` < `BOUNCED`/`REJECTED` < `COMPLAINED`; it never moves
  down), `outcome_detail` and `outcome_at` on the delivery, shown by the delivery API. Each event has a unique key
  (bounce/complaint `feedbackId`, else message ID + type + recipient + timestamp), so SQS's at-least-once delivery,
  several replicas and out-of-order events change nothing twice. A message is deleted only after it is recorded; one
  that is unreadable or matches no delivery goes to the dead-letter queue after 5 receives. Events about CC/BCC
  copies are kept in the history only. Setup, checks and operation:
  [runbooks/ses-events.md](runbooks/ses-events.md). Not yet published to other services (no outbox here).
- **Operational:** `DB_POOL_SIZE` multiplies by replica count; `SMTP_STARTTLS=true` makes TLS required;
  `DELIVERY_BATCH_SIZE`, `DELIVERY_LEASE` and replicas must fit the relay's limits; autoscale on `PENDING` rows.

## Environments
**Local** (`docker-compose.yml`): sharedservices on the shared database server (5435); legacy email Postgres 5434 is rollback-only, RabbitMQ 5672/15672, Mailpit 1025/8025, service 8082; broker
users from [`rabbitmq/definitions.json`](../rabbitmq/definitions.json), no `guest`; `ALLOWLIST` of
`*@example.com`. Those passwords are local-only and the only credentials in this repository.

**Dev** (EKS, deployed manually): an exception to the deployment template, for dev only. Dev uses its own small
chart, [`deployment/chart`](../deployment/chart) with [`deployment/dev.yaml`](../deployment/dev.yaml), not
the in-house ROSA chart, because the cluster is plain EKS: Kubernetes Service instead of Istio and one replica.
The database is `sharedservices`, schema `notification`, on the shared dev RDS PostgreSQL instance
(TLS required). Database/role creation and data transfer are separate administrator gates; deployment
reads endpoint metadata and reuses the existing credentials. RabbitMQ and Mailpit run in the namespace on EBS-backed
PersistentVolumeClaims (the cluster runs on EC2 managed node groups with the EBS CSI driver and a default gp3
StorageClass), so in-flight and dead-lettered messages and captured emails survive a restart. Broker users and
permissions still reload from the definitions on every start and the service redeclares its exchanges and queues.
Those definitions are the base `definitions.json` in `notification-dev-credentials` plus `rabbitmq.extraUsers`
(other services' users, such as the inbox's `inbox-service`, hashed at pod start from their own Secrets); see the
README's "Dev broker users".
Images come from ECR, with the dependencies mirrored there, because the VPC has no direct internet egress. This repo keeps only the chart, its values and
[`deployment/dev-deploy.json`](../deployment/dev-deploy.json), which describes the build, mirrors, Secret and smoke
test. The dev-deploy-script repo deploys it from an AWS CloudShell VPC environment (the cluster API endpoint is
private): it runs `mvn -B -ntp verify`, pushes the image as `dev-<last commit touching services/notification_email_service/>` to
immutable ECR repositories and upgrades the release when it runs another tag. The first deploy creates a Secret of
random passwords plus the matching RabbitMQ definitions; every deploy sets the RDS user's password from it.
Dev sends through SES in the shared SES account (381492049084, the network account), which owns the verified
`uobkayhian.com` identity, so any `@uobkayhian.com` sender works. Two roles share the name `aws_ses_role`, one per
account. The pod's, `arn:aws:iam::542795122026:role/aws_ses_role`, is bound by IRSA to ServiceAccount
`dev/notification` (`aws.roleName`); its trust and inline policy `aws_ses_rolePolicy` are in
[`deployment/iam/`](../deployment/iam), created by hand. It may only assume the SES account's
`arn:aws:iam::381492049084:role/aws_ses_role` (`SES_ROLE_ARN`), whose trust policy must name the dev role. The chart derives the dev role ARN's account from the
ECR registry host. Mailpit still runs; `DELIVERY_TRANSPORT: SMTP` switches back to it.
**UAT and production** use the same chart with `deployment/uat.yaml` and `prod.yaml`, on EKS. **Open:** their
transport, and for SES their IAM role, verified domain identity, NetworkPolicy egress to the SES, STS and (for
delivery tracking) SQS endpoints, their configuration set, SNS topic and SQS queue,
and production access (out of the sandbox), are not decided yet.
## Durable broker DLQ records (2026-10-07)

See [dead-letters.md](dead-letters.md) and [ADR-001](decisions/ADR-001-durable-notification-dead-letter-parking.md). Only real DLQ captures create list records; the database commit precedes broker acknowledgement. Supervisor replay preserves the command/publisher, records queued status, and transitions to accepted only after intake. SMTP status remains separate. Notification Service remains the delivery owner; Workflow/Case services do not store notification bodies or broker queue state.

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
