# ADR-008: Case API Boundary and Versioned Yearly Numbering

- Status: Accepted
- Date: 2026-09-16

## Amendment: created-date search (2026-10-12)

Keep date filtering in Case API's paged query, combined with literal text search.
Optional ISO dates use inclusive Asia/Singapore calendar days and bound instant
comparisons against created_at; count and rows share all filters. The UI submits
filters rather than filtering a loaded page. No schema or service ownership
change, no workflow action, and no change to the compatibility array endpoint.

## Context

Business cases need identifiers, request-type routing and status without moving business ownership into Flowable. Case and workflow services must be deployable independently while remaining simple enough for Phase 1. Human case numbers require a readable month but a yearly, concurrency-safe sequence.

## Decision

Introduce standalone `services/case-api`. It owns the `case_application` schema and communicates with standalone Workflow Service only through HTTP contracts. Case API selects the configured published `MAIN` workflow; Workflow Service/Flowable executes it. Each case snapshots the actual workflow key/version/instance. Workflow Service reports modelled business status through a controlled HTTP-backed activity.

Use an internal `BIGINT` primary key and separately persist a unique immutable case number in `{PREFIX}-{YYYYMM}-{SEQUENCE}` format. Prefix is 1–5 uppercase alphanumeric characters, sequence length is seven, and the atomic counter primary key is `(numbering_scheme_id, counter_year)`. The month never participates in reset. Configuration changes create linked, effective-dated scheme versions; a new prefix/version creates a new counter series.

Both backend modules have standalone POMs, Dockerfiles, entry points and configuration. The root multi-module POM remains a developer convenience, not a deployment dependency.

## Consequences

- Case API can be rebuilt/deployed without rebuilding Workflow Service, and vice versa.
- Existing case numbers and workflow associations survive later configuration changes.
- Concurrent allocation is delegated to PostgreSQL atomic row updates.
- A Workflow Service outage leaves a visible retryable case rather than rolling back business identity.
- Synchronous HTTP keeps Phase 1 small but needs future idempotency/reconciliation hardening for ambiguous timeouts.
- Authentication/authorization and reliable async messaging remain later-phase concerns.

## Actionable decision/start failures (2026-10-05)

A Business Rule Task with no matching DMN rule now fails explicitly with HTTP 400
and DECISION_NO_MATCH instead of dereferencing a null result. The safe message
identifies the selected decision name/version, workflow step and any absent mapped
workflow-variable names, and directs the author to check mappings/rules. Submitted
values are excluded. Flowable audit-trail rule matches distinguish no match from a
valid matched rule with blank outputs; those outputs remain nullable. Engine
evaluation failures and multiple results use DECISION_EVALUATION_FAILED and
DECISION_MULTIPLE_RESULTS with the same safe decision/step context. Raw engine
exceptions are never presented as rule explanations.
Wrapped ApiException causes retain their controlled status/code/message; unknown
errors keep generic responses and correlated server logs. Start failures still
roll back engine work and write a durable PROCESS_START incident separately; a
controlled failure's code/reason is retained with the original trace ID.

Case API parses the Workflow Service error envelope into readable lastError text
with the code and validated diagnostic reference. It states that the case remains
pending start and never embeds raw HTTP JSON, HTML, stack traces or transport
exception messages. Unstructured/internal responses use a bounded generic reason.
Timeout/unavailable responses advise reconciliation before retry because an HTTP
outcome can be uncertain. Existing case identifiers, state, retry command, workflow
version pins and Phase 1/2 boundaries remain. No migration or automatic case retry.
## Scoped execution recovery (2026-10-06)

ADR-012 adds an explicit authenticated supervisor recovery command. Case API
retains case data/association ownership, calls a separately authenticated internal
restart-case endpoint and records its original published version/instance. Native
case-reference reconciliation and recovery row locks prevent duplicate monitor
recoveries. No direct generic restart may create a replacement case execution.

## Operational error projection (2026-10-06)

Case API reads incident-aware workflow runtime over HTTP and persists workflow
FAILED plus a safe error separately from business status. UI Case status overlays
Error while that workflow failure remains. Recovery restores the newly projected
business state rather than assigning a fixed success status. Background projection
uses bounded keyset reconciliation and row-lock/updated_at protection; no direct
Flowable-table access, automatic retry or Case-owned duplicate incident ledger.
See ADR-012 and docs/execution-recovery.md.
