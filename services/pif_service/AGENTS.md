# AGENTS.md — pif-service

## Standalone TR/EAM portals (2026-11-04)

V6 adds a stable PIF-YYYY-MM-NNNN reference, allocated atomically per Singapore
month from 0001, and a four-stage portal projection. Existing orders are numbered
in creation/id order without changing linked Case numbers or workflow state.
RECEIVED/AWAITING_VERIFICATION display Awaiting Review; SUBMITTED/SENT display
Awaiting Acceptance; RETURNED displays Returned for Correction. Completed requires
SENT plus client_accepted_at. This is a business marker, not verified acceptance
evidence; no client command or Workflow integration is implemented by V6. EAM
acceptance never completes an order. Existing raw processing states remain intact.
TR order-list HTTP validation accepts all four business-stage filters, an empty
All orders filter and the five legacy raw-status filters. Unknown values remain
400; every accepted filter still requires verified portal identity and TR scope.
All TR status and EAM outstanding/accepted pages sort by the owning inbound
email's received_at descending, with descending UUID ties before paging. Portal
summaries add structured client name/account strings; EAM adds receivedAt while
retaining queuedAt. Account numbers remain strings, preserving leading zeroes.
Local fixture generators use fictional personal names and unique random seven-digit
accounts. refresh-local-sample-clients.sql updates only audit-proven synthetic
fixtures, increments their revisions and appends replacement notice snapshots.
Never rewrite prior notices/acceptances or real client data. Only current local
synthetic notice revisions appear in lists/commands; real notices retain all sent
versions. No schema/platform/auth/Workflow integration change is introduced.
Release through the migration-only gate before the backend and TR/EAM frontends;
preserve the current private image/token overlays, unique Docker service name,
disabled workers and disabled Workflow commands. No new host/timer/Secret/resource.
database/sample-local-case-statuses.sql creates five samples in each of four statuses
for TR 123 / EAM firm ABC, with simulated client completion and no actual sends,
cases, user grants or genuine acceptance evidence. Never run it automatically.
Each status has three registered=true and two=false sample clients. The other
three-row fixture groups alternate true/false/true. These are simulated validation
flags, not authoritative register results or user grants. The owner-run
refresh-local-sample-registration.sql applies that mix only to audit-proven local
fixtures, preserving names, accounts, stages and append-only evidence.

Additive V4/V5 own explicit tenant/object-ID TR/firm mappings, per-client minimal
send-time notice snapshots and append-only EAM acceptance. No grants or backfill.
Capture in TaskHandler's existing send/outbox transaction. Exact notice/version and
firm are rechecked before acceptance under the order lock; duplicate acceptance
has no duplicate audit. No original email/internal prices/other clients reach EAM.
The authoritative production register is still undecided; owner-run scripts in
database/ provision mappings explicitly. Never infer membership from email/domain.
database/sample-local-orders.sql is a local-only, owner-run synthetic fixture script.
It requires an existing enabled TR code, creates Received orders/email/audit together,
preserves edits on rerun and uses mixed simulated client registration flags. It creates no cases,
notifications, outbox work, EAM notices or grants. Do not run it as an application
migration/startup task or replace its synthetic records with real client data.

database/sample-local-eam-notices.sql is a separate local-only owner-run fixture.
It requires an existing enabled EAM firm mapping and adds three pending synthetic
notice snapshots with their own parent orders/email/audit. SENT/queued values are
simulated; no mail, outbox messages, cases, grants or account-firm changes occur.
Reruns preserve notice snapshots and portal acceptance. Never run it automatically
or use it to backfill business notices. The default firm key ABC is a local demo scope.

portal/ contains business APIs behind GatewayAuthentication. Every /api/portal/**
request requires the feature-v2 Gateway-signed ES256 assertion, even when local
header authentication is selected for other APIs. Pin issuer/subject/kid Gateway,
audience pif-service, type workbench-feature+jwt, time/method/path/raw-query and the
fixed pif-tr/pif-eam actor.application binding; reject legacy key/identity headers.
Encoded/matrix/normalized portal paths must select the same signed guard; verify
assertions against the raw request path, never its normalized spelling.
PortalAuthentication derives
Entra tenant/object ID only from that verified request attribute, requires the
configured portal tenant and rechecks current explicit mappings through PortalService.
Never trust browser cookies, raw identity headers, email domains, actor or firm input.
Gateway owns login/callback/logout/switch, app cookies, token checks and exact-Origin/
CSRF. PIF retains only enabled/portal/tenant settings and business command guards;
no shared-Entra credential or browser-auth handler belongs here. Only signed portal
assertions populate the verified identity attribute; legacy API identities never do.
FEATURE_TRUST_FILE alone configures the receive-only portal verifier: it loads only
the pinned gateway public P-256 JWK from a JSON object with a gateway entry. JWT kid
is fixed to gateway. The receiver never uses PIF's own signing key and never
accepts a pif-service-signed or any other non-gateway assertion; it does not load
the shared registry. Unrelated peer keys are not loaded or rotation dependencies.
PIF has exactly ONE outbound feature permission (user decision, 27 November 2026,
overriding the earlier "no outbound permission, no private key" rule): Client 360's
account contact, GET /internal/accounts/{accountNumber}/contact, audience client360.
common/FeatureSigner signs it (kid/sub pif-service, iss workbench-feature:pif-service,
60s, jti, method, exact raw target, no actor) with the private P-256 JWK in
FEATURE_SIGNING_KEY_FILE, FEATURE_SERVICE_ID=pif-service, loaded lazily; it refuses
any other audience/method/path and fails closed (Directory.Unavailable). The dev
chart mounts Secret pif-service-feature-signing (signing.jwk) read-only only when
PIF_CLIENT_CONTACTS_PROVIDER=CLIENT360; deployment/provision-feature-signing.sh
creates it, never the chart. Adding another outbound feature call needs a new user
decision and the receiver's permission.
pif-service is a required member of the shared registry workbench-feature-trust.
The five peers (gateway, client360, mastersearch, inhousesystems, export) require
all six entries. Client 360's account contact route is PIF's sole feature permission.
The script creates the Secret once (never rotates it or prints the private key),
refuses a registry that is not exactly the five peers (optionally plus pif-service)
of distinct public P-256 keys before writing anything, adds or replaces only the
pif-service entry, keeps other entries/data keys/labels/annotations, and prints only
the pif-service thumbprint; provision-feature-signing.test.sh tests it with a fake
kubectl. In the coordinated release window, run the script before releasing the
six-entry builds on EKS. Release Client 360, Master Search,
Inhouse Systems and export, then gateway and pif-service. Preserve the peers' keys.
Gateway's release guide documents the separate public ConfigMap mounts.
The private /session
returns name/authorization/scope/business flags; Gateway adds csrf and binding to
preserve the browser contract. Coordinate releases through Gateway's
`docs/shared-entra-service.md`; preserve independent Workbench RBAC/session policy.

Migrations no longer run on serving startup. Run the tested jar with --migrate-only
before serving. The dev chart includes a pre-install/pre-upgrade migration Job;
disposable Spring integration fixtures enable Flyway only in test resources.
PIF workers have an opt-out pif.workers.enabled (default true for existing launches).
The new isolated portal Compose keeps them false, mailbox NONE, Bedrock off and
Rabbit auto-declaration/listeners off. Preserve the stopped legacy Node writer and
its file-data volume. This local Java PostgreSQL database is separate.

Portal submission/return default off (pif.portal.workflow-commands-enabled=false).
WorkflowClients' legacy actor-header protocol cannot satisfy the active JWT/exact
Gateway-session APIs. Do not enable it or weaken downstream guards until that
integration is implemented and verified. Read/save/preview and EAM acceptance are
independent. Record this remaining work in PIF_TR_EAM/POST_IMPLEMENTATION_CHECKLIST.md.
New isolated-DB tests require PIF_PORTAL_TEST_DB_URL ending /pif_portal_tests and
PIF_PORTAL_TEST_DB_PASSWORD; never use the application DB. Existing Testcontainers
checks remain skipped if Docker is unavailable. No cloud rollout is implied.

## Framework source baseline (2026-10-28)

The POM targets Spring Boot 4.1.2 and springdoc 3.2.0; Java remains 21. OrderService
uses the current repository API: an empty status collection keeps all-status reads,
edits go through OrderEditor and preserve extended order data, and Submit pins the
Notification Service's current template versions (a retry keeps the pinned ones).
Keep row/version locks, transactional audit and repeat-decision semantics.
Regression tests cover those boundaries; the extractor assertion checks the
existing structured-underlying contract. No schema, order policy or deployment
change. The user selected source updates/report only. Full evidence is in the
workspace Source docs/spring-boot-4.1.2-upgrade-report.md.

Spring Boot service (Java 21, Maven) that automates the PIF email for structured product orders: it reads TR
order emails, extracts the order, opens a case in the workflow platform, serves the review API, and on Submit
sends the client PIF email and the internal order email through the shared Notification Service. Phase 2 of the
PIF Workflow Business Proposal; this repository is the skeleton. How it works and how to run it:
[README.md](README.md).

This file states the current facts and rules for this repository. Values not decided yet are `<placeholder>`s,
listed at the end: ask, never invent them.

## Build

```sh
mvn -B -ntp verify                       # compile, all tests -> target/pif-service-<version>.jar
docker build -t pif-service:<version> .  # only after verify; the Dockerfile copies the tested jar
```

- Never add a Maven build stage to the Dockerfile: the jar that was tested is the jar that ships.
- `<version>` in `pom.xml` is the only version source.
- Java 21 is pinned once (`pom.xml`, enforcer) and the runtime image is `ubi9/openjdk-21-runtime`; change both
  together.
- Versions come from the Spring Boot BOM. Overriding a BOM-managed version needs the reason (CVE or issue) as a
  comment beside it.
- Integration tests use Testcontainers (PostgreSQL, RabbitMQ) and are skipped without Docker. Report a skipped
  check as skipped, never as passed.

## Runtime environment

- **Local:** see README. Mailpit stands in for the order mailbox; RabbitMQ and Mailpit come from
  `services/notification_email_service`'s compose stack; Case API and Workflow Service from `services/flowable_engine`'s.
- **EKS dev:** release `pif-service` in cluster `360-dev-eks`, namespace `dev`. Neusoft configures AWS CodePipeline from GitHub.
  Use `deployment/dev-deploy.json`, `deployment/chart` with `deployment/dev.yaml`, and
  `deployment/docker/pif-service.Dockerfile`. Provision the database and required Secrets before the first release.
- **Local files stay local:** the root `Dockerfile`, `.dockerignore` and `docker-compose.yml` are for development
  and are not used by the deployment; deployment-only build changes go under `deployment/docker/`.
- **UAT and production:** EKS with `deployment/uat.yaml` and `deployment/prod.yaml`.

Code must run under the ROSA constraints in every environment:

- Random non-root UID and a read-only root filesystem: only `/tmp` is writable, and it does not survive a
  restart. This service writes nothing to disk.
- At least 2 replicas, killed at any time. Every background job (mailbox poller, outbox dispatcher, task
  listener) is safe to run on every replica at once. Keep it that way: rely on database uniqueness and
  `FOR UPDATE SKIP LOCKED` claims, never on in-memory state.
- Egress is denied by default: a new outbound host needs a NetworkPolicy change, recorded under Dependencies
  below. Every HTTP client sets connect and read timeouts.
- Config and secrets arrive as environment variables; logs go to stdout. AWS access uses SDK SigV4 with an SSO
  profile locally and a workload STS role when deployed. Bedrock API keys and request key headers are not used.
- Every Bedrock call names PIF's application inference profile `arn:aws:bedrock:ap-southeast-1:542795122026:application-inference-profile/rempxvjv11ck`
  (`BedrockProperties.DEFAULT_MODEL`, `PIF_BEDROCK_MODEL`) instead of a model ID, so its cost allocation tags
  attribute the spend (user decision, 30 October 2026). It works with Converse/InvokeModel only, never the
  Responses or Chat Completions APIs. The ARN's Region must equal `PIF_BEDROCK_REGION` (checked at startup). The
  pod role needs `bedrock:InvokeModel*` on the profile ARN and on the foundation model in every Region it routes
  to; the model and Regions behind the profile are `<placeholder>` until read with `aws bedrock get-inference-profile`.
  Earlier configuration targeted OpenAI GPT-5.6 Sol (`global.openai.gpt-5.6-sol`), source region Singapore.
  The user approved global inference and enabling the local pilot on 27 October 2026; processing can occur outside
  Singapore. `PIF_BEDROCK_ENABLED` defaults to false for other launches. The local pilot explicitly enables it.
  AWS currently blocks invocation with an explicit deny in an Organizations service control policy. Do not alter
  organization/IAM policies to bypass it; an AWS administrator must resolve access.

## Ownership and boundaries

- **This service owns the order:** the raw email, extracted fields with their source (`PASTED_QUOTE`,
  `FREE_TEXT`, `EDITED`), versions, the clients resolved from Mastersearch and Client 360, and the append-only
  `order_audit_event` history.
- **The workflow platform owns the stages:** the `pif_order` workflow (`workflow/pif-order.bpmn`) in Workflow
  Service, the Verify task, and the case in Case API (request type `PIF_ORDER`, prefix `PIF`; EKS dev: `PIF`, `PIF_WORKFLOW_REQUEST_TYPE`).
- **The Notification Service owns delivery:** templates (`pif.client-confirmation`, `pif.order-desk`,
  `pif.order-returned`), the recipient group `pif.products-desk`, retries and SMTP/SES.

### Contracts

| Direction | Contract | Transport |
|---|---|---|
| In | `workflow.task.v1` from user `workflow-service`, topics `pif.send-order`, `pif.return-order`, `pif.send-eam-approval-request` (dev approval path in README) | queue `pif.tasks` (DLQ `pif.tasks.dlq`), bound to exchange `workflow.tasks` with `pif.#` |
| Out | `workflow.task-result.v1` | exchange `workflow.task-results`, key `workflow.task-result.v1` |
| Out | `notification.send.v1`, producer key `pif`, ids `pif:<requestId>:<n>` | exchange `notification`, key `notification.send.v1` |
| Out | Create case; retry its start (Workbench review routes, legacy `X-Actor`) | Case API `POST /api/v1/cases`, `POST /api/v1/cases/{id}/workflow/retry` |
| Out | Open the case for a mailbox order: `{orderId, trEmail, trCode, payload}` → `{caseId, caseNumber, processInstanceId, startError}`, idempotent on `orderId` | Case API `POST /api/v1/internal/cases/pif-intake`, `X-Service-Authorization` service JWT (audience `case-api`, scope `case.pif-intake.service`) |
| Out | Who a sender is and who owns an account (codes and kinds only, no client PII) | mastersearch_service `GET /internal/pif/dealers?email=`, `GET /internal/pif/accounts/{accountNumber}`, service JWT (audience `mastersearch`, scope `pif.directory.service`) |
| Out | A client's name and email by client id (the extracted `clientId`, an account number); `found:false` is empty, any failure is `Directory.Unavailable` | client360_service generic `GET /internal/accounts/{accountNumber}/contact`, `X-Workbench-Feature-Authorization` feature-v2 assertion signed by pif-service (`common/FeatureSigner`, audience `client360`) |
| Out | Read the order mailbox: inbox delta, a message's MIME, the change-notification subscription (app-only, `Mail.Read`) | Microsoft Graph `users/{mailbox}/mailFolders('inbox')/messages/delta`, `messages/{id}/$value`, `subscriptions` |
| In | Graph change and lifecycle notifications for the order mailbox, through the gateway's public `/api/pif-mailbox/*` routes (key, no user; `clientState` checked here) | HTTP `POST /api/v1/mailbox/notifications`, `POST /api/v1/mailbox/lifecycle` |
| In | Temporary review API for the Workbench module `pif-review` (superadmin, same gate as the Bedrock test; see **Who may act** below): the `/api/v1/orders` actions plus case retry through the intake route (`order/ReviewTestController`). `config` answers `{actor, canOpsDecide}`, `orders/{id}/access` answers `{canDecide}` for the caller. Delete with package `bedrocktest` | HTTP `/api/pif-test/reviews/config`, `/orders`, `/orders/{id}`, `/orders/{id}/access`, `/orders/{id}/fields`, `/preview`, `/submit`, `/case`, `/orders/{id}/ops-decision`, `/ops-orders` |
| Out | Complete a delegated task of `pif_order` with a stored decision: `verifyOrder` (Submit by the order's TR), `correctOrder` (the first saved edit of a returned order, new `pifOrderVersion`), `resolveSendTimeout` / `resolveReturnTimeout` (PIF ops: `pifOpsOutcome` RETRY / MARK_HANDLED / CANCEL, `pifOpsNote`). The decision and its effect on the order are stored first (`pif_workflow_decision`, one per task occurrence); an undelivered correction is delivered before the next Submit/Return, an undelivered ops decision when ops repeat it | Workflow Service `GET /api/v1/internal/task-operations/occurrence`, `POST .../complete`, `GET .../commands/{id}`, service JWT (audience `workflow-service`, scope `workflow.task.complete.service`); each task needs a `WORKFLOW_TASK_DELEGATION_GRANTS` entry |
| In | [Temporary approval test](README.md#temporary-pif-approval-test-eks-dev-only). Store one first approval under the order lock for the shared `Activity_pifEitherApproval` task and complete it with `pifApproval=APPROVED`. Keep legacy tasks accessible for pinned cases | HTTP `GET /api/pif-test/approvals/{eam\|client}/pending`, `POST /api/pif-test/approvals/{eam\|client}/{orderId}/approve` |
| Out | Read templates and recipient groups, for the preview and to pin template versions at Submit | Notification Service `GET /api/v1/templates/{key}/versions[/{version}]`, `GET /api/v1/recipient-groups/{key}` |
| In | Review API, from the Workbench gateway's feature-service channel (key + identity) | HTTP `/api/v1/orders`, `/api/v1/intake/rejections` |
| In | Temporary Bedrock test (Workbench module `pif-test`, superadmin): pasted body packaged as Graph `$value` MIME, parsed by `EmailParser`, extracted by the chosen model (`pif.bedrock-test.models`) with the saved prompt and output contract (`Instructions`, table `bedrock_test_instruction`, migration V7; built-in until saved), or edited ones for that request, into a JSON array of closed `TestFields` objects, one per client; stores and sends nothing about the email. Both pages save the prompt and contract with `PUT .../instructions/{prompt|contract}` (optimistic `basedOn`, 409 `INSTRUCTION_CHANGED`); the contract only instructs the model, the reply is still held to `TestFields` in code. The response, and a failed extraction's error, carry the request exactly as sent (`request`). Optional `thinking` (`adaptive`/`disabled`) and `effort` (`low`-`max`) per request (`Reasoning`) go to the model through Converse `additionalModelRequestFields`, only when chosen; thinking is billed as output tokens. Off unless `PIF_BEDROCK_TEST_ENABLED`; delete package `bedrocktest` when Graph intake replaces it | HTTP `GET /api/pif-test/config`, `POST /api/pif-test/extractions`, `PUT /api/pif-test/instructions/{prompt|contract}` |
| In | Temporary batch test (Workbench module `pif-batch-test`, superadmin): a raw `.zip` of `.eml`/`.msg` sample order emails is stored (`batch_test_run`, `batch_test_email`, migration V2) and each email run through Bedrock in the background by `BatchTestRunner` (async client, `SKIP LOCKED` claims, leases, per-claim token) with `BatchTestController.PROMPT`, with the saved prompt and contract, or ones the reviewer edited and staged first (`batch_test_prompt`, migrations V5 and V7, because the zip is the raw body); each run keeps both (`batch_test_run.contract`, V7); results stay for review, retry and delete. Calls cache the fixed system prompt (`BedrockOrderExtractor.CACHE_POINT`) and record cache read and write tokens (migration V4). Each email stores the request exactly as sent (`TestExtractor.SentRequest`, migration V6) and a refused reply as its raw output. Each run keeps its optional thinking and effort (upload query parameters, `batch_test_run.thinking`/`effort`, migration V8). Off unless `PIF_BATCH_TEST_ENABLED`; delete with package `bedrocktest`, and drop its tables in a new migration | HTTP `/api/pif-batch-test/config`, `/runs`, `/runs/{id}`, `/runs/{id}/retry`, `/emails/{id}`, `/instructions/{prompt|contract}` |
| In | Bedrock-only extraction test, authenticated upstream using the server's AWS SDK profile/role credentials | HTTP `POST /api/v1/extractions`; no order/case creation, persistence or email delivery |

The workflow-side contracts are defined in `services/flowable_engine/contracts/messaging`; change them there first.

## Rules that keep the design correct

- **Store the decision first, then tell the workflow.** Submit and Return commit the order change before calling
  Workflow Service; a failed call is retried by repeating the same request.
- **Who may act** (user decision, 16 November 2026), checked at the API by `order/OrderAccess` before anything is
  stored:
  - Only the order's own TR may edit or Submit it. The caller's username must belong to an active TR dealer in the
    `Directory` whose code is the order's `trCode`. No role substitutes for that, superadmin included. An unreachable
    directory is a 503 `DIRECTORY_UNAVAILABLE`, never "not the TR".
  - EKS dev testing only: sample `.eml`/`.msg` emails are uploaded through `POST /api/pif-test/intake/emails`
    (PIF Review test module). An upload goes through the normal intake checks, keeps the sample's real TR and records
    the uploader (`inbound_email.uploaded_by`, V18; first uploader wins). A `.msg` is rebuilt as MIME with the
    internet headers Outlook kept (`manualintake/OutlookMsg`), and refused (`MSG_HEADERS_MISSING`) without them. With
    `PIF_TEST_UPLOADER_ACTS_AS_TR=true` the uploader may also act as that order's TR, and only that order's.
    `order/DevOnlyTestFlags` fails startup under the uat and prod profiles when it is on.
  - EKS dev testing only: with `PIF_TEST_ALLOW_UNRESOLVED_OWNER_CASE=true` a mailbox order whose sender has no
    Mastersearch dealer code still opens its case (`CaseStarter`; the `MailboxOrders` sweep retries such orders too),
    so the workflow can be watched. `trCode` stays empty, so no one may edit or Submit the order. Refused at startup
    under the uat and prod profiles; off everywhere else, where the case waits for a real owner.
  - EKS dev testing only: with `PIF_TEST_OWNERSHIP_CHECKS_WARN_ONLY=true` the sender TR mapping and client
    register/ownership flags (`OrderValidation.OWNERSHIP_CODES`) are warnings, not blocks; missing batch fields and a
    client without an account number still block. Who may edit/Submit (`OrderAccess`) is unchanged. Refused at startup
    under the uat and prod profiles.
  - Approver (user decision, 24 November 2026): the case's `verifier` is the sender, set only after the sender
    passed the intake checks, including Entra existence on both the Graph/manual-upload and Mailpit paths. EKS dev
    testing only: `PIF_TEST_VERIFIER_OVERRIDE` assigns every new case to that address instead (`CaseStarter`);
    `trEmail` still names the sender. Refused at startup under the uat and prod profiles.
    With the Entra directory enabled, case start resolves that verifier to Workflow's
    `entra-<tenant UUID>-<object UUID>` using the active directory account and `PIF_ENTRA_TENANT_ID`.
    Workbench Submit derives its `humanActor` from the gateway-authenticated Entra tenant and object ID.
    Email remains the PIF ownership and audit identity. Previously saved workflow commands retain their original actor.
  - There is no Return at Verify, because the TR verifies their own order. `OrderService.returnOrder`, RETURNED and
    `correctOrder` stay for a later stage that sends an order back (EAM or client acceptance, not built).
  - PIF ops (oversight of the PIF workflow, the timeout decisions) are callers holding a Workbench RBAC role in
    `pif.ops.roles` (`PIF_OPS_ROLES`; empty = no one; `pif-ops` in EKS dev), as the gateway resolved them.
    Membership is managed in Access Rights, never in a username list.
- **Only send what this service submitted.** `pif.send-order` sends only an order whose status is `SUBMITTED` at
  the version the request names; anything else answers `NOT_SUBMITTED` and the workflow returns to Verify.
- **The task binding is kept, not declared once.** `messaging/TaskTopologyKeeper` (workers only) re-declares
  pif-service's own queue, DLQ, dead-letter exchange and bindings with backoff until they succeed, then every minute;
  RabbitAdmin's declare-on-connect alone misses a broker restart under a live connection. Never declare Workflow
  Service's `workflow.tasks` exchange here, and change queue arguments only through the controlled recreation in README.
- **Every outgoing message goes through the outbox** (`messaging/Outbox`), in the transaction of the change that
  causes it. Business code never calls `RabbitTemplate` directly.
- **Idempotency:** a mailbox message is processed once per Internet `Message-ID` (and a Graph event once per Graph
  message id, `mailbox_event`); a mailbox email makes at most one order (`inbound_email.order_id`, set in the order's
  transaction) and one case (Case API intake is idempotent on the order id); a task request once per
  `requestId`. Never key on `taskId`: Flowable reuses the execution id when a process loops back to a step.
- **A mailbox order's `trName` is the TR's name** (`MailboxOrders`): the register's (local fixture), else the Entra display
  name from the existing `EntraSenderCheck` lookup (`name`), else the email only when Entra is disabled or has no name
  (warning logged without the address). An unavailable Entra lookup is `Directory.Unavailable`: the order waits for the
  sweep. `trEmail` stays the address; existing orders are not migrated.
- **Client names and addresses come only from `directory/ClientContacts`**, never from the email text:
  `pif.client-contacts.provider` CLIENT360 (client360_service; EKS dev) or LOCAL (the register fixture, default).
  Mailbox orders (`MailboxOrders`) and client edits (`OrderEditor`) use it; TR lookups (`trByEmail`, `clientsOfTr`),
  the Mailpit `IntakeRecorder` and the manual runner (`manual/`) still use the LOCAL register. Never log them.
- **Graph mailbox intake** (`pif.intake.provider=GRAPH`, `intake/graph`): webhook or delta poll → `mailbox_event` →
  fetch the MIME → `AutomaticMail` → `SenderCheck.authenticate` → an active dealer in the `Directory` → extraction
  queue on `inbound_email` (`IntakeExtractionRunner`, the batch runner's pattern, saved prompt and contract,
  `pif.extraction.thinking`/`effort`) → `MailboxOrders` (ownership per client, the order, then the case). Every job
  is lease- or claim-based and safe on every replica. The first delta sync records nothing from before it (no
  pre-go-live mail is processed); after an expired cursor only mail since the last good poll is recorded. Nothing in
  the mailbox is changed. A lookup or call that cannot be made now is retried, never read as "not found".
- **Sender authentication trusts only what Exchange stamped:** internal mail needs exactly one each of
  `X-MS-Exchange-Organization-AuthAs: Internal`, `X-MS-Exchange-CrossTenant-AuthAs: Internal` and
  `X-MS-Exchange-CrossTenant-Id` equal to `pif.graph.tenant-id` (all 100 sample orders carry these, with
  `dmarc=none`); external mail needs the topmost `Authentication-Results` `dmarc=pass` aligned with From, and
  `compauth=pass` when present. One From address, no `Sender` other than From, an allowed domain.
- **Client ownership** (user decision, 10 November 2026): an account is owned when its dealer is one of the sender's
  codes (`OWN_TR`) or an EAM (dealer code `E…`, `EAM`). `OTHER_TR`, `NOT_FOUND` and `MISSING` (no account number)
  are flagged and block Submit; the order and case still open.
- **Batch-extraction orders are reviewed on each client's product fields** (user decisions, 23 November and
  3 December 2026): `extraction/ProductCatalog` holds PWM's 13 launch payoffs (FCN, SDFCN, SDAC, ACCU, DECU, BEN, ELN,
  PUT, CALL, TWINWIN, PHOENIX, DIGITAL, DRAN) and each one's mandatory fields in PWM's order and labels, over
  `ModelFields`' keys (a stored `DQ` reads as `DECU`). The Bedrock contract is an array of objects shaped by product
  (`ModelFields.schema()`: `oneOf` one closed object per product, `structureType` fixed to its code with exactly that
  product's keys, plus one `{structureType: null, clientId}` shape for none of them); a value under another product's
  key is dropped with a warning. When an order's clients carry
  model values, `OrderValidation` checks each client's own product fields (each missing one blocks Submit; an
  unrecognised product blocks as `PRODUCT_NOT_RECOGNISED`) plus the sender, ownership and register checks, never the
  `FieldCatalog` fields. `detail` gives each model client its product's `fields`, and `modelFields` for the page (one
  product: its fields; several: their union). PWM's "Denom" and "CCY" are both `currency`; Spot Ref comes only from the
  TR's email; Client Price is client-visible only for ELN, PUT and CALL. Values stay as written. Older Mailpit/manual
  orders keep the catalog.
- **One client template for every product** (user decision, 3 December 2026): `sending/EmailPlanner` decides what a
  client PIF shows. Its data carries `productName` and `details`, a list of `{label, value}` rows: the client's product
  fields in the catalog's order and labels, without the product code and the account number. The template
  (`pif.client-confirmation`) only frames them (`{{#details}}{{label}}: {{value}}{{/details}}`); never add per-product
  templates or product logic to it.
- **Automatic mail never reaches extraction or Bedrock.** `intake/AutomaticMail` (Auto-Submitted, Precedence,
  multipart/report, null return path, mail-system senders, Outlook `REPORT.*`/`IPM.Note.Rules.*` classes) runs
  before the sender check; intake records it as `REJECTED` / `AUTOMATIC_MAIL`, the batch test as skipped.
- **An empty array is the Bedrock contract's "not an order"** (questions, quote requests, thank-yous): no clients,
  nothing missing. When live intake moves to Bedrock, set such an email aside without a case. That move uses the
  batch runner's pattern (database rows as the queue, `SKIP LOCKED` claims, async client, leases), not RabbitMQ.
- **A JSON array of client objects, or one client object, is accepted** (user decisions, 3 November 2026): a lone
  object with any of the fields is read as an array of one. A wrapped array (`{"clients": [...]}`), nested arrays or
  anything else fail `EXTRACTION_NOT_JSON`; the error names the parser's reason or the shape and carries the raw reply
  in its details for the reviewer; it is never logged. A tab or line break left unescaped in a value is read.
- **No internal information reaches a client:** internal fields (`side`, `reofferPrice`, `clientPrice`), the
  fee remarks and other clients are left out of the data a client PIF is rendered with (`sending/EmailPlanner`), so
  a template naming one fails instead of leaking it. Only the Products Desk email has them.
- **What was previewed is what is sent:** the preview renders the Notification Service's templates with the same
  jmustache settings and the same data as the send; Submit pins the template versions and the send uses them.
- **SQL lives only in `*Repository` classes** annotated `@Repository`; `DataAccessBoundaryTest` enforces it.
- **Migrations:** `V1__pif_tables.sql` has not run in a shared environment yet. Once it has, never edit an
  applied migration; add a new one.
- **Authentication:** portal `/api/portal/**` accepts only Gateway's feature-v2 signed assertion as described above.
  Other `/api/**` retain the legacy `common/GatewayAuthentication` channel: the gateway must send
  the shared feature-service key (`X-Workbench-Service-Key`, file `FEATURE_SERVICE_KEY_FILE`, Secret
  `workbench-feature-services` key `channel.key`), and the actor is the username (else oid) in its
  `X-Workbench-Identity`. A caller's `X-Actor` is ignored. It fails closed (503 without a key). NetworkPolicies are managed
  outside this repository, so do not rely on them: this filter is the boundary, and every new endpoint goes under `/api/`.
  `PIF_GATEWAY_REQUIRED=false` is for local development only; `X-Actor` is then required, never defaulted.

## Data handling

- Normal inbound MIME can be archived to S3 (`archive`, migration V13), disabled until the bucket and workload-role
  access are configured. Database claims, pinned destinations and claim tokens make retries replica-safe.
  Verify S3 SHA-256 and length before completing an archive; never remove the staging `raw_mime` on a failed upload.
  S3 is the primary raw-email archive (user decision, 12 November 2026).
  `PIF_EMAIL_ARCHIVE_RETAIN_DATABASE_COPY` defaults to false; this clears only the verified raw MIME, preserving
  parsed text and metadata. Keys contain only the configured prefix and content hash. No email content, addresses,
  SDK exception details or object URLs in logs. Temporary batch/pasted-email tests are outside this archive flow.
  Outbound delivery and its archiving remain the Notification Service's responsibility.

- Display-only `htmlBody` is retained separately for batch/single-email previews (V3 adds nullable `html_body`).
  It is untrusted markup: clients must sanitize and sandbox it, with no scripts or external resource loading.
  Never include HTML in extraction claims or model requests. Old runs have no original HTML to backfill.
- Bedrock receives the email subject and the parsed plain-text body as source data
  (`BedrockOrderExtractor.emailText`, in `<subject>` and `<email_body>` tags that the email cannot close), plus
  extraction instructions/schema; the user asked for the subject on
  3 November 2026. Envelope/MIME headers, attachment names and attachment contents stay outside model requests.
  Source evidence checks use the subject and body. HTML-only bodies are converted to text by the backend; HTML
  head metadata and MIME attachments are excluded.
- Never commit secrets, credentials, real client or TR data, or real order emails. The sample `.msg` order emails
  and any PIFs from the business stay out of this repository and out of tests.
- The batch test stores uploaded sample order emails in the EKS dev database by the user's request (2026-10-30);
  they never enter the repository, tests or logs (only counts and codes are logged). Runs are deleted from the page.
- Fixtures are synthetic: `example.com` addresses and invented names
  (`src/main/resources/register/local-register.json`).
- Markdown here is read by everyone with repository access and sent to the model provider in agent sessions:
  no credentials, internal hostnames or client data in it either.

## Dependencies (egress)

| Dependency | Used for | Status |
|---|---|---|
| PostgreSQL, schema `pif` | Orders, history, outbox | In use |
| RabbitMQ, user `pif-service` | Task requests/results, notification commands | In use; permissions in `services/notification_email_service/rabbitmq/definitions.json` |
| Case API | Create a case, retry its start | In use |
| Workflow Service | Complete the Verify task | In use |
| Notification Service HTTP | Templates and recipient groups (preview, Submit) | In use |
| Mailpit API | Order mailbox in local development and EKS dev (`notification-mailpit`) | In use until Graph |
| Microsoft Graph (`graph.microsoft.com`, `login.microsoftonline.com`) | Order mailbox `<placeholder>`: delta, MIME, subscription | Built (`pif.intake.provider=GRAPH`); waits for the app registration and mailbox |
| mastersearch_service | Dealer by sender email, account owner (`Directory`, `pif.directory.provider=MASTERSEARCH`) | Built; needs `SERVICE_AUTH_*` and the gateway grant |
| client360_service | Client name and email by client id (`ClientContacts`, `pif.client-contacts.provider=CLIENT360`) | Built; needs client360_service's pif-service feature permission, pif-service in the shared registry `workbench-feature-trust` and Secret `pif-service-feature-signing` (`deployment/provision-feature-signing.sh`) |
| Workbench gateway service-token issuer | Service JWTs for mastersearch and Case API intake (`common/ServiceTokens`) | Built; needs `pif.service-auth.enabled` and TokenReview accepting pif-service |
| Amazon Bedrock (ap-southeast-1, application inference profile `rempxvjv11ck`) | Extraction tests via Converse; later replaces `KeyValueQuoteExtractor` | Local pilot enabled; AWS SCP denies inference |
| Amazon S3 (configured regional endpoint, HTTPS) | Complete inbound MIME archives and checksum verification | Built, disabled by default; needs bucket/prefix, STS role S3/KMS permissions and approved VPC endpoint/NetworkPolicy egress. No new direct KMS API calls; S3 performs encryption. See README and deployment/iam/email-archive-policy.example.json |
| TR register source | Replaces the local fixture for TR lookups (clients come from Client 360) | `<placeholder>`: not decided |

## Placeholders and open decisions

- `<placeholder>` Inbound archive bucket, region, per-environment prefix, expected owner, KMS key and workload-role
  grant. Bucket lifecycle/versioning/retention and any Object Lock settings are platform/business decisions.

- `<placeholder>` UAT and production ROSA namespaces, image registry, and IAM role(s) for Bedrock and Graph.
- `<placeholder>` Order mailbox address and its Microsoft Graph app registration (`Mail.Read` application
  permission, limited to the mailbox by an Exchange application access policy), tenant id, client id and secret, the
  webhook `clientState` secret, and the public webhook URLs (blank in EKS dev: the delta poll alone runs).
- `<placeholder>` Source system for the TR and client register.
- `<placeholder>` Members of the `pif.products-desk` recipient group per environment.
- Business (PWM / IT): who verifies orders (the `verifier` variable defaults to the sending TR), retention periods
  for emails, extraction results and audit records, and which sender domains are accepted
  (`PIF_ALLOWED_SENDER_DOMAINS`).

## Portal session ownership

Gateway owns per-application HttpOnly session cookies and the `_RECENT` absolute-
deadline presentation marker, the three anonymous sign-in codes, server-selected
Microsoft prompts, portal-only account switching and logout after idle expiry.
PIF accepts only Gateway-authenticated identities and never reads these cookies.
The marker grants no access. Preserve current tenant/object-ID authorization and
all business rules when changing the private session response.

## Portal migration numbering (approved local repair, 12 November 2026)

The portal migrations are now V10__pif_portals.sql, V11__portal_notice_labels.sql
and V12__portal_order_reference_and_stage.sql, with contents and checksums unchanged.
Earlier portal V4/V5/V6 references in this file describe their original local
numbering; read those as V10/V11/V12. Committed batch/Bedrock/Graph V4-V9 keep their
existing numbers and contents. Source inspection found no schema or ordering conflict.
The status sample SQL requires V12; its JSON dump inserts explicit inbound-email
columns so the V9 extraction-attempt default applies to older fixture records.

The approved repair is in progress, not yet a release result: back up the local
PIF database, rehearse on a restored copy, relabel only the portal history rows,
apply V4-V9 once with out-of-order allowed only for that invocation, then validate
and inspect with normal configuration. Never persist out-of-order in serving or
committed config. Full clean verification and the migration-only gate remain
required before backend-first release. The sibling login-session report records
actual rehearsal, repair, verification and deployment results.

Local repair/release result, 12 November 2026: the approved local history relabel
and one-time V4-V9 application completed after backup and restored-copy rehearsal.
Portal checksums and all migration contents were preserved. Normal Flyway validate/
info accepts applied versions 1-12 with pending=0. Clean verify passed 233 tests
(228 passed, 5 isolated-DB skips, zero failures/errors); the normal migration-only
gate passed. The tested backend and then TR/EAM were replaced healthy. Both deployed
three-state login journeys and all 78 responsive checks passed. This supersedes
older in-progress/blocker statements above; the report retains historical evidence.
Out-of-order is not enabled in serving or committed config. Retained rollback
images are for serving only: never run their old migration bundle against this
repaired history. Real Microsoft reauthentication still needs manual acceptance.

## RDS IAM database authentication (2026-12-18)

In EKS (`DATABASE_AUTH=iam`) this service signs in as its database's one login, `<prefix>pif_role`, with a
15-minute RDS IAM token (AWS Advanced JDBC Wrapper, `iam` plugin); no database password exists in Secrets, values or
env. It runs as the login (the schema owner); the migrate Job runs as the login too. `IamDatabase` refuses to start on any other login, database, prefix, TLS setting or session role.
Unset `DATABASE_AUTH` keeps password authentication for local development only.
Platform needs: the pod's IAM role allows `rds-db:connect` on `dbuser:<cluster-resource-id>/<prefix>pif_role`, and the pod has
egress to the database cluster. UAT uses EKS Pod Identity (`serviceAccount.podIdentity: true`): the platform owns the account, and an
AWS association links the namespace and account name to the role. Dev and prod use IRSA: `serviceAccount.roleArn` is set, the role's
trust policy names the service account and the hook account `pif-service-migrate`, and the pod reaches the regional STS endpoint.
The same role carries the Bedrock and S3 permissions. In UAT the Job shares the pod's account. Service JWTs identify PIF by that account:
keep the gateway's `serviceAuth.clients`, shared-entra's and Master Search's `callerWorkload` in step with it. The DBA provisions the login and roles (`database/README.md`, `node database/rds-check.cjs`).
