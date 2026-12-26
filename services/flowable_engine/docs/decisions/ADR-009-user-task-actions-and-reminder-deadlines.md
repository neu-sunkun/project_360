# ADR-009: Explicit User Task actions and native reminder deadlines

- Status: Accepted
- Date: 2026-10-01

## Decision

Use explicit action metadata on native User Tasks for general work versus approval.
Preserve APPROVAL as the compatibility behavior for untyped historical definitions.
Return action metadata through the existing application task DTO and exclude general
work from Case approval projection and counts.

Compile bounded business-day recurrence into native Flowable timeDate boundary
events at publication, preserving authoring XML. Pin one published calendar version
and one task-entry date across the entire series. Regular and final reminder paths
end independently and enqueue the existing transactional notification contract.
The deadline interrupts the task and reaches a Flowable terminate-all End Event,
rejecting the entire root workflow, including reusable children and parallel work.
Set root approved=false and record automatic attribution rather than fabricating
an approver. Task re-entry resets schedule state; task completion cancels timers.

## Consequences

Existing instances and published definitions keep their behavior. No database
migration, generic scheduler, direct Flowable table access or Notification Service
change is required. Up to 102 timer jobs may be created per configured task series
(100 regular, one final, one rejection), bounded by a 10000 business-day horizon.
Deadline rejection ends other work in that workflow; authors must deliberately
select this option. Notifications use outbox queueing, not guaranteed delivery.


## Runtime assignment amendment (2026-10-01)

The same exact-runtime completionAction distinction controls Case assignment.
General User Tasks can be assigned/reassigned through a controlled Workflow
Service command using TaskService.setAssignee; approval and legacy tasks reject
assignment edits. Persist TASK_ASSIGNED in the existing execution audit, without
a duplicate case-owner column or published-definition changes. Test-console
approval claims retain their existing boundary. Directory integration and domain
authorization are deferred. See ../tasks/2026-10-01-case-task-assignees.md.
## Testing timing amendment (2026-10-06)

ADR-011 adds opt-in elapsed-seconds timing alongside business days, including bounded recurrence, final grace and native root rejection. Preserve task-entry reset, calendar pinning for normal mode, cancellation and outbox semantics. Runtime overrides may change timing values per Call Activity; counts/end actions remain compiled topology.
## Case inbox extension (2026-10-08)

[ADR-015](ADR-015-case-interaction-inbox-sse.md) adds automatic personal Workbench
alerts for waiting case User Tasks, using their existing completion action.
This does not change the explicit email Send notification or reminder activity
rules, configured deadlines, task semantics or business authorization.
