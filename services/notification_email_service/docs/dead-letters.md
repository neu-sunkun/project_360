# Notification dead-letter records and retry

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


The Workbench **Notification DLQ** route `/workflow/dead-letters` lists only commands actually captured from RabbitMQ `notification.send.v1.dlq`. Flowable dead-letter jobs, arbitrary workflow errors, HTTP intake errors and SMTP delivery failures never create these rows. Flowable recovery belongs in Execution Monitor. The module asset service remains port 5185.

Notification Service polls the broker DLQ every two seconds, at most 25 entries per pass. It saves the exact command bytes and original broker-validated publisher in PostgreSQL before acknowledging the DLQ entry. Thus RabbitMQ queue depth can become zero while the durable DLQ list still contains failures. A database/capture failure retains the broker entry for a later pass. Capturing never sends an email. Lost acknowledgements are deduplicated using the command fingerprint, broker death metadata and replay token.

Flyway **V2** adds `notification_dead_letter` (current state and private command), append-only `notification_dead_letter_event` (capture/retry/intake history), and `notification_dead_letter_rejection` (safe intake diagnostics, not the list source). These live in the Notification database, `notification` schema. Preserve existing volumes and V1; never reset a populated database to install this feature. There is no automatic expiry or purge for parked records. Plan retention/access controls for message bodies containing personal data.

The paged API exposes metadata, safe error summaries and a bounded primary-recipient projection, never command bodies, template data or CC/BCC. Older queued messages have a generic reason when their historical rejection diagnostics are unavailable. Unknown/unregistered publisher or malformed records remain visible but cannot be replayed through the UI and their recipients are unavailable. Navigation links require a registered owner and valid workflow correlation.

| Record state | Meaning |
|---|---|
| AWAITING_RETRY | Captured from the broker DLQ; eligible commands may be retried after fixing their cause. |
| RETRY_QUEUED | The original command was republished with mandatory routing and publisher confirmation. This does not prove intake or email delivery. |
| ACCEPTED | Idempotent Notification intake accepted that command. Actual delivery is separately shown as IN_PROGRESS, RETRYING, SENT, FAILED, PARTIALLY_FAILED or SUPPRESSED. Accepted but unsettled delivery stays in ACTIVE. |

Retry retains the exact command, notification ID and registered original publisher. A per-record database lock serializes retries. A rejected replay is captured again into the same record with another occurrence; history remains append-only. Broker uncertainty retains recovery data. Existing notification ID/request-hash idempotency prevents a duplicate accepted command from creating another delivery. Fix missing template/group/configuration before retrying; replay never edits the payload or substitutes a different template version.

Case and Execution Error reflect unresolved native and notification incidents. Replay queueing does not resolve either; final email settlement resolves only its own notification incident through the existing outcome contract. Native incidents still require native recovery, and notification retry never resets a process. Outbox PUBLISHED continues to mean broker acceptance.

## HTTP contracts

All paths are under Notification API `http://localhost:8082/api/v1` (through authenticated Workbench gateway for users):

- `GET /dead-letters/page?status=ACTIVE&page=0&size=25`: ACTIVE, RESOLVED or ALL; zero-based paging, size 1-100, stable last_seen_at DESC/id DESC.
- `GET /dead-letters/{id}`: current metadata and independently derived delivery status.
- `GET /dead-letters/{id}/history`: newest 100 capture/replay/intake/manual delivery retry events.
- `GET /dead-letters/{id}/deliveries?page=0&size=25`: bounded exact-command primary delivery details, size 1-100.
- `POST /dead-letters/{id}/deliveries/{deliveryId}/retry`: protected selected FAILED-delivery retry, HTTP 204 when queued.
- `POST /dead-letters/{id}/replay`: retry exactly that record.
- Existing `GET /dead-letters` reports physical broker queue depth, not database record count.
- Existing `POST /dead-letters/replay?limit=10` now parks queued entries and retries eligible durable records; it has the same supervisor protection.

Replay and scoped/legacy delivery retry require both verified Workbench `sup` identity and the private `X-Notification-DLQ-Key`. The gateway strips a browser-supplied key, rejects non-supervisors, forwards verified identity, and supplies its own file credential only on protected notification recovery paths. Missing credentials fail closed. Do not send this credential to the browser or use X-Actor as authorization. Notification read APIs retain the existing trusted-gateway deployment boundary; do not expose shared-service ports publicly.

## Setup and verification

Before local Compose startup, run `powershell -File deployment/initialize-dlq-replay.ps1` from the Notification repository. It creates ignored `.local/dlq-replay.key` once, preserves an existing key and never prints it. Notification and Workbench backend Compose mount that same file read-only. Outside Compose, configure `NOTIFICATION_DLQ_GATEWAY_KEY_FILE` separately on both trusted servers using the same private secret. Capture can be disabled with `NOTIFICATION_DLQ_CAPTURE_ENABLED=false`; default interval is `NOTIFICATION_DLQ_CAPTURE_INTERVAL_MS=2000`.

Run `mvn -B -ntp verify` before building the jar-copying Notification image. Docker must be accessible for the PostgreSQL/RabbitMQ Testcontainers suite; ensure it is not skipped. Build/deploy Notification only with `docker compose build notification` then `docker compose up -d --no-deps --no-build notification`. Workbench changes require its backend and shared Workflow UI modules to be rebuilt; registry remains synchronized with `node deployment/build.mjs --sync-registry`. Preserve broker, database, SMTP and unrelated app containers.

Regression coverage checks capture-before-ACK, requeue on database failure, redelivery deduplication, repeat rejection/history, unchanged command/publisher, intake versus actual delivery, no records for successful commands, immutable events, paging validation and server-side replay authorization.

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