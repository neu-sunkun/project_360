# Awaiting Publication button and list Implementation Plan

> For agentic workers: implement task by task; steps are checkboxes.

**Goal:** Publishers see "Awaiting Publication (N)" on the Workflows, Decisions, Email template configuration and Case configuration main pages. It opens a per-module list of submitted drafts with a Review action on each row.

**Architecture:** Frontend only (workbench_appshell). Counts and rows come from `authoringApi.awaitingPublication(kind)` (workflow/decision, per definition) and `structuredAuthoringApi(...).candidates(page)` (`/candidates`, `totalElements` = all SUBMITTED drafts) for CASE_CONFIGURATION and EMAIL_TEMPLATE. The existing authoring views own publication.

**Tech stack:** React, react-router, @tanstack/react-query, Vitest, Playwright (existing e2e setup under `frontend/flowable-shared-components/e2e`).

## Design (approved by user 2026-11-25)

- Label on all four main pages: `Awaiting Publication (N)`; while N loads, `Awaiting Publication`. Shown only to publishers. Replaces the main-page "Review drafts" header button in all four modules. Per-row and detail-page "Review drafts" links stay unchanged.
- N counts every submitted draft, including the viewer's own (matches existing behaviour).
- List page per module, heading `Awaiting publication`:
  - Workflows/Decisions: existing `PublicationReviewPage` (routes `/workflow/workflows/review`, `/workflow/decisions/review`), heading renamed.
  - Case configuration: new route `/workflow/case-configuration/awaiting-publication`. Columns: Request type (resourceKey), Owner (directory name, as the authoring workspace renders it), Submitted (updatedAt), Action.
  - Email templates: new view inside `EmailTemplateEditorPage` (it uses view state, not routes), same columns with Template key.
  - Empty, loading, error+Retry states as in `PublicationReviewPage`. Pagination: reuse the authoring workspace's 25-per-page pattern.
- `Review` is the only row action in all four lists. For Workflows and Decisions it opens the editor's `?tab=publish` view, where the publisher selects a submission and can use the existing preview and available test controls before publishing. For Case configuration and Email templates it opens the selected draft in the authoring workspace. Closing structured review returns to the awaiting-publication list.
- Not doing: sorting/filter options, counts on detail pages, bulk publish, backend changes.

## Global constraints

- Exact copy: `Awaiting Publication (N)` (button), `Awaiting publication` (page heading), `Review` (row action).
- No backend, Gateway or API contract change. Server-side publish rules stay authoritative.
- Follow `workbench_appshell/AGENTS.md`; never edit that file.

## Review focus

1. Each row offers only Review, including rows with a single eligible submission.
2. Review opens the authoring publish tab or selects the structured draft. Closing structured review returns to the list.
3. Count query fails: button still shows `Awaiting Publication` without N and still links.
4. Non-publisher: no button, and direct navigation to the list page redirects to the module's main page.

---

### Task 1: Rename and count on Workflows/Decisions

**Files:** `frontend/flowable/workflow-platform/src/pages/WorkflowsPage.tsx`, `DecisionsPage.tsx`, `PublicationReviewPage.tsx`, their tests.

- [ ] Update tests to expect `Awaiting Publication (N)` button and `Awaiting publication` heading; run, see fail.
- [ ] Change copy; run `npm test` for workflow-platform, pass.

### Task 2: Row Review on Workflows/Decisions list

**Files:** `PublicationReviewPage.tsx` (+ test).

- [ ] Verify that each row's only action opens the existing `?tab=publish` editor route.

### Task 3: Shared structured "Awaiting publication" list

**Files:** create `frontend/flowable-shared-components/src/components/StructuredAwaitingPublication.tsx` (+ test); modify `StructuredAuthoringWorkspace.tsx` to accept an initial draft to open in review mode (e.g. `initialReviewDraftId?: string`).

**Interfaces (produces):** `StructuredAwaitingPublication<T>({ api: StructuredApi<T>, resourceLabel: string, onReview(draft: StructuredDraft): void, onBack(): void })`; hook `useStructuredAwaitingCount(api)` returning `{ canPublish: boolean, total: number | undefined }` (uses `api.access` + `api.candidates(0)`).

- [ ] Tests cover rows, Review callback, and empty/error states.
- [ ] Implement.

### Task 4: Wire Case configuration and Email templates

**Files:** `CaseConfigurationPage.tsx`, `WorkbenchWorkflowRoutes.tsx` (new route; authoring route reads `?draft=<id>` for review mode), `CaseConfigurationAuthoringPage` file, `email-template-editor/src/EmailTemplateEditorPage.tsx` (new `'awaiting'` view; Review opens authoring with that draft), tests incl. `CaseConfigurationPage.test.tsx`, `EmailTemplateEditorPage.test.tsx`.

- [ ] Tests: publisher sees `Awaiting Publication (N)` replacing main-page Review drafts; non-publisher does not; button opens the list; review focus 3 and 4.
- [ ] Implement; run unit tests and builds.

### Task 5: E2E, UI check, commit

- [ ] Verify the counted button, Review-only list, and review destination in all four modules at 390 px and 1440 px.
- [ ] Commit (see brief).
