# Personal configuration Edit verification — 11 November 2026

Historical verification from the 087a worktree and its frontend/Email work follows;
these results are not validation of the main Source integration. The Case API
integration retains dev's V1–V10 migrations and ServiceJwt transport checks, uses
`workbench-rbac.base-url` / `WORKBENCH_RBAC_URL` for the Gateway origin, and
requires fresh main-checkout verification before release. No deployment is
authorized while the coordinated single-writer/backup gates remain unresolved.

Implemented immediate Edit-to-personal-draft entry for Case Configuration and
Email Templates. The API resumes the current editor's active draft or creates a
new one from the latest publication. Other editors have separate drafts and saved
revisions. Published views remain immutable. Review, My drafts and Create entry
paths do not create drafts automatically. Same-route Case key changes open the
correct resource; failures retain an explicit Retry action.

## Verification

| Check | Result |
| --- | --- |
| Frontend Vitest, all files | 465 passed across 87 files |
| Frontend host tests | 41 passed |
| Case Java 21 suite and package | 45 passed, no skips; Linux build passed |
| Email Java 21 verify | 73 passed, no skips; Linux build passed |
| Gateway authoring/RBAC/navigation regressions | 13 passed |
| Frontend typecheck and production build | Passed; existing chunk-size warnings |
| Cases shared-source build and artifact check | Passed |
| UI deployment safety fixtures | Passed |
| Independent code review and final diff checks | Passed |

Frontend test workers required native configuration loading and threads under
the sandbox. The full passing run used two workers and a 15-second test timeout.
Windows Java's loopback socket failure also affected existing HTTP tests; the same
complete Case and Email suites passed in Linux Java 21 with disposable PostgreSQL
and RabbitMQ. Database migration tests verified upgrade without rewriting existing
publications and the separate Case migration entrypoint. Email JDBC/SQL was moved
into an authoring repository to satisfy the existing architecture boundary checks.

## Signed-in in-app browser

The initial browser client's native bridge rejected it as untrusted before
navigation. The supported Computer Use connection to the same in-app browser
worked, opened Workbench and completed real Entra sign-in with the user.

After explicitly approved guarded frontend deployment, both existing synthetic
test resources opened personal R1 drafts immediately. Saving changes produced R2;
opening the published view retained original V1 content, and clicking Edit again
resumed R2. Email saved history showed Created R1 and Saved R2. The browser was
tested at its narrow companion viewport. No publication or operational case was
changed. Synthetic personal drafts remain available for inspection.

## Delivery and integration

The frontend alone was deployed through the existing local helper. Previous
image retained as `workbench_appshell-frontend:before-personal-edit-20261111`.
Backend images, shared database migrations, credentials and LAN/TLS settings
were preserved. Email V9 remains to be applied through its migration gate.
Case changes in this older Source worktree must be integrated with the newer
runtime security/migration baseline before an API deployment; see
[Case authoring](../../services/case-api/AUTHORING.md).

Two Java specialists, one frontend specialist and one independent code reviewer
contributed. No branches, commits, merges or pushes were made. Existing changes
in all owning repositories were preserved.
