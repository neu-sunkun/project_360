# Decision version history layout - 2026-10-01

## Scope and status

Phase 1/2 presentation change in the sibling Workbench checkout at
`C:/Projects/WorkflowSystem/UI/workbench_appshell_360_client_shell`.
The requested Decision versions page uses a table in a constant-height scrolling
area, newest version first. Definition audit previews the latest three records
with expansion/collapse and paged loading of older changes.

## Changed files and behavior

- `frontend/workflow-platform/src/pages/DecisionVersionsPage.tsx`: sorts a copy
  of versions by descending numeric version; semantic table with scoped row/column
  headers, status/dates/reference and exact published viewer/draft links; named,
  focusable scroll region; three-event audit preview scoped to this page.
- `src/components/DefinitionAuditTimeline.tsx`: optional `previewCount`, accessible
  Show all changes / Show latest 3 control, and Load older changes while expanded.
  Existing callers without previewCount retain full history. Collapse keeps loaded
  server pages and their paging cursor; the audit order stays server-authoritative.
- `src/styles.css`: 320 px scroll height capped at 50dvh, sticky opaque table
  headings, internal horizontal scrolling at narrow widths and touch-sized links.
- `src/pages/DecisionVersionsPage.test.tsx`: unsorted version fixture, exact version
  links/draft navigation, latest-three preview, expanded paging, collapse/re-expansion
  without refetch and small-history/empty-version behavior.
- Workbench and Source README, AGENTS, HANDOFF and architecture notes; Source
  `docs/dmn-decisions.md` records the presentation behavior.

No service/schema migration, DMN mutation, lifecycle or integration-boundary change.
ADR-007 remains accurate; no new architecture decision is needed.

## Verification

- DecisionVersionsPage and DecisionDesignerPage: 4 tests passed across 2 files.
- All six Workflow UI production image builds passed (TypeScript and Vite);
  containers were recreated with `docker compose up -d --no-deps` for Cases,
  Executions, Workflows, Decisions, Case Configuration and Business Calendars.
- All six served manifests and both JS/CSS assets per module passed SHA-384
  integrity checks. Decisions JS/CSS contains the new table and audit controls;
  the requested Workbench URL returned HTTP 200.
- Both repositories passed `git diff --check`. Existing unrelated changes remain
  intact; no generated artifacts were manually edited, staged or committed.
- Rendered browser interaction remains unverified: this session's browser client
  cannot connect to its privileged native bridge.

## Next action

Refresh Workbench to inspect the table scrolling and audit controls. No backend
restart or data migration is required. No commit/push.

### Workflow history table and incremental audit (2026-10-02)

Workflow versions now appear newest first in a semantic table with a fixed 220 px
scrolling viewport (capped at 50dvh), sticky headings and exact immutable-viewer
links. The Decision versions table retains its 320 px viewport and shares table
styling. Both audit timelines start with three records. Show more
reveals at most ten additional records per click until the oldest event. Server
paging is unchanged (25 records per request); cached records are reused and
Move to top retains the displayed history and paging cursor. Failed loads preserve the current visible
count and can be retried. Controls are disabled while fetching.
