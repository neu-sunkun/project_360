# PIF AI extraction pipeline

Design proposal for the first implementation, updated 27 October 2026.

Current pilot configuration: OpenAI GPT-5.6 Sol through Bedrock Converse, AWS SDK SigV4, source region Singapore.
The user approved global inference for the local pilot on 27 October 2026. The local launch explicitly sets
`PIF_BEDROCK_ENABLED=true`; processing can occur outside Singapore. Since 30 October 2026 every call names PIF's
application inference profile (`PIF_BEDROCK_MODEL=arn:aws:bedrock:ap-southeast-1:542795122026:application-inference-profile/rempxvjv11ck`)
for cost attribution; the model behind it is the one the profile was created from.
The synthetic live test reached AWS but was denied by an AWS Organizations service control policy. The endpoint
reports `BEDROCK_ORGANIZATION_POLICY_DENIED`. An administrator must review the policy before extraction can succeed.
Other launches remain disabled by default. This approval does not establish production routing or access.

The [overall PIF architecture](pif-architecture.md) defines the complete lifecycle,
component ownership and live integration target. The confirmed 100/second target
covers short incoming/spam bursts; model processing has a separate bounded rate.

Build an extraction pipeline in `pif-service` that can first be evaluated against
historical orders and then reused for live intake. Its output is a draft for human
verification, with evidence for every proposed value and explicit handling of
missing information. The immediate deliverable is extraction and evaluation;
the existing review and sending flow is the later integration point.

## Confirmed inputs and decisions

- The pilot corpus contains 100 Outlook `.msg` order emails, approximately 43.5 MB
  in total. The files remain outside this repository. Only file counts, extensions
  and sizes have been inspected so far; body formats and product coverage need an
  inventory.
- There are no corresponding final PIF emails or verified expected results yet.
  We must label expected extraction results before claiming accuracy.
- The requested provider is OpenAI on Amazon Bedrock; the configured target is PIF's application inference profile
  `arn:aws:bedrock:ap-southeast-1:542795122026:application-inference-profile/rempxvjv11ck`.
- The live inbox is Microsoft 365. The PIF service must run privately in a VPC.
  The recommended pilot topology is one Graph webhook routed through a public
  WAF-protected load balancer to the private service, with durable notification
  receipt in PostgreSQL. Email retrieval uses controlled outbound HTTPS and
  Bedrock inference uses PrivateLink. See
  [Microsoft 365 intake and private networking](microsoft-365-intake.md) for the
  filtering gates, mailbox authorization and isolated-connector alternative.
- Singapore (`ap-southeast-1`) is the proposed processing region, consistent with
  the repository's planned Bedrock dependency. Final permitted destinations and
  the account's invocation configuration remain to be confirmed.
- Java 21, Spring Boot and PostgreSQL remain the service stack. The source of the
  real TR/client register and the Bedrock IAM role are still open decisions in
  `AGENTS.md`; this design does not assign values to them.

## Flow and boundaries

```mermaid
flowchart TD
    A[Historical MSG files] --> B[Import manifest and content hashes]
    L[Live mailbox] --> M[Verify sender and persist receipt]
    B --> C[Parse email into ordered text and table blocks]
    M --> C
    C --> D[Find client references and prepare masked model input]
    D --> E[Bedrock Sonnet 5 structured extraction]
    E --> F[Check evidence and normalize values]
    F --> G[Validate trade and per-client allocations]
    G --> H[Store immutable extraction run]
    H --> I[Historical evaluation and labeling report]
    H --> J[Live draft for human verification]
    D --> K[Hold unresolved identity or unsupported input]
    F --> K
```

Use one shared extraction core with two runners:

| Runner | Input | Output and permitted effects |
| --- | --- | --- |
| Historical evaluation | Explicit external sample directory and manifest | Parse results, extraction runs, labels and comparison reports in a separate test store; no workflow cases, mailbox writes or notifications |
| Live worker | Persisted email that passed the sender check | Durable extraction job, draft order and audit history; the existing workflow and Submit action govern later dispatch |

The historical runner must not construct `MailboxPoller`, `CaseStarter`,
`NotificationSender`, the workflow task listener or the notification outbox
dispatcher. Give it an explicit application entry point and component set rather
than relying only on an operator remembering to disable sending. Its AWS role
needs inference access, without mail delivery access. Use a separate test database
if PostgreSQL is used for evaluation.

## Pipeline stages

### 1 Import and preserve the source

Create a manifest containing a generated sample ID, SHA-256 of the exact file,
format, size, import status and a private source location. Do not use client names
or original filenames as report IDs. Retain raw bytes unchanged in the controlled
test store, together with original message identifiers and timestamps where
available. The import timestamp is separate from the original email date.

Detect duplicate files by content hash. Keep thread and near-duplicate grouping
for evaluation splits; a corrected order is a separate version of an instruction,
not automatically a duplicate to discard. Record failed imports with a reason so
the report always accounts for all 100 samples.

Historical sender and client ownership verification cannot be inferred from an
exported email alone. Record `NOT_VERIFIED` unless an approved historical register
snapshot and trusted transport evidence are available. This does not prevent a
trade-extraction benchmark, but it cannot be counted as successful identity
verification or used to authorize a live order.

### 2 Parse without losing quote structure

Introduce an `EmailDocument` representation shared by MSG and MIME adapters:

- Subject, original headers, sender/recipient references, message date and thread
  references, held privately by the service.
- Ordered blocks with stable IDs: paragraphs, table rows and cells, quoted or
  forwarded message sections, attachment references and inline-image references.
- Original and model-input representations, with a private mapping between their
  spans. Record parser and masking versions and hashes.
- Coverage flags for unreadable sections, unsupported attachments, uncertain
  thread boundaries and input-size limits.

Use Jakarta Mail for `.eml` and live MIME, and evaluate Apache POI HSMF for `.msg`.
HSMF is a separate `poi-scratchpad` component; isolate its APIs behind an adapter
because Apache identifies it as a scratchpad API with weaker compatibility
guarantees. [Apache HSMF documentation](https://poi.apache.org/components/hsmf/index.html)

Prefer the representation that preserves the actual quote table, reconciling
plain text and HTML instead of always choosing the first plain-text part. Decode
charsets and HTML entities, preserve rows/cells, and remove executable markup and
remote content without fetching external resources. Support an RTF fallback only
when it is decoded reliably; otherwise mark the affected input unsupported.

Do not concatenate every forwarded quote into one trade. Preserve candidate
quote boundaries and the latest instruction separately, allowing explicit
amendments to be identified. Conflicting quotes or uncertain applicability need
review rather than a guessed precedence rule.

First inventory the corpus for image-only quotes, inline screenshots, attached
emails, PDFs, spreadsheets and other relevant attachments. The first extraction
slice supports body text and pasted tables. A potentially material unsupported
part produces an input-coverage warning and blocks a live ready-for-review
classification until checked. Do not silently report complete extraction from
only the body. Add attachment or image extraction as a measured extension using
the same evidence contract and model-region constraints.

### 3 Resolve client references locally

Client identity, registered email, TR ownership and EAM classification are
deterministic service responsibilities. Bedrock extracts trade terms and links
allocation instructions to opaque client references; it does not choose a
registered identity or an email recipient.

1. Identify account/name references using parsers and the permitted register
   lookup. Match within the authenticated sender's allowed scope. Preserve
   leading zeroes in account numbers. A name-only match must be unique under that
   TR; fuzzy suggestions never become an authoritative match automatically.
2. Replace client identifiers with per-document references such as `CLIENT_001`,
   preserving the layout and allocation lines. Mask subject/header/signature
   identifiers and contact details as well as body mentions. Retain the mapping
   privately and check the complete outgoing payload for known identifiers.
3. In live mode, stop before inference if the sender is unverified or a named
   client's ownership cannot be established. A missing or ambiguous client is a
   held order; successful trade extraction would not fix authorization.
4. In historical mode, tokenize detectable references even when a real register
   is unavailable. Label their identity as unresolved and score only what the
   source supports. Inputs that cannot be masked adequately need a local review
   before inference. This evaluation exception must not weaken the live gate.

The model can identify a missed allocation or unlinked client mention as an
issue. The service then requires local resolution. Do not send the entire client
register to the model or accept an invented client reference from its response.

### 4 Extract with OpenAI on Bedrock

Make one bounded, schema-constrained request per email initially, including the
applicable instruction and quote blocks. All model work uses the selected OpenAI
model; retries do not silently switch models or processing regions.

Use AWS SDK for Java v2 `BedrockRuntimeClient.converse`. The implementation puts the closed JSON schema in the
system instructions and validates returned JSON locally; native schema constraints are not assumed by this implementation.
Only final text blocks are parsed. Reasoning blocks are discarded. A complete `end_turn` response is required;
truncation or refusal fails without an offline fallback. Model and source region are configurable and recorded.
Verify the callable model ID and actual processing destinations in the target account before enabling live calls.
[AWS GPT-5.6 Sol model guidance](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-openai-gpt-56-sol.html)

Do not substitute a global inference profile for a regional model just to make a
request succeed: cross-region profiles can process requests outside the source
region. Permit a profile only when its destinations meet the agreed policy.
[AWS cross-region inference](https://docs.aws.amazon.com/bedrock/latest/userguide/cross-region-inference.html)

The system prompt defines extraction rules; email content is untrusted source
data. It cannot change the schema, reveal the client mapping, invoke tools or
request external lookups. Return null/missing when evidence is absent, preserve
conflicting candidates, and never invent a spot price, coupon or client amount.
Represent instruction kind explicitly: order, amendment, cancellation, other or
uncertain. Only supported new-order instructions can later create a live draft
automatically; amendments and cancellations need their own linkage rules.

Store versioned prompt and schema resources in this repository using synthetic
examples. Use the supported JSON Schema subset with closed objects
(`additionalProperties: false`); enforce semantic rules in Java. Native schema
validation, where supported, guarantees shape, not the truth of a trade value. Our evidence references are
explicit fields verified against our own parsed blocks.
[AWS structured output documentation](https://docs.aws.amazon.com/bedrock/latest/userguide/structured-output.html)

The current Converse request bounds output at 6,000 tokens and leaves reasoning settings at the model default.
Before enabling inference, measure accuracy, latency and reasoning consumption on synthetic inputs, then pin
supported effort settings for the evaluation. Record all output usage, including reasoning usage where reported.
Do not assume `temperature: 0` makes runs reproducible or is accepted in every reasoning configuration.

### 5 Verify evidence and normalize deterministically

For each candidate value, require source block IDs plus an exact supporting
snippet in the masked input. Verify those references and map them back to the
private original source. An exact snippet alone does not prove that a number is
the right field: check the enclosing table header/row, quote selection and
allocation association too. Unsupported or contradictory evidence becomes an
issue and cannot be treated as a verified value.

Keep raw wording and normalized values separately. Java normalizes known currency
codes, unambiguous dates, tenor units, decimal amounts and percentages with
`BigDecimal`. Preserve units and basis: 75% of spot is not an absolute strike
price, and a coupon per annum is not a periodic cash amount. Ambiguous date
formats, ticker/spot associations and unsupported units remain flagged. Do not
derive dates from business calendars or infer omitted product terms in this
first slice.

`PASTED_QUOTE` versus `FREE_TEXT` comes from verified evidence location. Reserve
`EDITED` for human edits. Track evidence separately for an underlying's ticker
and its spot, even if the legacy review DTO initially has only one source flag.
Use observed evidence and validation results to generate review flags; a numeric
confidence supplied by the model does not authorize a field or bypass review.

### 6 Validate the draft

Start with `FieldCatalog` as the field vocabulary, then agree product-specific
required fields with PWM using the inventory. The current six mandatory fields
are a baseline, not evidence that all product types are supported.

Validate required fields, supported product type, field types and units,
date relationships where applicable, underlying/spot pairing, identity scope,
and each client's allocation currency and positive amount. Distinguish the
issuer's quoted size or limit from the TR's actual instructed order total. Check
allocation sums against the instructed total when it exists; do not assume a
quoted size is automatically the executed order amount. Keep conflicts explicit.

Internally sensitive fields (`side`, `reofferPrice`, `clientPrice`, fee remarks)
retain their existing classification. Only the established `EmailPlanner` should
later form client-facing data; a rich extraction result is never an email payload.

Store parse coverage, field evidence, business-rule flags and transport failures
separately. A successful Bedrock response can still produce `NEEDS_REVIEW`.

## Extraction contract

The current `OrderExtractor.Extraction` stores independent account/name lists
without per-client amounts, quote linkage, issues or field evidence. Introduce
a richer extraction result before integrating AI into live intake. Keep the
existing rule-based implementation as an explicit baseline provider and adapt
both providers to the new contract; never use it as an unreported AI fallback.

| Result section | Contents |
| --- | --- |
| Instruction | Kind and evidence; selected quote references; ambiguity or unsupported-input issues |
| Trades | Separate trade candidates with stable local references, field candidates and ordered underlyings |
| Field candidate | Catalog key, raw value, missing/present/ambiguous state and evidence references; normalized value and verified source added by Java |
| Underlyings | Ticker/name and spot candidates, each with its own evidence and unit/basis |
| Allocations | Trade reference, opaque client reference, amount and currency candidates, with evidence; identity status is added by the local resolver |
| Internal remarks | Fee/reoffer wording and evidence, always internal |
| Issues | Stable code, affected field/trade/allocation and supporting evidence; Java assigns blocking severity |
| Run envelope | Input/normalized-input hashes, parser/masking/prompt/schema/validator versions, exact model and inference settings, attempts, request ID, usage, duration and outcome |

Illustrative synthetic model fragment; this is not the complete provider schema:

```json
{
  "instructionKind": "ORDER",
  "trades": [{
    "tradeRef": "TRADE_001",
    "fields": [{
      "key": "coupon",
      "rawValue": "8.5% p.a.",
      "state": "PRESENT",
      "evidence": [{
        "blockId": "quote_01_row_06",
        "snippet": "Coupon | 8.5% p.a."
      }]
    }],
    "allocations": [{
      "clientRef": "CLIENT_001",
      "amountRaw": "USD 150k",
      "evidence": [{
        "blockId": "instruction_02",
        "snippet": "CLIENT_001: USD 150k"
      }]
    }]
  }],
  "issues": []
}
```

An email can mention several quotes, several clients or several distinct trades.
The extraction result can represent these without merging them. Initially live
integration supports one selected trade with one or more client allocations.
Multiple distinct trades produce a blocking `MULTIPLE_TRADES` review issue. The
current database allows only one `pif_order` per inbound email; automatically
creating multiple orders requires a deliberate parent/child model change later.

## Durable execution and live integration

The historical runner can execute a resumable sequence of independent samples
without Flowable or RabbitMQ. The live service needs durable jobs so retries and
multiple replicas do not depend on process memory.

- Persist the inbound email, sender decision and extraction job in a short
  transaction. Advance the Graph checkpoint only after durable receipt; read
  state is not processing state. The local Mailpit adapter can acknowledge its
  item after persistence. Preserve the current Message-ID uniqueness rule,
  record the content hash and retain the provider's source receipt identity.
- A worker claims due jobs using repository SQL and `FOR UPDATE SKIP LOCKED`.
  Commit the claim before parsing/inference; never hold a database transaction or
  connection across a Bedrock call. Use a lease plus a unique attempt/fencing
  token; accept results only if the claim still belongs to that attempt.
- Separate job states (`QUEUED`, `RUNNING`, `RETRY_WAIT`, `SUCCEEDED`, `FAILED`)
  from extraction outcomes (`DRAFT_READY`, `NEEDS_REVIEW`, `HELD`, `UNSUPPORTED`).
  A worker crash or lease expiry makes a job reclaimable without losing receipt.
- Persist immutable attempts and a chosen successful result. Transport timeouts
  may incur another paid inference call; downstream persistence is idempotent
  even though inference execution itself is not guaranteed exactly once.
- Derive a run key from source hash, parser/masking/prompt/schema/validator
  versions, model ID, full inference configuration and mode. A deliberate
  repeatability experiment adds a distinct run ID. Do not reuse results across
  different versions or silently overwrite a previous experiment.
- Retry throttles, transient network failures and service 5xx responses with
  bounded exponential backoff and jitter. Set one effective retry budget across
  SDK and job retries. Persist safe error codes and `nextAttemptAt`. Configuration,
  denied access, unsupported schema, blocked content and unusable/truncated
  responses produce explicit failures or review outcomes; do not hide them by
  repairing JSON or substituting another model automatically.
- In a short completion transaction, store the result, evidence and audit event.
  Publishing a result to a live order uses an expected order version and cannot
  overwrite human edits, submitted content or an already-sent order. A rerun
  stays a separate candidate until explicitly adopted.

`IntakeRecorder.record` currently extracts inside `@Transactional`, and
`MailboxPoller` immediately calls `CaseStarter`. Refactor these before enabling
live Bedrock extraction. Keep one case per accepted live email visible from
receipt, including held or failed extraction, using a durable case-start job.
The existing Verify task must block Submit until an extraction result is adopted
or a person completes the draft. Extraction status is service-owned operational
state; workflow stage ownership remains with the workflow platform. Changes to
workflow contracts or BPMN belong in their owning repository and are a later
integration step, not a hidden requirement of the historical runner.

## Evaluate the 100 samples

### Establish the expected answers

Inventory all samples first, then label expected values and evidence directly
from the original order instructions. For each field use one of: present and
unambiguous, missing in source, ambiguous/conflicting, not applicable, or
unsupported/unreadable. Label product/issuer, thread family, client count,
quote count, allocation links, attachments and instruction kind as well.

PWM reviews the labels, particularly client-to-amount associations, currencies,
coupon, strike/barriers, spot references and revised quotes. Model suggestions
may help development labeling, but are not ground truth until checked against
the source. Independently label and adjudicate the holdout set without showing
annotators the candidate extractor's answers. Keep labels versioned privately
with reviewer and adjudication history. Names, accounts, evidence snippets and
raw model responses never belong in committed fixtures or Markdown reports.

### Split before tuning

Propose roughly 60 development, 20 validation and 20 held-out emails. Group
duplicates, forwarded copies, related amendments and the same underlying order
together before assigning splits. Stratify by issuer, product and complexity
where the corpus permits, while allowing the actual counts to vary to preserve
groups. Record uncovered categories; 100 examples cannot establish accuracy for
unrepresented products or quote formats.

Start implementation with about 10 varied development emails. Use development
results to refine parsing, prompts and schemas; use validation to select the
candidate. Freeze versions before the final holdout run. Once held-out errors
inform tuning, treat those samples as consumed and obtain new holdout examples.

### Report outcomes that matter

| Measure | Definition |
| --- | --- |
| Input coverage | Imported, parsed and supported samples / all inputs; failures stay visible |
| Field recall | Correct extracted values / source-present labeled fields; missing model values count as misses |
| Field precision | Correct supported values / populated model values; invented values count as errors |
| Unsupported fill rate | Populated values where the source is missing, ambiguous or contradictory |
| Unflagged error rate | Wrong populated values with no relevant review flag; report counts and denominators |
| Allocation accuracy | Correct client reference, amount, currency and trade association, evaluated together |
| Evidence validity | Values with existing, exact and contextually relevant supporting source locations |
| Complete draft rate | Emails with every applicable critical field and allocation correct |
| Review and failure burden | Per-email issues, held/unsupported/failed outcomes and correction counts |
| Runtime and usage | p50/p95 duration, tokens, retries and estimated cost using a recorded pricing snapshot |

Normalize comparisons only by agreed deterministic rules, and compare semantic
units as well as values. Report results by field, issuer, product and complexity;
keep extraction scoring distinct from client-master matching. A name typed in an
order is observable source content, not proof of an authoritative client match.

Agree numerical release thresholds with PWM before using the holdout. Report all
critical unflagged errors individually. Zero observed errors in this small set
does not establish zero production error. Phase 1 measures extraction fidelity
to the instructions; without sent PIFs it cannot measure agreement with historical
PIFs or detect mistakes in those historical PIFs. Human verification remains part
of the subsequent live workflow.

## Repository implementation slices

| Slice | Proposed components | Completion evidence |
| --- | --- | --- |
| 1 Corpus importer and parser | `evaluation` runner, MSG/MIME adapters, `EmailDocument`, private manifest | All 100 samples accounted for; representative text/tables checked; unsupported parts reported |
| 2 Contract and labels | Versioned extraction JSON Schema, prompt, richer result DTOs and label format | PWM-reviewed field meanings; synthetic contract examples and client allocation cases |
| 3 Bedrock extraction | `BedrockOrderExtractor`, local identity/masking step, evidence and normalization validators | Synthetic Singapore capability probe, then initial development run with usage and issues |
| 4 Repeatable evaluation | Resume/cache support, label comparison, aggregate and private per-sample reports | Frozen validation candidate and an honest held-out report including failures |
| 5 Live adaptation | Durable extraction jobs, order adapter, case-start retry and review gates | Restart/replica/retry checks; stale results cannot overwrite edits; Submit cannot bypass unresolved extraction |

Place shared core code under `com.uobkh.pif.extraction`; isolate offline runner
and private report handling under `com.uobkh.pif.evaluation`. Keep SQL in
`*Repository` classes. Use new additive Flyway migrations for persisted jobs and
runs rather than changing an applied baseline migration. Add AWS SDK, MSG and
HTML parser dependencies only when their implementation slice needs them, using
BOM-managed versions where available and documenting any necessary overrides.

The first implementation targets slices 1 through 4. It produces extraction
results and measurements without requiring the public review application,
acceptance flow or live sending to be built first.

## Operations and data controls

Use the STS role/default AWS credential chain with scoped inference permissions;
do not introduce static access keys. Configure the model, region, request
timeouts, job lease, bounded concurrency, token/output limits and retry budget
explicitly. Start the historical runner with one request in flight, then adjust
against measured quota use. Record the Bedrock endpoint in the owning deployment
egress configuration when inference is enabled.

Keep originals, labels, identity mappings, full requests, responses and evidence
in the controlled private store. Operational logs contain generated IDs, hashes,
durations, counts and safe failure codes. Bedrock invocation logging can capture
request and response content in CloudWatch or S3, so inspect account-level
logging destinations and retention as well as application logging before using
real samples. [AWS invocation logging](https://docs.aws.amazon.com/bedrock/latest/userguide/model-invocation-logging.html)

The live service writes no durable files and must work with a read-only root
filesystem and multiple replicas. A separately invoked local historical runner
may read an explicitly provided external corpus and write to an explicitly
provided private report directory. Those local files are not a live persistence
mechanism. Real samples and generated reports stay outside the repository;
synthetic fixtures exercise malformed input, quote conflicts, client allocations,
missing data, injection attempts, truncation and retry/version behavior.

Retention periods, approved inference destinations, the IAM role, authoritative
register source and PWM release thresholds remain explicit configuration or
business decisions. They do not prevent writing parsers and synthetic tests;
resolve the relevant values before real inference or live rollout.
