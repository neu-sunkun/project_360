# Readable case task labels


## Readable case task labels (2026-10-01)

Workbench Case timeline now resolves general and approval task names from the exact runtime BPMN of each process represented in the loaded timeline, including child executions and older pages. Missing names use User task/Workflow step rather than activity IDs. Workflow headings omit internal keys; known local test assignees display names without changing persisted identities. Case task cards omit process IDs. Technical execution identifiers remain available in the collapsed execution-history Technical details. Unknown external identities remain as supplied until a directory integration exists. This is a Workbench UI change only; service contracts, stored audit, authorization and Phase 1/2 remain unchanged. Tracking: docs/tasks/2026-10-01-readable-case-task-labels.md.

Verification results are recorded in HANDOFF.md.


### Verification and deployment

111 UI tests across 36 files passed with two workers. An earlier run during parallel Docker builds timed out in an unrelated Business Calendar test; the reduced-concurrency full rerun passed. All six shared-source UI Docker builds succeeded (including TypeScript compilation), and all six containers were recreated successfully. Deployed JS/CSS SHA-384 hashes match their manifests. Workbench Compose validation and both repositories' git diff --check passed. Rendered browser QA was unavailable; no visual runtime claim is made. No backend, database, staging or commit changes were made for this task.

Changed UI files: pages/CaseDetailPage.tsx and its test; components/CaseProcessTimeline.tsx and its test; components/timelinePresentation.ts; components/ExecutionTimeline.tsx; components/CaseTaskAssignee.tsx and its test; components/CaseApprovalProgress.tsx; components/ApprovalTestPanel.tsx; case/workflowView.ts; case/testAssignees.ts. Source README/AGENTS/HANDOFF, architecture and case-api documentation plus Workbench README/AGENTS/HANDOFF and architecture were updated. Next action: refresh Workbench and inspect the Case timeline; name unnamed BPMN tasks in a new draft for more specific business labels. Existing published definitions and audit records were not modified.
