# Reusable element overrides and test reminders — 2026-10-06

Phase 1/2 maintenance across Source Workflow Service and the sibling Workbench UI.

## Author usage

1. Open/create the parent workflow draft and select its Reusable Flow and exact child version.
2. Under **Overrides for this use**, add an entry, select the child element/property and enter a fixed value or `${parentVariable}`. For example, set one task's Display name to `Credit approver`, its Assignee to `${creditApprover}`, and a reminder's Display name to `Credit reminder`. Directory Browse users is available for assignee/recipient values.
3. Use **View workflow with overrides** to inspect the call-specific template. Parent variables are shown as references until the call executes. Keep explicit input/output mappings for all other child variables, including any variables referenced by notification template-data mappings.
4. Publish a new parent version and start a new case/test. Runtime diagrams/task actions/history/current wait-state names and **View workflow for this case/execution** show that invocation's effective configuration. Standalone child definition routes remain the immutable template; running cases are not migrated.
5. For a fast reminder test, select Reminder notification, check **Testing mode** and enter **Delay in seconds** (for example 30). Keep normal day/calendar settings for normal operation. Seconds win while checked; blank seconds falls back to days. Recurring mode requires repeat seconds and final-grace seconds when final-then-reject is configured. Positive integers only; the complete seconds series is bounded to 86400 seconds.

Workflow Service's `REMINDER_TEST_SECONDS_ENABLED` flag must be true. It defaults true in local Compose and false in application configuration. Source `.env` may explicitly override it; `.env.example` is documentation only. Disable it outside testing. Existing shared notification templates/recipient groups and notification.send.v1 delivery configuration still apply.

## Implementation

- Source `workflowdefinition/application/ReusableOverrides` validates the property catalogue and resolves a child-local snapshot through a native Flowable Call Activity input mapping. `ReusableOverrideConfiguration` applies effective task fields through TaskService at TASK_CREATED, including already-published child versions.
- `WorkflowBpmnService` validates exact child element/property bindings, generates snapshot mappings, projects presentation XML and supports seconds timer publication. Shared input variables retain their original values even when one element has an assignment override.
- NotificationOutboxService/InternalActivityDelegate/BusinessCalendarReminderService resolve supported functional settings through the snapshot. Reminder timing uses one task-entry instant, native durable timers, existing cancellation/rejection/active-task checks and outbox; test mode bypasses calendar calculations.
- WorkflowExecutionService/ExecutionHistoryQueryService return invocation-specific diagram/history/current-activity labels. Start/task-completion requests cannot replace the engine-owned snapshot.
- Workbench adds ReusableOverridesEditor, a matching field catalogue/XML preview, moddle metadata and seconds validation/fields. Case/Process definition links include execution context; WorkflowVersionPage verifies exact workflow/version matching before showing runtime XML. Template routes remain canonical. Preview supports Escape, focus containment and focus return.

## Verification and deployment

The full Java 21/Maven Docker test run passed 74 tests, skipped one infrastructure test, with no failures. Final wait-state/history refinements passed 12 affected acceptance checks, including the additional Receive Task name check. UI full regression passed 160 tests across 50 files, plus three contextual-definition tests; TypeScript passed. Six production UI Docker builds and the final Workflow Service image build passed. Both Compose configurations and both checkout whitespace checks passed.

Only Workflow Service and the six shared-source Workflow UI containers were rebuilt/recreated with `--no-deps --no-build`; gateway, host, Case API, Email UI and shared Notification infrastructure were preserved. Service health returned UP and its local testing flag was true. Served manifest/SHA-384/mount/unmount/remount checks passed for seven Workflow/Email apps and four legacy remotes retained valid integrity.

Browser QA was attempted through browser-use but its trusted native pipe bridge was unavailable. No rendered-browser, live production-case execution or SMTP-delivery verification is claimed. Acceptance timers are executed through ManagementService in isolated H2 tests and notifications are checked as outbox commands. No schema migration, commit or push. See ADR-011 and the updated reusable/designer/API/messaging/architecture docs.
