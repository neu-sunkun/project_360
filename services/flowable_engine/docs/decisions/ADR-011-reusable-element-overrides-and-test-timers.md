# ADR-011: Reusable element overrides and test-second reminders

- Status: Accepted
- Date: 2026-10-06
- Scope: Phase 1/2 extension

## Decision

Keep reusable BPMN independent, immutable and pinned. Store optional supported element/property/value entries on each parent Call Activity. Compile a native sourceExpression input mapping that resolves literals or single parent-variable references into a private child snapshot. Apply User Task settings through Flowable task APIs at creation, including old pinned definitions, without editing cached models. Other task assignments must not inherit an element-specific override through a shared input variable. Notification/reminder adapters read snapshot values with template defaults. Application diagrams/history/contextual definitions project exact-instance names and settings; template routes remain canonical. No topology, activity-type, action semantics or decision/call-version overrides.

Add elapsed-seconds timing guarded by an explicit backend flag and author testing checkbox. Positive initial seconds takes priority over days; blank initial seconds falls back to normal business-day/calendar timing. Use uniform seconds for recurring interval/final grace and reject incomplete/beyond-86400-second series. Reuse native absolute boundary timers, task cancellation, root rejection, active-task check, audit and transactional outbox. Local Compose enables the flag; application defaults disable it.

## Consequences

Different cases/calls can display and execute supplied values against one child version. Missing/null/blank variable references keep defaults. Snapshot values persist with Flowable history, so later changes in parent variables/templates do not rewrite completed views. A new parent version is required to adopt overrides; running instances are not migrated. No new schema, proprietary BPMN element, manual child-start adapter, generic scheduler or Notification Service change. Existing explicit mapping/cycle rules remain. Reserved snapshots are not public start/completion inputs or output variables.

## Validation

Cover independent cases, general tasks and events, shared-input isolation, historical diagram/timeline projections, recipient/template-data outbox overrides, old published reusable reminders, seconds recurrence/final grace/rejection, calendar fallback, cancellation, disabled/invalid test settings and editor/type/build regressions.
