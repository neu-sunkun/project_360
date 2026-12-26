# ADR-007: DMN version binding and BPMN integration

2026-10-15 extension: [ADR-016](ADR-016-workflow-dependency-review.md) introduces publication-triggered draft review and optional Workbench watch alerts. It preserves this ADR's immutable exact published bindings; only editable drafts can adopt newer versions.

## Context

Phase 1 needs reusable Decision Tables that can be evaluated directly and invoked from BPMN. Calling a logical decision key without a version can silently change a published workflow when a later decision version is deployed. Author-facing models must also avoid Flowable deployment IDs and Java/Spring implementation details.

## Decision

Store application-owned decision definitions and immutable versions with canonical DMN XML. Deploy each published version with the deterministic Flowable key `<logicalKey>__v<version>`.

Authors model a standard BPMN Business Rule Task and select an application decision ID, exact version, and explicit input/output mappings. During workflow publication, verify that decision version and transform the task into an executable service task backed by the platform-owned `decisionTaskDelegate`. The delegate invokes the embedded Flowable `DmnDecisionService` using the deterministic version key.

## Consequences

Published workflows remain pinned when newer decision versions appear. Authors work with stable application identities and cannot enter engine deployment identifiers or executable implementation names. The delegate is part of the controlled Flowable adapter boundary and decision evaluations require writable transactions because Flowable records audit history.

## Alternatives

Latest-by-logical-key binding was rejected because it is nondeterministic. Persisting a Flowable deployment ID in author-facing BPMN was rejected as an engine leak. Native Flowable `flowable:type="dmn"` service-task authoring was rejected for the visual model because it does not provide the required application-owned version selector and mapping contract on its own.

## Directory selection amendment (2026-10-02)

ADR-010 adds application user-selection metadata while preserving standard string
output types and exact decision-version binding. Both evaluation paths enrich selected
IDs with current directory name/email; BPMN still requires explicit output mappings.
Local fixtures are enabled only in local configuration. Entra is available through the opt-in provider described in ../entra-user-directory.md.

### Generated decision keys (2026-10-02)

Create decision asks for Name and Description only. Workflow Service derives the
stable key from the name using the same convention as workflow creation: NFKD
normalization, removal of combining marks, lowercase ASCII words separated by
underscores, plus the definition UUID without hyphens. The base is capped at 87
characters so the full key stays within 120. Empty ASCII bases use decision;
numeric-leading bases use decision_. Duplicate names receive distinct keys.
Existing keys and published executable/version bindings never change.

POST /api/v1/decision-definitions accepts name and description with key omitted. Explicit
keys remain accepted for existing API clients, matching the workflow-create
compatibility contract; the visual authoring client does not submit them.


## Entra user selection (2026-10-05)

Phase 1/2 now supports an opt-in Microsoft Graph user-directory provider in
Workflow Service. It shares DMN selection/validation/runtime contact resolution
with Workflow editor Browse users controls for assignees and notification/reminder
emails. Directory IDs include tenant and object GUID; direct email picking saves
a snapshot, while mapped DMN outputs resolve current contacts at execution.
Configure USER_DIRECTORY_PROVIDER=entra and USER_DIRECTORY_ENTRA_TENANT_ID,
USER_DIRECTORY_ENTRA_CLIENT_ID, USER_DIRECTORY_ENTRA_CLIENT_SECRET on Workflow
Service only. Application Graph User.Read.All and admin consent are required.
Credentials/tokens never enter UI/XML. Defaults/local fixtures, exact version pins,
outbox delivery and existing task authorization boundaries remain. See
[setup, usage and troubleshooting](../entra-user-directory.md).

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
