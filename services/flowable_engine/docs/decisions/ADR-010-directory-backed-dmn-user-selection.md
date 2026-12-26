# ADR-010: Directory-backed DMN user selection

- Status: Accepted
- Date: 2026-10-02
- Scope: Phase 1/2 user selection; local fixtures and an opt-in Entra Graph provider.

## Decision

Keep DMN executable output types standard. Use a persisted application moddle attribute
to mark an output as a user selection, while each rule retains a string containing a
stable directory ID. A backend UserDirectory contract supplies search and current
contact lookup to both authoring and runtime. Implement local fixtures and disabled
mode first, with explicit local enablement; the Entra adapter uses the same contract.

Resolve name/email at evaluation using the exact pinned application's DMN XML. Add
companion outputs with deterministic names and require explicit BPMN mappings. Validate
selection syntax, active users, email availability and naming conflicts at publication,
then check availability again at runtime. Never use a mutable email as assignment identity
or treat a directory entry as authenticated approval authority.

## Consequences

Published decision XML/version pins remain immutable, while directory contact changes
apply to later evaluations. Missing/disabled recipients fail explicitly rather than
falling back to UPN or an older saved address. Existing unmarked decisions retain behavior.
No database migration or Flowable-table access is introduced.

Notification intent still comes only from explicit SEND_NOTIFICATION activities or
configured reminders and goes through the existing transactional outbox/shared delivery
contract. Changing an active general task's assignee does not automatically notify or
reevaluate an earlier decision. Local fixture IDs are test identities, not real accounts.

## Alternatives

A new executable DMN user type was rejected because directory picking is an authoring
and application lookup concern. Copying name/email into each published rule was rejected
because contact changes would require republishing routing rules. Browser-only fixtures
were rejected because runtime and authoring would have different sources.

## Amendment: optional user outputs (2026-10-02)

User outputs may deliberately contain an empty expression or FEEL null for an
unused approver. The authoring picker clears through a modeling command; runtime
returns null companion contacts without directory lookup. Literal non-empty
selections retain active-user/email validation. Workflow authors must explicitly
skip unused tasks/notifications through BPMN routing.

### Flowable 8 compatibility (2026-10-06)

Literal null in a string-typed output is rejected by Flowable 8's result converter.
Keep null as the canonical no-selection representation. Install a narrowly scoped
RuleEngineExecutor adapter that identifies user columns through the exact pinned
application version and supplies an execution-local empty clause for their literal
null entries. Native Flowable matching, hit policies and audit behavior remain in
use; application enrichment returns explicit null ID/Name/Email outputs. Do not
mutate shared cached models, deployment resources or immutable saved XML. Existing
published versions work after the Workflow Service update. Unmarked expressions
retain existing behavior. Regression coverage must exercise direct evaluation and
pinned BPMN execution with mixed selected/cleared outputs and unchanged saved XML.

## Amendment: Microsoft Entra provider (2026-10-05)

The requested directory extension runs in Workflow Service so authoring, publication
and pinned-DMN execution share one source. Use app-only Microsoft Graph User.Read.All
with admin consent and backend-only tenant/client/secret configuration. Global-cloud
endpoints are fixed, credentials/tokens never leave the adapter, searches use bounded
Graph continuation and strict endpoint/query validation, and lookups recheck active
users and actual mail without UPN fallback. Assignment IDs encode both tenant and
object GUID within the existing string-ID contract. No table/schema change.

Workflow draft pickers save stable assignee IDs or literal email/name snapshots.
DMN-derived expressions retain current-contact resolution at execution. Published
versions remain immutable and switching providers does not migrate local selections.
Directory membership grants no task authorization. See [setup guide](../entra-user-directory.md).

## Automatic directory name search (2026-10-05)

The shared DMN, BPMN assignee and notification/reminder user picker now searches
as the author types, after a 300 ms pause. Search/Enter and pagination run
immediately. Changed text resets the page and continuation; stale responses are
ignored and selecting a user remains explicit. Workflow Service Entra search uses
Graph $search for candidates, then requires the typed phrase in its displayed
order: sin hao and tan sin match Tan Sin Hao, while hao sin does not. Case and
repeated whitespace are ignored. Mail/sign-in name retain prefix matching. Active-user
filtering, bounded server paging, escaped clauses, strict cursor query validation,
stable selected IDs, contact resolution and existing authorization remain.
Local fixture substring behavior is unchanged. Configuration is unchanged; rebuild
Workflow Service and all six shared Workflow UI images for this source update.
See docs/entra-user-directory.md for setup and Graph word-search limitations.

Ordered name matching amendment: name words must remain contiguous and in the
entered order, ignoring case/repeated whitespace. Workflow Service post-filters
bounded Graph candidate pages; sin hao matches Tan Sin Hao and hao sin does not.
Continuation remains valid even on empty candidate pages, and the picker explains
Next when more candidates remain. Graph counts are estimates before phrase filtering
unless the complete result fits on the first page. Automatic typing lookup remains.
See Source/docs/entra-user-directory.md for the exact paging/search contract.

### Readable runtime identity labels (2026-10-06)

The Workbench execution view resolves stored Entra identity IDs through the
existing get-user directory API and displays current names in variables,
task assignees and timeline actor/assignee labels. This is presentation only:
process variables and audit/task command identities keep their stable IDs.
Lookups are deduplicated within the mounted view and limited to five concurrent
calls; nested variable values also resolve. Directory failures show User name
unavailable without blocking the rest of the execution. The original ID remains
in the label's title attribute. Current directory names must not be described as
historical snapshots or used to derive approval authority.

## Directory names throughout view pages (2026-10-06)

All Workflow view surfaces now display current names for tenant-qualified Entra
user IDs through the existing authenticated Workflow Service directory API.
This includes Case list/detail assignment options, completed and pending approval
people, case/process timeline sentences, variables and nested data, definition
and configuration audit actors, incident history/resolver labels, published-version
publisher labels, read-only BPMN assignees and literal DMN output cells. Email
Template configuration, versions and history also resolve creator identities
through the injected Workbench client. Ordinary values and process expressions
retain their existing meaning; original IDs remain in storage and hover titles.

Shared Workflow routes scope name caching to the mounted page, deduplicate IDs
and permit at most five concurrent lookups. Email Templates retains an independent
build and its own bounded view cache. Missing directory names display User name
unavailable without blocking inspection. Names are current directory data, not
historical snapshots or task authority. No service/schema, published XML, stored
identity or notification delivery changes. Phase 1/2 remains current. Rebuild the
six shared-source Workflow UI images plus email-template-editor for this change.
