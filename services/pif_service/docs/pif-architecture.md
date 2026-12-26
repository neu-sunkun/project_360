# PIF architecture

Target architecture for the Project 360 pilot, updated 27 October 2026.

Business baseline: PIF Workflow Automation Business Proposal v3 and the confirmed
design decisions recorded during this project discussion.

PIF receives structured-product instructions through Microsoft 365, prepares
evidence-backed trade drafts with OpenAI on Bedrock, requires human verification,
sends controlled client and Products Desk notices, and tracks EAM acceptance.
Project 360 supplies the internal case, workflow and operations platform.

The confirmed capacity target is short bursts of 100 incoming/spam emails per
second. This is not a requirement to complete 100 AI extractions per second.
Burst duration, normal valid-order volume and review latency remain to be agreed.
No capacity result or production deployment is claimed by this document.

This is the overall design authority for PIF. Implementation details continue in
[AI extraction](ai-extraction-pipeline.md) and
[Microsoft 365 intake](microsoft-365-intake.md). These describe proposed behavior;
the current repositories contain only parts of the target design.

## Architecture decisions

| Area | Decision |
| --- | --- |
| Public entry | Microsoft Graph calls one PIF webhook through an internet-facing HTTPS ALB protected by WAF |
| Private processing | PIF pods, PostgreSQL, RabbitMQ, workflow and notification services have private addresses and controlled ingress/egress |
| Receipt | PIF validates the callback and commits a small PostgreSQL mailbox-sync signal before acknowledging it |
| Queue | Reuse RabbitMQ for eligible extraction jobs; publish through the existing transactional outbox |
| AI | OpenAI GPT-5.6 Sol through Bedrock Converse, Singapore source region; global routing approved for local pilot, currently denied by AWS SCP; production routing remains to be approved |
| Identity | Sender, client ownership, recipients and EAM status come from trusted directories/registers; AI does not authorize them |
| Human access | Separate public PIF application for TR review, EAM acceptance and token-based client acceptance; internal 360 remains the operations platform |
| Delivery | Shared Notification Service owns rendering and sending; add Microsoft 365 transport and delivery feedback to meet the shared-mailbox requirement |
| Records | PostgreSQL holds business state and audit; private object storage holds original email/attachments and immutable notice artifacts |
| Workflow | Flowable owns business stages and follow-up timers; PIF owns domain data and acceptance evidence |
| First build | Offline extraction and evaluation on the 100 MSG samples, followed by controlled live intake |

## System overview

```mermaid
flowchart TB
    TR[TR or authorized operations user] --> M365[Microsoft 365 PIF mailbox]
    M365 -->|Graph change notification| EDGE[Public HTTPS ALB with WAF]
    HUMAN[TR EAM or client browser] --> PUBLICEDGE[Public application HTTPS ingress with WAF]
    ENTRA[Microsoft Entra] -->|Verified user identity| PORTAL

    subgraph PRIVATE[Private AWS processing network]
        API[PIF webhook and domain API]
        PORTAL[PIF web application gateway]
        INTAKE[PIF Graph intake workers]
        PG[(PIF PostgreSQL)]
        OBJ[(Private artifact storage)]
        MQ[RabbitMQ]
        AI[PIF extraction workers]
        WF[360 Case API and Flowable]
        NS[Shared Notification Service]
        REG[Approved TR client and EAM register]
        OPS[Internal 360 operations views]

        API --> PG
        INTAKE --> PG
        INTAKE --> OBJ
        INTAKE --> REG
        PG -->|Transactional outbox relay| MQ
        MQ -->|Eligible extraction job reference| AI
        AI --> PG
        AI --> OBJ
        API --> REG
        API <-->|Case and workflow contracts| WF
        MQ -->|Notification commands| NS
        NS -->|Delivery outcomes| API
        OPS -->|Internal gateway| API
    end

    EDGE -->|Exact Graph callback route| API
    PUBLICEDGE --> PORTAL
    PORTAL -->|Authenticated narrow domain routes| API
    INTAKE -->|Controlled outbound HTTPS| M365
    AI -->|Bedrock Runtime PrivateLink| BEDROCK[Bedrock Sonnet 5]
    NS -->|Controlled outbound Graph sending| M365
```

Delivery outcomes in this diagram are a target integration, not an existing
published result-event contract. Initially a durable reconciler can query the
Notification Service by stable notification ID. Add an authenticated result event
with replay/reconciliation when that service implements it.

The public PIF application is a distinct application boundary. Its gateway/BFF
is the only public route to review and acceptance operations. The Graph callback
is a separate narrowly routed endpoint with its own Graph validation. Neither
route grants access to internal 360 administration, Swagger or raw data stores.
Public human entry has its own hostname/routes and WAF policy; its gateway runs
as a private workload. Static UI hosting can be separate from that gateway.

## Component ownership and deployment

| Component | Responsibility | Implementation boundary |
| --- | --- | --- |
| PIF webhook/API | Notification validation, review commands, versions, acceptance, domain authorization | `pif-service`, private workload behind approved gateways |
| PIF intake | Graph cursors, filtering, source capture, client references, durable jobs | Worker role of the PIF build |
| PIF extraction | Structured model calls, evidence verification, normalization and validation | Independently scalable worker role of the PIF build |
| PIF outbox/reconciliation | Confirmed publication, due retry work, case/delivery reconciliation | PIF background role with database claims and leases |
| Public PIF UI/gateway | TR and EAM sessions, scoped views, anonymous acceptance surface | New public application using platform identity conventions; source/deployment owner to be assigned |
| Workbench gateway | Verified internal actor context and internal PIF routes | Existing independent Java gateway; legacy file-backed PIF is a separate prototype |
| Client/register adapter | Authoritative identity, ownership, addresses and EAM mappings | Approved master-data service/source; local fixture is development-only |
| Case API/Flowable | Case numbering, stage history, tasks, timers and correlated follow-up | `flowable-engine`; required PIF features must be verified/implemented there |
| Notification Service | Versioned rendering, recipient deliveries, provider transport, retries and send records | `services/notification_email_service`; Microsoft 365 support is an extension |
| Reporting | Daily outstanding and escalation projections | Read-only PIF queries/materialized projections through authorized APIs |

Keep business logic in PIF rather than duplicating it in public and internal
gateways. Use one versioned PIF artifact with explicit runtime roles when workers
need independent scaling. Deploy webhook/API and extraction worker pools
separately before high-volume tests, reserving request and database capacity for
receipt and human actions. Each live role follows the platform's non-root,
read-only filesystem and multi-replica constraints. Runtime-role switches are a
proposed implementation feature, not existing configuration.

## Network and identity boundaries

Expose only `POST /api/v1/webhooks/microsoft-graph` on the webhook hostname.
ALB host/path/method rules reject other public routes; WAF adds body/rate limits,
applicable managed rules and optionally maintained Graph delivery source ranges.
The backend network accepts only the intended ingress and authorized internal
callers. The endpoint supports Graph's validation handshake without interactive
login, CAPTCHA or browser challenges. WAF does not replace notification validation.

Graph and Entra are reached through controlled outbound HTTPS. Bedrock uses
`com.amazonaws.ap-southeast-1.bedrock-runtime` with private DNS, workload-specific
IAM and an endpoint policy. PrivateLink keeps the connection private; a model
inference profile still needs an independently approved processing-region policy.
Use scoped temporary AWS roles and the approved Entra workload credential
mechanism. [Bedrock VPC endpoints](https://docs.aws.amazon.com/bedrock/latest/userguide/vpc-interface-endpoints.html)

Use private object storage, proposed as S3 with encryption and a gateway endpoint,
for large artifacts. Disable public access and give each runtime only the object
prefixes it needs. Its bucket/endpoint/key policies are infrastructure-owned.
[S3 gateway endpoints](https://docs.aws.amazon.com/vpc/latest/privatelink/vpc-endpoints-s3.html)

Use separate least-privilege Microsoft application identities for mailbox reading
and sending where practical. Scope application access to the intended mailbox
through Exchange Application RBAC and test denial on unrelated mailboxes. Read
access does not imply sending permission. The draft-based sending implementation
also needs the appropriate mailbox write scope. Do not add independent unscoped
Entra grants that defeat mailbox restrictions.
[Exchange Application RBAC](https://learn.microsoft.com/en-us/exchange/permissions-exo/application-rbac)

TRs and EAM users sign in through Entra. Gateways verify signature, issuer,
audience, tenant and caller requirements, then resolve business scope server-side.
Map named Entra tenant/object IDs to TR/ops/EAM identities; an E-prefixed TR code
does not establish the signed-in user's authority. EAM tenant/B2B onboarding
needs an explicit trust configuration.

Browser-supplied roles, account numbers and `X-Actor` headers do not grant access.
The target PIF API validates a cryptographically protected user/service context
from its gateways; preserve existing trusted internal-gateway behavior during
migration. The current header-only service boundary must be hardened before
public human access is enabled. The Graph callback uses subscription/client-state
checks and never treats notification data as a human actor.

## End-to-end order processing

### 1 Receive a mailbox change

Exchange protection and transport rules establish the approved internal TR/ops
submission path and route eligible mail to the intake folder. Spam, Junk,
quarantined content, delivery reports and system notifications have separate
treatment. Folder membership and a company-domain From address alone do not
prove trust. Test delegation/alias rules explicitly.

Graph calls the public callback with basic notification identifiers. PIF checks
the subscription, tenant, expected resource and secret `clientState`. Validation
POSTs echo the decoded token as plain text within ten seconds; normal deliveries
commit a durable sync signal and target acknowledgement within three seconds.
Return an error if persistence fails. The callback makes no Graph or Bedrock call.
[Graph webhook protocol](https://learn.microsoft.com/en-us/graph/change-notifications-delivery-webhooks)

Coalesce notifications per mailbox/folder. A generation counter and claimed
generation prevent a worker finishing an old sync from clearing a newer signal.
Keep lifecycle events distinct. Renew subscriptions, handle removal/missed
notifications and periodically reconcile via delta even when callbacks look
healthy. Do not rely on webhook retries as the only recovery mechanism.

### 2 Discover and capture candidate emails

One leased synchronization worker advances each folder's opaque Graph cursor.
Retrieve narrow metadata first; reject obvious unauthorized/system traffic
before downloading large content. Apply sender, intent, size and source-coverage
checks locally. Ambiguous instructions are held visibly rather than discarded.

Fetch candidate MIME using immutable Graph IDs. Persist source bytes to a
deterministic private object key, then commit the receipt, hash, object reference,
decision and any next job in PostgreSQL. Advance the page cursor only when every
item is accounted for durably. Failures replay the page with receipt uniqueness.
Clean orphan objects only after a safe retention interval and reference check.

Maintain mailbox ID plus immutable message ID as the source key. Preserve the
Internet Message-ID deduplication rule and content hash; a repeated Message-ID
with different content is an anomaly. Receipt state is independent of read state
and folder moves. Mail deleted before capture is a visible incident; the intake
folder needs an agreed retention/operating policy.

Create a tracked case for an accepted business instruction, including held or
failed extraction, so operations can see it from receipt. Rejected spam/unknown
senders stay in intake outcomes without creating business cases. The proposal's
wording about every email creating a case needs this accepted-instruction
interpretation agreed with the business.

### 3 Resolve identity and enqueue extraction

Resolve client account/name references against the permitted register, including
TR ownership and explicit ops delegation. Unknown or ambiguous identities hold
live processing before AI. Registered client addresses and EAM status always
come from the register; EAM classification uses the stored TR-code prefix.

Replace identifying references with per-document client tokens while preserving
table structure and allocation associations. Mask signatures, headers and other
identifying content in the outgoing prompt. Unsupported material attachments or
inadequate masking produce a visible hold. Keep the private mapping out of model
context and messaging payloads.

Commit an extraction job and its outbox entry in one PostgreSQL transaction.
Publish a small job reference to a dedicated PIF extraction queue. An unfiltered
Graph notification does not directly become a paid inference request.

### 4 Extract and validate

The worker claims/fences the referenced job, reads the prepared input and invokes
Sonnet 5 with a versioned schema and prompt. Start with one bounded extraction
request per email, preserving separate quote/trade candidates and per-client
allocations. Treat email content as untrusted data; the extractor has no tools,
recipient authority or external lookup access.

Require source block references and exact supporting snippets per candidate
value. Java verifies evidence, normalizes amounts/dates/units and applies
product-specific rules. Missing or conflicting values remain issues. Do not
infer omitted financial terms or approve a result using model confidence.
Track quoted size separately from instructed order total and client allocations.

The configured OpenAI GPT-5.6 Sol model uses Converse and local JSON schema validation. Global inference through
`global.openai.gpt-5.6-sol` is approved and enabled for the local pilot, but AWS SCP currently denies invocation.
Other environments remain disabled by default and require their own routing and access review.
Record exact versions, request IDs, usage, latency, attempts and outcomes when inference is enabled. Include
reasoning usage in limits. [AWS GPT-5.6 Sol model guidance](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-openai-gpt-56-sol.html)

Store immutable extraction runs and evidence, commit the draft/audit, then
acknowledge work. Retries cannot overwrite human edits or submitted versions.
Multiple distinct trades in an email are represented but held initially; the
current one-order-per-email constraint must be deliberately extended before
automatic multi-trade case creation.

### 5 Human verification and submission

The public TR screen and internal ops screen read the same scoped PIF APIs.
Show original content beside the draft, with evidence, missing fields and
free-text values highlighted. Allow authorized corrections with an expected
version. Re-resolve identity changes through the register.

Preview uses the same Notification Service template engine/data as sending.
Submit validates all blocking checks, pins template versions, freezes the order
and per-client notice content, records the actor, and commits before completing
the workflow task. An ambiguous workflow call is reconciled/retried with the
same decision identity. Return requires a note and creates an auditable correction
path rather than mutating the original email.

The external workflow send task must name the submitted order version. A task
completed elsewhere cannot cause unsaved or unverified terms to be sent. Changes
after submission require an explicit amendment/new notice version and audit;
rerunning AI does not change the record that recipients accepted.

### 6 Dispatch notices and record delivery

Produce one client notice per allocation/client and a separate Products Desk
instruction from the same submitted version. Client notices contain only the
allowlisted client-facing fields; reoffer/client-price/side, fee remarks and
other clients' allocations remain internal. The TR is copied, and EAM routing
uses approved register/configuration data.

Commit immutable notice snapshots, recipient/sender snapshots, notification IDs
and outbox commands. The Notification Service renders and sends versioned
templates, records each recipient's delivery and owns provider retries.
Notification acceptance, provider dispatch, delivered/bounced status and client
acceptance are separate states. Sending the desk email does not prove credit
approval or market execution; those remain with the Products Desk process.

The target transport sends through the designated Microsoft 365 shared mailbox
and retains its Sent Items record. Add this as a Notification Service provider,
not direct mail sending in PIF. A proposed implementation creates a draft,
persists its immutable ID, sends it and reconciles the Sent Items copy using that
ID. An ambiguous send is reconciled before retrying. Microsoft documents this ID
pattern, including eventual appearance of Sent Items.
[Immutable message IDs](https://learn.microsoft.com/en-us/graph/outlook-immutable-id)

Graph's `202 Accepted` acknowledges a send request but does not prove completed
processing or delivery. Store provider status honestly and retain reconciliation
work; never mark a whole order delivered because a queue publish succeeded.
[Graph send semantics](https://learn.microsoft.com/en-us/graph/api/user-sendmail?view=graph-rest-1.0)

Keep enough correlation to join the notification ID, delivery ID, immutable
provider ID and Internet Message-ID. A timeout/crash can still make external
delivery ambiguous; no exactly-once guarantee is claimed. Only unresolved
recipient deliveries are retried, preserving the submitted notice and recipients.

### 7 Handle missing addresses and bounces

Validate the registered email before sending. A missing/invalid address routes
the affected client to manual follow-up, not to an address guessed from email
text. Notify the TR, record the reason and physical-form process, and close the
acceptance obligation as manual with evidence rather than as accepted.

Route trusted Microsoft 365 delivery reports to a separate handler even though
they would not pass the TR order filter. Correlate reports to actual provider
deliveries and validate transport/report provenance before changing state. Soft
failures have bounded retry/reconciliation; hard or exhausted failures notify
the TR and route manual handling. A forged bounce must not cancel a real
acceptance obligation.

The multi-client rule for dispatching the desk instruction while one client's
address is invalid requires business agreement. Recommended initial behavior is
to block automatic order dispatch until the required manual routing decision is
recorded. Do not silently resend the desk instruction for every client retry.

## Acceptance and five-business-day follow-up

### Per-notice obligations

Determine treatment from the client register snapshot at dispatch:

- Own clients receive an informational notice and have no acceptance reminders.
- EAM clients receive a notice with an acceptance obligation. The proposed policy
  is that acceptance by an authorized EAM user or the underlying client's token
  satisfies that notice's single obligation; confirm this interpretation with PWM.
- Orders with several clients have independent delivery and acceptance records.
  Completing one notice never accepts another client's notice.

Store the exact notice version/hash, client/account reference, dispatch time,
calendar version, due time and obligation policy. Acceptance is tied to that
immutable notice. It does not delay order execution. Bulk EAM acceptance checks
each selected notice's authorization/version and returns per-item outcomes.

### Authenticated EAM acceptance

Entra users see only clients mapped to their EAM organization. The server checks
that mapping on every list/read/accept action. Record tenant/object ID, acting
organization, notice version and acceptance time, retaining an immutable audit
event. Do not let client-supplied TR codes or selected notice IDs expand scope.

### Underlying client acceptance

Use a cryptographically random, scoped, expiring one-time token per notice
version. Store its hash in the acceptance store. Protect the original link in
the temporary email/outbox content required for sending; encrypt and restrict
that content and keep it out of logs and workflow variables.

Opening a link or resolving its context never accepts a notice. Acceptance
requires a separate explicit POST/button action, with origin/CSRF protections
appropriate to the session design. Atomically consume the token and record the
acceptance. Concurrent EAM/client submissions are idempotent; the first valid
acceptance satisfies the obligation and all attempts remain auditable.

The unauthenticated page shows minimal metadata and a masked account. Trade
terms remain in the delivered notice email. This is the recommended resolution
of the proposal's section 3.3/Appendix B inconsistency; obtain business agreement
before finalizing the page contract. A used link shows the accepted date without
revealing more client data. Expired/revoked links reveal no account existence.

Prefer a link fragment and a token-free canonical page after context resolution,
with no third-party assets/analytics and a restrictive referrer policy. Redact
tokens at the WAF, ingress and application logging boundaries too. Reissuing a
link revokes the old token and is audited. A token authenticates possession of
the issued mailbox link, not a named individual or another verification factor.

### Timers and escalation

PIF computes and stores due/reminder dates from an approved business calendar in
Asia/Singapore. The definition of day one, holidays, dispatch cut-off and daily
reminder time remains a business decision. Freeze the applied calendar/rule
version so later changes do not rewrite an existing deadline.

Flowable owns durable timers. Model a correlated follow-up process per EAM
notice, linked to the order's single case. Timers ask PIF to evaluate the current
obligation and produce any due notification through its outbox. Keep only
opaque references and due instants in process variables. Do not create a second
PIF scheduler that independently sends the same reminders.

Send daily reminders for the agreed five-business-day window while outstanding.
Use a stable notice/version/reminder-sequence key, and recheck acceptance/manual
state before dispatch to suppress stale reminders. Daily reports show outstanding
notices; after the window, produce an escalation report for management. Do not
automatically suspend trading. A management decision is a separate authorized,
audited action in its owning system.

Late acceptance is still recorded and marked late, with reminders stopped.
Token expiry must allow the agreed late-acceptance route or provide an audited
reissue/EAM route. Escalation does not pretend an obligation was accepted or
delete the ability to record subsequent evidence. Manual closure stores who,
when, why and the physical-form evidence reference.

## State model and workflow integration

Keep operational dimensions separate:

| Entity | Proposed states or outcomes |
| --- | --- |
| Intake | Observed, rejected, held, source captured, candidate ready |
| Extraction job | Queued, running, retry waiting, succeeded, failed; with attempt fencing |
| Extraction outcome | Draft ready, needs review, unsupported, held |
| Order decision | Received, awaiting verification, submitted, returned; each with a version |
| Notice dispatch | Not queued, queued, provider pending, dispatched, ambiguous, failed, suppressed |
| Recipient delivery | Unknown/pending, delivered if confirmed, soft bounce, hard bounce, manual |
| Acceptance | Not required, awaiting dispatch, outstanding, accepted on time, accepted late, manual closed; escalation is a separate flag/history |
| Case | Platform-owned business stage projected from these dimensions |

The current PIF `SENT` means handed to Notification Service; preserve migration
compatibility but stop presenting it as recipient delivery. Existing BPMN ends
after handoff and lacks the proposed notice follow-up. Add or version those
workflow definitions in the owning platform before enabling acceptance.

Proposed business path:

```mermaid
flowchart LR
    A[Accepted instruction] --> B[Prepare draft]
    B --> C[Verify]
    C -->|Return| R[TR correction path]
    C -->|Submit| D[Dispatch notices]
    D --> E[Track dispatch and exceptions]
    E --> O[Own client informational record]
    E --> F[EAM acceptance follow-up]
    F --> G[Accepted or manual closed]
    F --> H[Overdue escalation]
    H -->|Late acceptance or manual resolution| G
    O --> Z[Aggregate case completion]
    G --> Z
```

Case completion is based on required dispatch outcomes and all applicable
acceptance/manual obligations. Subsequent delivery evidence or exceptions stay
auditable and create a follow-up incident where needed. Define unresolved
delivery/manual closure policy before publishing the workflow.

Case creation needs a stable PIF external-reference/idempotency contract and a
lookup/reconcile route. The current create/start retry has an ambiguous-timeout
gap. Persist a case-start job; retry only with a contract that cannot create a
second case, or reconcile the uncertain outcome before retrying. Similarly,
workflow decision/correlation calls carry stable decision/event identities.

## Persistence and messaging

| Store or record | Purpose and key rules |
| --- | --- |
| Mailbox subscription/cursor | Tenant/mailbox/folder, encrypted cursor, subscription expiry and protected client state; generation/lease for sync |
| Intake receipt | Unique mailbox/immutable message key, Internet Message-ID, hash, decision/reason, source object reference |
| Extraction job/run | Immutable input and configuration versions, evidence, usage, attempts, result and safe error code |
| Order and allocations | Versioned verified fields, quote/trade references, register-resolved clients and explicit per-client amounts |
| Notice | Immutable rendered artifact, template versions, submitted order version, permitted recipient/sender snapshots |
| Delivery projection | Stable notification/provider references and reconciled per-recipient outcomes |
| Acceptance obligation/token/event | Due dates, calendar version, hashed token/revocation, named or token acceptance and manual evidence |
| Audit/outbox/handled command | Append-only domain history, reliable outgoing publication and repeat-safe command handling |
| Object storage | Original MIME/MSG, attachments, large extraction artifacts and immutable notices, each referenced by hash/version |

Use additive migrations and explicit repository SQL. Existing raw MIME bytea
rows remain readable during an object-reference migration. Introduce storage
abstractions before moving large data; do not silently remove audit originals.
Use object versioning, encryption and retention policy appropriate to approved
records requirements. Object Lock/WORM and exact retention periods are business
and platform decisions, not assumed approvals.

Proposed logical message channels:

| Channel | Producer to consumer | Status and contents |
| --- | --- | --- |
| Mailbox synchronization | Webhook to PIF intake | PostgreSQL signal/cursor coordination; basic identifiers only |
| PIF extraction request | PIF outbox to extraction pool | New dedicated queue; job/input-version references, no full mail or client register |
| PIF workflow task/result | Workflow Service and PIF | Existing `workflow.task.v1` / `workflow.task-result.v1` integration must be verified end to end |
| Notification send | PIF outbox to Notification Service | Existing `notification.send.v1`; pinned templates and minimum recipient-specific data |
| Delivery outcome | Notification Service to PIF | Proposed event extension; start with authorized status reconciliation if needed |
| Acceptance/timer correlation | PIF and Flowable | Proposed versioned, authenticated opaque-reference contract |

Do not place extraction traffic on the existing `pif.tasks` workflow queue.
Define queue names/permissions in the owning broker configuration during
implementation. Broker-validated producer identity, bounded prefetch, confirmed
publication and acknowledgement after commit remain required. Publish retries
through the outbox; avoid immediate requeue loops and monitor terminal failures.
Publisher confirmation and consumer acknowledgement do not provide exactly-once
business processing. [RabbitMQ acknowledgements](https://www.rabbitmq.com/docs/confirms)

Use persistent replicated queues for the live target, with an appropriate quorum
deployment and tested recovery. The current dev notification stack documents an
ephemeral RabbitMQ instance without persistent volumes; it is not evidence of
production durability. Keep extraction quotas/storage isolated from workflow and
notification workloads on any shared broker. Persisted PIF jobs support audited
reconciliation of orphaned/stalled work even after a broker failure.
[RabbitMQ quorum queues](https://www.rabbitmq.com/docs/quorum-queues)

## Burst capacity and limits

### What 100 per second means

Engineer and test the AWS callback edge for short bursts of 100 requests per
second, including duplicate and batched Graph notifications. Separately simulate
100 incoming emails per second through the discovery/filter path. Email rate,
webhook request rate and eligible AI-job rate are different quantities; Graph
can batch or repeat events. A rate target alone does not specify backlog/storage
capacity, so agree the maximum burst duration and recovery-time objective.

For an illustrative ten-minute test at 100 emails/second, there are 60,000 source
messages. That is a proposed load-test envelope, not a throughput claim. Metadata
and sync signals stay small; full MIME artifacts use object storage. Per-sender
holds and global model budgets protect against a compromised authorized account.

### Upstream constraints

Graph currently documents 10,000 Outlook requests per ten minutes and four
concurrent requests per app/mailbox. Batch requests still count their individual
operations. Even one MIME fetch for every message would exceed this limit at
100 emails/second sustained; actual retrieval must back off and drain later.
Adding PIF pods does not increase that mailbox budget.
[Graph Outlook limits](https://learn.microsoft.com/en-us/graph/throttling-limits#outlook-service-limits)

Exchange documents a receiving threshold of 3,600 messages/hour per mailbox;
internal senders count but are not blocked by that receiving threshold, whereas
internet/on-premises deliveries may be rejected after it is exceeded. Exchange
also has sender-pair, sending and recipient limits. These are upstream controls:
AWS cannot guarantee acceptance of every message in a spam flood.
[Exchange Online limits](https://learn.microsoft.com/en-us/office365/servicedescriptions/exchange-online-service-description/exchange-online-limits#receiving-and-sending-limits)

The confirmed short-spam-burst requirement fits upstream rejection/quarantine,
minimal callback work, coalesced sync and bounded backlog processing. It does
not require bypassing Microsoft protections or provisioning AI for the spam rate.
If the business later requires sustained 100 legitimate orders/second with short
latency, revisit supported Microsoft ingestion/sending architecture and model
capacity with the providers; do not promise that by adding queues or app IDs.

### Downstream controls and sizing

PostgreSQL is the callback receipt boundary. RabbitMQ buffers later extraction
work and does not shield that first database write. Use short transactions,
bounded request/connection pools, suitable indexes, managed failover and measured
headroom. If PostgreSQL cannot persist receipt, return an error and use Graph
retry plus later delta recovery. Broker-first receipt would be a distinct design
change, including the repository's current outbox invariant; it is not silently
implemented by adding an extraction queue.

Scale callback/API, intake and extraction roles independently. Intake has a
shared per-mailbox Graph budget; extraction has global Bedrock concurrency,
token and spend limits. Saturation delays durable work rather than creating
unbounded threads or paid calls. Broker/database/object capacity and retention
are finite and must be monitored.

Let eligible-order arrival rate be lambda, average extraction duration L and
workers in flight C. Ignoring retries, service capacity is approximately C/L;
stable backlog requires capacity above the long-term eligible arrival rate.
Illustration only: five eligible orders/second at a measured six-second mean
would require at least thirty in-flight calls, plus headroom and sufficient token
quota. Use actual prompt sizes, model usage and latency to set the real limits.

## Reliability and recovery

| Failure | Required behavior |
| --- | --- |
| Callback/database unavailable | No successful receipt acknowledgement; alert, Graph retry, subscription lifecycle handling and delta catch-up |
| Graph throttled/unavailable | Preserve cursor and pending generation; honor Retry-After; no hot retry loop |
| Source deleted before capture | Visible incident and manual recovery; no fabricated successful intake |
| Object upload/database commit interrupted | Cursor remains safe; receipt/hash dedup and reference-aware orphan cleanup |
| RabbitMQ unavailable | Outbox remains pending; expose age/backlog and protect shared services |
| Extraction worker crash/lease expiry | Fenced claim can be recovered; committed result reused; no overwrite of later decisions |
| Bedrock throttled/unavailable | Bounded retry with persisted schedule, shared quota and cost limits; manual visibility after exhaustion |
| Case start or workflow timeout | Stable identity and reconciliation of uncertain outcome before repeating a side effect |
| Notification command rejected | Safe failure projection and operational correction; no false sent status |
| Microsoft send outcome ambiguous | Reconcile draft/Sent Items/provider evidence; no blind duplicate send |
| Client bounce or invalid address | Notify TR, retry eligible temporary failure, then recorded manual route |
| Acceptance/reminder race | Atomic acceptance and idempotent reminder key with state recheck; reconcile already queued work |
| Disaster recovery | Restore database and objects coherently, reconcile broker/jobs/provider state and rebuild projections |

Database transactions never span Graph, Bedrock, broker confirmation or workflow
HTTP calls. Keep stable IDs for each side effect and expected versions for each
mutation. Uncertain external outcomes are explicit states rather than automatic
success or unlimited retry.

Deploy live services across failure domains with at least two replicas where
appropriate, persistent broker infrastructure and PostgreSQL backup/failover.
Agree availability, RPO, RTO, restoration tests and source-retention requirements.
Multi-AZ and queues alone do not demonstrate those objectives.

## Audit and observability

Audit receipt decisions, client resolution, extraction/configuration versions,
human edits, preview/submission, rendered notices, delivery evidence, acceptance,
reminders, escalation, manual closure and privileged recovery. Record verified
actor identities or the specific system actor, timestamps, object hashes and
stable correlation IDs. Restrict update/delete privileges on append-only history;
back it with the approved retention and backup policy.

Operational logs contain IDs, counts, latency and safe codes. Do not log real
email bodies, client details, bearer links, tokens, provider payloads or secrets.
Review Bedrock invocation logging and edge/access logs as well as app logging.
Keep detailed evidence available only through authorized case views.

Monitor webhook acknowledgement latency/errors, notification generations,
delta lag, source capture failures, outbox age, queue depth/oldest age, per-stage
latency, DB utilization, Graph/Bedrock throttles, model cost, correction rates,
dispatch ambiguity, bounces, overdue notices and subscription expiry. Alert on
lag and abnormal accepted-sender traffic even when CPU is low. Separate business
reports from operational metrics and avoid client IDs as metric labels.

## Existing capability and required work

| Area | Current evidence | Target work |
| --- | --- | --- |
| PIF domain | Java service, PostgreSQL orders/audit, review/preview/Submit and outbox skeleton | Durable intake/extraction runs, source objects, domain authorization, notice/acceptance records |
| Mail intake | Mailpit and MIME parser; synchronous extraction inside intake transaction | Graph subscriptions/delta, MSG adapter, trusted sender gate and asynchronous jobs |
| AI | Rule-based extractor | Sonnet 5 integration, richer evidence/allocation schema, labels and evaluation |
| Workflow | PIF BPMN references external tasks; platform owns cases/tasks | Verify/implement external-task integration, idempotent case creation, notice follow-up/timer correlation |
| Notification | Versioned templates, per-recipient logs, SMTP/SES and outbox-based commands | Microsoft 365 shared-mailbox provider, reliable dispatch feedback and bounce integration |
| Public UI | Indicative business-proposal screens | TR review, EAM scope/onboarding, client token pages and hardened gateway |
| Workbench PIF | Separate gateway/UI prototype with file storage and simulated email | Deliberate routing migration to this domain service; no dual writers or assumed data parity |
| Broker | RabbitMQ used by the platform; dev deployment can be ephemeral | Production persistence/replication, extraction isolation and capacity tests |

The inspected Notification Service contract has no completed delivery-result
event. Its historical replay descriptions are superseded by newer platform
decisions; this design does not restore the retired broker-replay UI. Operators
use existing workflow incident/recovery controls and explicitly authorized
delivery/manual recovery paths.

## Delivery sequence and acceptance gates

1. Build the source importer, structured parser, rich extraction schema and
   private labels. Keep the real 100 MSG samples outside Git. Start with a varied
   development subset and preserve grouped validation/holdout samples.
2. Add Sonnet 5 using synthetic capability checks, then run the controlled
   historical benchmark. Review critical unflagged errors and agree PWM accuracy
   thresholds before final holdout use. The offline runner cannot send email or
   create live cases.
3. Build trusted Graph intake, source capture, durable receipts, RabbitMQ
   extraction dispatch and case-start reconciliation. Run initially in capture/
   draft mode. Live sending requires the following gates too.
4. Implement scoped TR/ops review, pinned preview/Submit and the public gateway
   identity boundary. Verify cross-client/TR/EAM access denial and edit races.
5. Extend Notification Service for Microsoft 365 delivery, immutable notice
   records and bounce/reconciliation handling. Confirm sandbox/allowlist controls,
   shared-mailbox sender and Sent Items evidence before a small TR pilot.
6. Add EAM and client acceptance, durable timers, reports, escalation/manual
   evidence and late acceptance. Test link scanners, reuse/expiry, bulk scope,
   reminder races, business holidays and mixed-client orders.
7. Load-test the 100/second burst envelope with duplicates, spoofed calls,
   oversized/unsupported inputs, an authorized-sender flood and dependency
   failures. Test callback capacity separately from simulated mail discovery and
   eligible extraction. Do not spam the live Microsoft tenant for load testing.
8. Rehearse restore and outage catch-up, agree operating limits and support
   runbooks, then widen the pilot using measured correction/latency/delivery and
   acceptance outcomes.

## Decisions still needed

| Decision | Why it matters |
| --- | --- |
| Maximum burst duration, normal valid-order rate and review-latency target | Backlog, quota, storage and recovery sizing |
| Approved register source and TR/ops/EAM mappings | Identity authorization and recipient correctness |
| Tenant, mailbox/folders, cutover, credential and transport trust | Safe Graph intake and shared-mailbox sending |
| Production VPC/ROSA ingress, namespaces, IAM, object storage and broker ownership | Deployable security/network and availability configuration |
| PWM product fields and extraction release thresholds | Supported products and measurable quality |
| Business-day calendar, cut-off, reminder schedule and day-count rule | Correct five-business-day deadlines |
| EAM-or-client satisfaction rule and token/reissue expiry | Correct attribution and late-acceptance behavior |
| Minimal client-page disclosure versus full-PIF wording | Resolve the proposal's body/appendix conflict |
| Invalid address in a multi-client order and desk-dispatch policy | Safe partial/manual processing |
| Retention, original records, manual evidence, RPO/RTO and escalation owners | Audit, operations and disaster recovery |

These are open configuration/business inputs, not reasons to delay the isolated
extraction implementation. No sibling repository, application behavior, cloud
resource or tenant setting has been changed by this architecture document.
