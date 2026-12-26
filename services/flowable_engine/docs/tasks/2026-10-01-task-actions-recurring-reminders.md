# Task actions, designer icons and recurring reminders

Date: 2026-10-01. Scope: Source Workflow Service/Case API and the owning
Workbench `workbench_appshell_360_client_shell` UI checkout. Phase 1/2 extension.

## Requested behavior

- Restore missing BPMN canvas context icons in mounted Shadow DOM designers.
- General User Tasks offer Complete work, Submit information, Review and Acknowledge.
  Only Approval Tasks offer Approve/Reject; legacy untyped tasks stay compatible.
- Repeat reminders by business days up to a maximum count, then reject or send
  a final reminder and reject after its business-day grace period.

## Usage

Create a general User task and choose its action in Properties, or create the
separate Approval task. Task purpose lets an author explicitly convert an existing
draft task to General user work without recreating its connections. Configure assignee or candidate group and claim where supported.
Attach Reminder notification to the task border and connect its path to an End Event.
Select published calendar, local send time, exact notification template and recipients.
Select Recurring reminders with deadline and enter initial delay, repeat interval,
maximum regular count and end action. Final mode supports a separate template version;
regular recipients and data mappings apply to that template too.

Example: initial delay 3 business days, repeat every 2, maximum count 3.
Regular reminders occur at business-day offsets 3, 5 and 7 from task entry.
Reject mode rejects at offset 9. Final mode sends the final reminder at offset 9;
a grace of 3 business days rejects at offset 12. Calendar holidays and overrides
apply using the same exact published calendar version for all dates.

Completion cancels all remaining timers. Rejection terminates the whole root
workflow, including other pending work and reusable children. Existing published
models/instances are not migrated; create and publish a new draft to use these settings.

## Implementation and files

WorkflowBpmnService expands executable timers; BusinessCalendarReminderService
resolves pinned schedules and audits; ReminderStartListener resets task-entry state;
BusinessCalendarClient requests exact calendar versions. WorkflowTaskService and
TaskResponse expose/enforce task actions. Case API WorkflowServiceClient and
WorkflowStateProjection distinguish pending general work from approval.
Workbench changes cover iconFont, BpmnEditor, DesignerPalette, PropertiesPanel,
appModdle/client validation, task DTO, action panel, Case screens/approval-plan
parsing and timeline wording. No database migration or shared-service change.
ADR-009 records the native timer and terminal rejection decision.

## Verification and deployment

Verified 2026-10-01:

- Workflow Service Java 21 Maven verify: 38 tests, 37 passed, 1 PostgreSQL test skipped.
- Final reminder/compatibility run after the last source refinement: 14 tests passed.
- Case API Java 21 Maven verify: 19 tests, 17 passed, 2 PostgreSQL tests skipped.
- Workbench UI: 95 tests passed across 35 files; TypeScript and all six Docker module builds passed.
- Workflow Service/Case API images rebuilt and containers recreated; both health endpoints report UP.
- Six shared-source UI containers rebuilt/recreated. Manifest/SRI and mount/unmount/remount checks
  passed for all seven Workflow modules; existing four remote manifest checks also passed.
- Served Workflows bundle contains FontFace, an inline bundled WOFF2 font, Task purpose,
  reminderMaxCount and final-grace controls. Both Compose configurations and git diff --check pass.

The PostgreSQL tests skipped because the disposable Maven containers did not have Docker access.
Rendered icon/viewport checks could not run: the browser native bridge was unavailable/untrusted.
Font registration, built assets and module lifecycle were verified; this is not rendered visual QA.
Notification outbox behavior was tested; end-to-end SMTP delivery was not exercised in this task.
Existing databases, shared Notification Service and unrelated changes were preserved. No commit/push.

Next: refresh Workbench, open a draft, confirm canvas context icons and select Task purpose /
User task action. To convert an older untyped task, explicitly select General user work in a new
draft. Configure Reminder schedule -> Recurring reminders with deadline and publish a new version.
Existing published models and running instances retain their current behavior.
