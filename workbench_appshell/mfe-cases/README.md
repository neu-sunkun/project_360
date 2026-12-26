# Cases MFE

## Payload validation

The create-case page lists the allowed case data fields published for the
selected request type (or states that none are defined) and shows a clear
message when Case API rejects a submission with `UNDEFINED_CASE_FIELD`.

## Required approvals on the selected route

Required approvals includes completed and later sequential approval steps on
this case's selected route, including pinned reusable workflows. Approvals on
other exclusive/conditional routes are excluded. Parallel approvals and shared steps after
a merge remain counted. Pending is required minus recorded approvals, and becomes
zero after rejection or a terminal case outcome.

Routing uses each execution's completed/active activities and executed child
calls, not current variable values or a gateway's default setting. Before
alternative approval routes are known, or when an approval can repeat, Required
and Pending show Route pending while current tasks remain actionable. If routing
is indeterminate for a terminal case, Required shows Unavailable and Pending zero.
Future early-exit paths with no additional approvals do not remove later required
steps before the exit is taken. Refresh status updates route evidence and totals.

Run the workflowView, CaseApprovalProgress and CaseDetailPage regressions, the
frontend suite, build:cases/check:cases and SPA build. Deploy mfe-cases only using
the existing scoped deployment script; no Java/API/schema changes are needed.

## Created-date search

Use Created from/Created to with Search to filter cases by creation date. Both
dates include their full day in Singapore time. Use the same date in both fields
for a single day, or leave either blank for an open-ended range. Text search and
dates can be combined. Filters apply to all matching records on the server,
remain active on page changes/status refresh, and reset with Clear. Search, Clear
and page-size changes return to page zero. Reversed dates show a polite field
error without changing the applied results. Filtered empty lists say No cases
match your search. Creation timestamps in the list use Singapore time.

Requires Source Case API's optional createdFrom/createdTo query parameters on
/api/v1/cases/page. Deploy that service before the Cases artifact. No schema,
gateway registration, Workflow Service or Notification change is needed.
Run the Cases page and shared api/caseSearch tests, build:cases and check:cases
from ../frontend/; verify SPA typecheck/build for shared-source compatibility.

## User-facing errors

Cases list/detail use case state to explain pending workflow starts, failed
starts and processing errors without showing lastError, internal error codes,
trace IDs or exception details. Saved cases direct users to support with their
case number; no automated support contact is implied. Pending starts have a
message even if diagnostics are absent. Processing errors do not claim the
workflow stopped, since an email failure can occur after engine completion.

Retry start and operational recovery links are removed from Cases. Supervisor
recovery remains in Execution Monitor with its existing protected APIs. Cases
still supports status refresh, approval, task completion, assignment and history.

Page/action/directory errors use short messages and accessible alerts. For an
uncertain submission/action, check the list/status before another mutation.
Malformed/non-object JSON is explained as a correctable input issue before any
submission. Shared controls accept optional error messages so operational views
retain their existing defaults. Service diagnostics, records and APIs are unchanged.

From ../frontend/, run npm run test:host and npm run test:flowable. On a restricted
Windows runner use npm run test:flowable -- --configLoader native --pool threads
to avoid child-process permissions. Run npm run build:cases and npm run check:cases;
also run npm run build when changing shared component props.

Cases is an independently built/deployed manifest MFE at repository-root mfe-cases/, alongside frontend/. The Workbench shell owns navbar/sidebar, login, roles and the authenticated API client. Source shared with Workflow remains in ../frontend/flowable-shared-components/src.

Dependencies are installed once with npm ci in ../frontend/. This package deliberately has no separate dependency lockfile. From this folder:

```powershell
npm --prefix ../frontend ci
npm run build
npm test
npm run dev
```

Build emits dist/manifest.json and self-contained hashed JS/CSS. npm test verifies the actual artifact. npm run dev rebuilds and serves preview on localhost:5189; open the Cases route through Workbench rather than signing in to the asset server. The public Workbench route and manifest remain /workflow/cases and /ui/cases/manifest.json.

The Docker context is the repository root because the build needs frontend dependencies/shared source. From the repository root:

```powershell
docker build -f mfe-cases/Dockerfile -t workbench-mfe-cases .
docker compose up -d --build --no-deps mfe-cases
```

Dockerfile.dockerignore allowlists only the required source/build inputs. Publish hashed JS/CSS before the manifest. Cases changes need only a Cases release; shared-source changes require rebuilding the affected consumers.

See [the integration guide](../docs/workflow-spa-integration.md) and [architecture decision](../docs/decisions/ADR-001-workflow-email-spa-and-cases-mfe.md) for full commands, boundaries and verification.
