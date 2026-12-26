# Microsoft 365 intake and private networking

Recommended design for the PIF pilot, 23 October 2026.

The [overall PIF architecture](pif-architecture.md) is the design authority for
the full lifecycle. The confirmed capacity target is short incoming/spam bursts
of 100 emails/second. This is separate from the valid-order extraction rate;
maximum burst duration and review-latency targets remain open.

Run `pif-service` in private VPC subnets and expose one dedicated Graph webhook
through an internet-facing HTTPS Application Load Balancer protected by AWS WAF.
The webhook persists notifications in PostgreSQL; background workers retrieve
emails through controlled outbound Graph access and apply local intake checks.
For live extraction, reuse the existing RabbitMQ infrastructure for a dedicated
PIF extraction queue, publishing through the transactional outbox. Workers call
Sonnet 5 through a Bedrock Runtime VPC endpoint. The offline backtest does not
require a broker.

The mailbox provider and private VPC requirement are confirmed. The exact
mailbox/folder, tenant application identity, accepted senders, client-register
source, ingress integration and organization egress policy remain configuration
decisions. The topology is a design recommendation, not a statement that
infrastructure or tenant settings have already been provisioned.

## Recommended network topology

```mermaid
flowchart LR
    TR[TR or authorized ops] --> EX[Microsoft 365 PIF mailbox]
    EX -->|Graph notification| ALB[Public HTTPS ALB protected by WAF]
    subgraph VPC[Private AWS VPC]
        PIF[PIF service in private subnets]
        EG[Controlled HTTPS egress]
        DB[Private PostgreSQL and internal services]
        EP[Bedrock Runtime interface endpoint]
        ALB -->|Only the Graph webhook route| PIF
        PIF --> EG
        PIF --> DB
        PIF --> EP
    end
    EG -->|Outbound Graph reads| EX
    EG -->|Outbound token requests| EN[Microsoft Entra]
    EP --> BR[Bedrock Sonnet 5]
```

The public ALB is the ingress edge; the PIF pods have private addresses. AWS WAF
inspects requests to the associated load balancer and does not itself publish
a service. Use the cluster's supported ALB/ingress target integration to reach
the private workload. Match an approved webhook hostname, exact path and POST
method, with a fixed rejection response for all other public requests.
[AWS WAF architecture](https://docs.aws.amazon.com/waf/latest/developerguide/how-aws-waf-works.html),
[ALB routing conditions](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/rule-condition-types.html)

Only the callback is internet-addressable through that edge. Review, edit,
Submit, intake queries, Swagger and actuator endpoints retain internal access
through their existing gateway. Security groups and cluster network policy allow
the backend port only from the approved ingress and internal callers. Preserve
the existing trusted gateway boundary for business APIs.

Graph message retrieval and token acquisition are initiated outbound by PIF.
A public NAT gateway or existing corporate egress path can support these
connections from private subnets. NAT itself does not enforce destination
allowlists; use the organization's egress firewall or gateway for that restriction.
[AWS NAT gateway behavior](https://docs.aws.amazon.com/vpc/latest/userguide/vpc-nat-gateway.html)

Allow Graph and Entra token endpoints, plus tested required identity dependencies,
over TLS 443. Keep the destination policy maintained as endpoint requirements
change. This is public Microsoft API access through controlled egress, not an
AWS private connection to the Microsoft mailbox.
[Microsoft 365 endpoint guidance](https://learn.microsoft.com/en-us/microsoft-365/enterprise/managing-office-365-endpoints?view=o365-worldwide)

Create `com.amazonaws.ap-southeast-1.bedrock-runtime` with private DNS and an
endpoint security group allowing TLS only from the intended workload. Restrict
the endpoint policy and workload IAM role to approved inference operations and
model resources. Bedrock calls then use the private endpoint without a NAT path.
Network privacy is separate from the chosen model's processing-region policy;
retain the extraction design's prohibition on unapproved cross-region fallback.
[AWS Bedrock PrivateLink](https://docs.aws.amazon.com/bedrock/latest/userguide/vpc-interface-endpoints.html)

Provide private access to any required AWS credential, secret and logging
services as appropriate to the cluster identity mechanism. Database, broker,
workflow and register calls stay on approved internal routes. The later public
TR/client application remains a separately controlled application boundary.

## Dedicated Graph webhook

Proposed route: `POST /api/v1/webhooks/microsoft-graph`. The actual public hostname
is deployment configuration. Use the same route for resource and lifecycle
notifications, so no second public lifecycle API is required. Microsoft allows
the lifecycle notification URL to equal the resource notification URL.
[Graph lifecycle notifications](https://learn.microsoft.com/en-us/graph/change-notifications-lifecycle-events)

Subscribe to new messages in the selected mailbox/folder, using basic change
notifications that contain resource identifiers. PIF still fetches MIME over
Graph after receiving a notification; the callback is not the original email.
Create subscriptions with immutable ID preference and retain the mailbox/folder,
tenant, subscription ID, expiry and a high-entropy per-subscription `clientState`
in the private store. Rotate and protect that secret as a credential.

The controller has two small responsibilities:

1. Handle Microsoft's subscription-validation POST by returning the URL-decoded
   `validationToken` as `text/plain`, status 200, within ten seconds. This is a
   URL-ownership handshake and does not authorize business actions.
2. For delivery POSTs, validate each batched notification against the known
   subscription, tenant, expected mailbox/resource and `clientState`, then commit
   a durable mailbox/folder synchronization signal before returning 202. Target
   completion within three seconds; if persistence fails, return 5xx for retry.
   Fetching an email and invoking Bedrock happen outside this HTTP request.

These response rules and client-state checks follow Microsoft's webhook
protocol. [Graph webhook delivery](https://learn.microsoft.com/en-us/graph/change-notifications-delivery-webhooks)

Application authorization is independent of WAF. Do not accept a caller-supplied
`X-Actor` as identity on this endpoint or make business API authentication
optional. Basic Graph notifications use subscription/client-state validation;
do not assume they arrive with the application's usual bearer token. Reject
unknown subscriptions/resources without generating order work, and do not log
the secret or entire request body. Never fetch an arbitrary resource URL supplied
by the caller: construct Graph requests from the configured mailbox and validated
message identifier.

Use WAF for exact route/method restrictions, request-size limits, rate protection
and applicable managed rules. Microsoft documents published source ranges for
additional inbound filtering; maintain those ranges if IP restrictions are used.
An IP allowlist complements the controller checks. Configure this machine endpoint
without CAPTCHA, browser challenges or interactive login redirects, including
its validation requests. Review rule ordering so an early Allow does not bypass
the intended rate/managed protections.

Persisted notification work uses repository-based claims and leases across
replicas. Coalesce resource notifications for a mailbox/folder into one pending
synchronization signal; the worker discovers changes through the saved delta
cursor. Use a generation counter or equivalent compare-and-set protocol so a
notification arriving during a sync leaves more work pending. Do not clear a
new signal when finishing an older generation. Keep lifecycle events distinct.
Deliveries can repeat: deduplicate source receipt/extraction work using the
established message identity. A notification acknowledges a change, not
permission to send a PIF.

Use the existing PostgreSQL infrastructure for a small durable notification-inbox
table and jobs; API Gateway, Lambda and SQS are not required for this topology.
The live extraction queue choice below reuses the existing RabbitMQ broker.
Keep notification capture independent of Bedrock availability. A PIF/database
outage affects webhook receipt, so configure expiry renewal, lifecycle handling,
monitoring and delta reconciliation to recover missed messages. Keeping the
receiver inside PIF trades a separate buffering service for fewer deployments.

Suggested components are `GraphWebhookController`, `GraphSubscriptionManager`,
`GraphNotificationRepository` and `GraphIntakeWorker`. Only repository classes
contain SQL. The narrow callback has its own Graph trust checks; all existing
business APIs retain their current gateway-only access.

## Queue choice

A durable work queue is required to separate receipt from slow inference. A
separate broker is not technically required: the earlier PostgreSQL-only design
remains a viable pilot option. However, this repository already integrates with
RabbitMQ and has a transactional outbox, so reusing that infrastructure is the
recommended live design. This is a new PIF queue and consumer, not a new messaging
platform or a replacement for the workflow queues.

The stages are:

1. The webhook commits the coalesced mailbox sync signal and returns promptly.
2. Graph synchronization discovers mail and applies the intake gates.
3. For an eligible candidate, commit its extraction job and an outbox message in
   one transaction. The outbox dispatcher publishes a job reference to a dedicated
   extraction queue with publisher confirmation. Full email/client content stays
   in the private service store.
4. An extraction consumer claims the referenced job and runs the version-pinned
   extraction with bounded concurrency. It commits the result and audit history
   before acknowledging delivery. Redelivery uses the persisted job identity and
   state to avoid applying duplicate results.

Publisher confirms and consumer acknowledgements cover different delivery steps;
neither provides exactly-once business processing. Keep job idempotency and
duplicate handling even with a broker. A crash after an inference response but
before result persistence can still require another paid call.
[RabbitMQ delivery guarantees](https://www.rabbitmq.com/docs/confirms)

Use bounded prefetch, controlled retry scheduling and a separately monitored
terminal-failure queue. Persist retry eligibility and terminal job outcomes;
avoid immediate requeue loops and preserve the outbox rule for outgoing retry
messages. Restrict new broker permissions and queue bindings to the relevant PIF
producer/consumer. Do not put extraction messages on `pif.tasks`, which has the
existing Workflow Service producer contract.

PostgreSQL remains the source of truth for receipts, extraction runs, decisions
and job status. RabbitMQ dispatches eligible work to available workers. Retain
the mailbox generation counter/cursor for synchronization and job fencing/version
checks for concurrent or stale deliveries. All replicas share the same inference
budget; broker delivery does not increase Bedrock capacity or filter spam.

Monitor backlog and storage capacity separately from the existing workflow and
notification queues so extraction bursts cannot exhaust their resources. The
existing broker's capacity and availability still need validation. This design
does not establish that its current deployment can absorb a particular burst.

The historical 100-email runner can execute the same extraction core directly
with checkpointing and bounded concurrency. It does not publish live extraction,
workflow or notification messages.

## Bursts and spam controls

The direct webhook topology can support horizontal replicas and background
processing, but its throughput has not been measured. Public ingress, Graph
retrieval, database writes and Bedrock inference have separate limits. Increasing
PIF replicas alone does not increase a Graph or Bedrock account quota.
Test 100 callback requests/second as well as 100 simulated incoming emails/second;
batching and redelivery mean these rates are not interchangeable. The overall
architecture records the relevant Microsoft limits and the proposed test envelope.

Distinguish two traffic sources:

| Source | Primary control |
| --- | --- |
| Internet requests forged against the callback | WAF restrictions, bounded request parsing and application notification validation |
| Spam sent to the real mailbox, causing genuine Graph notifications | Microsoft 365 protection and transport rules, narrow intake scope and service-side business filters |

Use Microsoft 365's built-in anti-spam, phishing and malware protection, with
Exchange transport policy accepting the intended authenticated TR/ops submission
path. Route eligible messages to the subscribed intake folder; exclude Junk,
quarantine and unrelated mailbox traffic. Test rule ordering so routing cannot
bypass protection. Sender eligibility is a business restriction, not an instruction
to add broad anti-spam bypasses for company domains.
[Microsoft anti-spam protection](https://learn.microsoft.com/en-us/defender-office-365/anti-spam-protection-about)

WAF protects HTTP capacity, but cannot identify mailbox spam from a genuine
Graph notification. Avoid an aggressive per-source-IP cap: many legitimate
notifications can arrive through shared Microsoft delivery infrastructure.
Tune limits against measured Graph request bursts and batch sizes. A WAF limit
is an approximate protection envelope, not the exact business rate or AI budget.
[AWS WAF rate-based rules](https://docs.aws.amazon.com/waf/latest/developerguide/waf-rule-statement-type-rate-based.html)

The callback performs bounded validation and a short database transaction only.
Coalescing means a burst of notifications does not require a Bedrock call or
one pending extraction task for every callback. Delta retrieval still accounts
for individual messages, applying metadata checks before fetching full MIME and
queuing extraction only after the intake gates pass. Reconciliation and live
notifications share the same receipt keys.

Reserve request-handling and database capacity for notification capture and
business APIs. Run Graph retrieval and inference on separate bounded worker
executors, with database leases and small claim batches. Set global concurrency
and token budgets across all replicas rather than only a per-pod semaphore.
Pause or delay workers when dependencies throttle, honoring Graph Retry-After
and the Bedrock quota/retry policy. Pending jobs stay durable.
[Microsoft Graph throttling](https://learn.microsoft.com/en-us/graph/throttling),
[Bedrock quotas](https://docs.aws.amazon.com/bedrock/latest/userguide/quotas.html)

Protect against an authorized account flooding the mailbox too. Add per-sender
candidate-rate limits, input-size/output-token caps and a global inference budget.
A limit breach holds affected candidates for review and raises an operational
alert; it does not delete the instruction or mark it processed. Record repeated
failure/poison-input outcomes and apply bounded retries to avoid a hot loop.
Keep subscription renewal and recovery work available during extraction pauses.

Track webhook acknowledgement latency and failures, delta lag, oldest pending job,
queue depth, database utilization, sender rejection/hold rates, Graph throttles,
Bedrock usage and estimated spend. Alert on increasing lag and abnormal eligible
traffic, not only CPU. Autoscaling is bounded by database connection/storage
capacity and external quotas; finite retention and recovery policies remain
necessary even with durable storage.

Before a capacity claim, load-test the endpoint with synthetic batched and
duplicate notifications, replay a proposed 10,000-message burst through the
simulated retrieval/filter path, and test slow/unavailable Graph, Bedrock and
database dependencies. Include a flood from an otherwise authorized sender.
Verify prompt acknowledgement after persistence, no duplicate order/inference
jobs, retained pending work, bounded model usage and healthy internal review APIs.
The burst size is a proposed test scenario, not a demonstrated service capacity.

## Mailbox and application authorization

Prefer one dedicated PIF shared mailbox. This establishes a clear business
destination while keeping the app away from unrelated staff inboxes. If an
existing mailbox must be shared with other work, designate an intake folder;
mailbox rules may route eligible messages there. Exchange transport rules handle
delivery trust and eligibility markers; a mailbox rule handles folder placement.
Folder placement alone never proves authorization.

Use an Entra application identity for background access with a certificate or
supported workload federation. Keep credentials in the controlled secret
mechanism, with rotation, rather than in source or container images.
[Microsoft client credentials flow](https://learn.microsoft.com/en-us/entra/identity-platform/v2-oauth2-client-creds-grant-flow)

Grant read access to the PIF mailbox using Exchange Online Application RBAC,
for example the scoped `Application Mail.Read` role. Test that the app can read
the intended mailbox and cannot read an unrelated mailbox. Application RBAC
scopes mailboxes, not individual folders; the folder setting narrows application
behavior. Audit independent Entra grants because unscoped permissions are
additive and can defeat the intended mailbox restriction. Intake does not need
mail sending or mailbox write privileges.
[Exchange application RBAC](https://learn.microsoft.com/en-us/exchange/permissions-exo/application-rbac)

## Filters applied before Bedrock

| Gate | Decision | Result when the gate fails |
| --- | --- | --- |
| Business destination | Message delivered to the designated PIF mailbox and configured intake folder | Outside intake scope |
| Trusted sender | Approved authenticated internal submission, with sender mapped to an active TR or authorized ops identity | Set aside with a safe rejection code; no inference |
| Duplicate and system traffic | Receipt has not already been captured; message is not a bounce, automatic reply or the system's own notification | Duplicate receipt is reused; system traffic goes to its own handler |
| Order relevance | Message is a plausible new structured-product instruction; related amendments are identified separately | Clearly unrelated mail is excluded; uncertain intent is held for review |
| Client scope | Client references resolve uniquely to the sender's permitted client scope | Held for local resolution; no live inference |
| Input readiness | Material content is readable and supported; payload is prepared and identifying details are masked | Held with an input-coverage issue |

Each decision is persisted with a filter version and reason code. Do not delete
or silently discard held instructions. Surface them in an intake-review queue
and provide an audited path to correct routing or resolve missing identity.

### Establish sender trust in Microsoft 365

Configure Exchange to validate the internal submission path and destination.
An approved transport rule can stamp an eligibility marker after removing any
pre-existing copy of that marker. Restrict connectors and rule administration so
an external sender cannot manufacture the trusted path. A tenant administrator
must establish which transport signals prove authenticated internal submission;
checking a visible company-domain From address is insufficient.

Recheck the sender against the TR/ops register in PIF, including aliases and
explicit delegation rules. Distinguish From, actual sender and an ops user
acting for a TR. Forwarded issuer text identifies the quote, not the submitter.
Membership of an approved mail-enabled group may provide a coarse transport
filter, while the service's register supplies business scope.
[Exchange transport rule conditions](https://learn.microsoft.com/en-us/exchange/security-and-compliance/mail-flow-rules/conditions-and-exceptions)

`SenderCheck` trusts only the topmost `Authentication-Results` header (the
receiving server's own; headers the sender wrote sit below it) and requires
`dmarc=pass` with `header.from` equal to the From domain. An SPF or DKIM pass
alone no longer counts, since an unrelated domain can authenticate its own mail.
`PIF_TRUSTED_AUTHENTICATION_SERVERS` pins the authserv-id where the receiving
server writes one; Exchange Online writes none. Still open for the Graph adapter:
mail between mailboxes of the same tenant may carry no DMARC result at all, so
internal TR mail needs Exchange's own internal-sender assertion (to be confirmed
with the messaging team) rather than this header. Do not use a free-form marker
or a model classification as the sole proof of authorization.

### Keep relevance filtering tolerant

The dedicated mailbox is the main indication that an authorized sender intends
an order. Product vocabulary, quote references, table labels and allocation
lines help classify content, but do not require a rigid subject/body template
or a complete set of trade fields. Missing mandatory terms belong in extraction
and review; they should not make an otherwise legitimate instruction disappear.

Recognize bounces and automatic responses using message type and headers as
well as sender information. Route delivery failures to delivery tracking, not
trade extraction. Do not reject every `RE:` or `FW:` email: it can contain the
actual instruction, a revised quote or an amendment. Uncertain applicability,
amendments and cancellations need explicit handling rather than being merged
into an existing trade automatically.

This first relevance gate is deterministic. Tune its coverage against the
sample corpus, and report false holds/exclusions. A separate model call to decide
whether every mailbox item is relevant would itself send those messages for
inference and bypass the purpose of the local filter.

## Retrieve and reconcile with Graph

Webhook notifications trigger normal intake immediately. Retain a configurable
periodic delta reconciliation job as a recovery mechanism, sharing the same
durable receipt boundary so it does not duplicate order work. Use a folder delta
query with a narrow metadata selection:

```http
GET https://graph.microsoft.com/v1.0/users/{mailbox-id}/mailFolders/{folder-id}/messages/delta?$select=id,internetMessageId,from,sender,subject,receivedDateTime,isDraft,hasAttachments
Prefer: IdType="ImmutableId"
```

Follow each returned next-link and persist the completed delta-link per
mailbox/folder. Graph delta tracking is per folder, and supports incremental
additions, changes and deletions. These are synchronization events, not automatic
instructions to rerun extraction. Use application paths under `/users`, rather
than the delegated-user `/me` path.
[Graph message delta API](https://learn.microsoft.com/en-us/graph/api/message-delta?view=graph-rest-1.0)

Graph's message delta API has limited filters: received-date comparisons are
supported, but arbitrary sender/subject search predicates are not. Apply our
sender and intent gates in the service after metadata retrieval. Configure an
explicit cutover date/bootstrap policy so enabling live intake does not submit
the historical mailbox backlog automatically. On invalid/expired delta state,
resynchronize under that policy using stored receipt identities.
[Graph delta query behavior](https://learn.microsoft.com/en-us/graph/delta-query-messages)

For candidates that pass metadata checks, fetch MIME and inspect trusted headers,
body and attachment metadata locally. Graph supplies MIME using
`GET /users/{mailbox-id}/messages/{message-id}/$value`; live ingestion therefore
uses the MIME adapter, while the historical corpus uses the MSG adapter.
[Graph message retrieval](https://learn.microsoft.com/en-us/graph/api/message-get?view=graph-rest-1.0)

Store the mailbox ID and immutable Graph message ID as the source receipt key.
Request immutable IDs on every applicable Graph request; they remain stable
across folder moves within the same mailbox. Preserve Internet Message-ID and
the content hash for the existing business deduplication rule. A reused
Message-ID with different content is an anomaly to investigate, not a duplicate
to silently drop.
[Graph immutable identifiers](https://learn.microsoft.com/en-us/graph/outlook-immutable-id)

Commit candidate raw content, receipt and durable extraction job before advancing
the page checkpoint. Non-candidates also get a durable decision before advancing.
If fetch/persistence fails, retain the previous checkpoint and retry safely using
unique receipt keys. If the source is deleted before capture, record an incident;
the intake folder needs an agreed retention/operating policy. Do not equate read
state with processing state, and do not mark messages read or move them merely
to acknowledge capture. This supports read-only mailbox permissions.

Claim the folder synchronization lease in PostgreSQL so multiple replicas do not
race its cursor. Separate this short-lived intake coordination from the existing
extraction-job leases. Respect Graph throttling and Retry-After. Once receipt is
durable, a Bedrock outage delays the internal queue and does not force repeated
mail downloads.

The existing `OrderMailbox.unread/markRead` interface fits Mailpit, but must not
be copied into Graph intake as the durable processing contract. Introduce a
notification-driven reader, checkpoint-based reconciliation and a shared durable
receipt boundary. Outbound-only delta polling remains a supported option where
the organization does not permit a public webhook edge.

## When a separate connector is preferable

| Design | Benefit | Added responsibility |
| --- | --- | --- |
| WAF-protected ALB to the private PIF callback | One PIF deployment and database; immediate event-triggered intake | Narrow public route, Graph validation, durable receipt and subscription management |
| Outbound-only Graph delta polling | Private service with no public callback | Polling latency, cursor management and controlled Graph/Entra egress |
| Isolated PIF plus a Microsoft 365 connector | Extraction worker has no internet route or Microsoft mailbox credentials | Another deployment, identity, handoff contract, delivery recovery and monitoring |

Use the separate connector when organizational policy requires zero internet
egress from processing workloads or when a reusable mailbox-ingestion platform
already exists. Put the connector in an approved integration zone. It polls
Graph and publishes an intake reference plus authenticated sender provenance;
large MIME content goes to an encrypted private object store. The isolated
worker consumes references through private service endpoints and repeats its
business checks. Sender provenance needs a defined trust contract; a copied
From address does not transfer transport authentication.

For an AWS implementation, S3 and SQS can form this boundary, with policies
restricted to the connector and worker. That is an optional new integration
boundary, not a change to the existing RabbitMQ workflow-task contracts.

## Implementation boundary

This document updates the design only. Before live implementation, agree the
mailbox/folder and cutover policy, trusted submission/delegation rules, app RBAC
scope, credential mechanism, callback hostname and ingress/egress rules.
Establish the Bedrock endpoint and permitted model routing in the owning
infrastructure configuration. No Exchange rules, tenant permissions, VPC
resources, application endpoints or deployment values have been changed as part
of this design update.
