# PIF TR/EAM login session states — 12 November 2026

Source changes are implemented and focused checks pass. **Local release is blocked**
by existing duplicate Flyway versions. No application image was built and none of
the three requested application containers was replaced. The new deployed E2E
journey is therefore not certified.

No `-o` path was supplied. This report uses the default path announced during work.

## Behavior implemented

- No marker: existing Microsoft sign-in link and normal authorization redirect.
- Ended absolute deadline: the exact ended-session message and server-selected
  `prompt=login`, preserving an existing prompt parameter.
- Running deadline without a live session: the exact timeout message, normal
  “Sign in again” link and native “Sign in with other account” POST form.
- Switch: exact configured Origin required, best-effort portal-session logout,
  local cookie/history clearing, safe return target and one `select_account`
  prompt. No Microsoft global sign-out.
- Explicit sign-out forgets history, including when idle expiry races the click.
  Live sessions retain CSRF checks; identity outages do not silently sign out.

The app-specific marker contains only the absolute deadline, is strictly parsed,
and has HttpOnly, Path=/, SameSite=Lax, 30-day Max-Age and Secure for HTTPS origins.
It grants no identity or access. Exact session-cookie forwarding remains isolated
from the marker. Tokens remain server-side.

## Files changed by this task

Paths below are relative to `C:/Projects/WorkflowSystem/DEV/`.

| File | Change |
| --- | --- |
| `WorkBench_Services/pif-service/src/main/java/com/uobkh/pif/portal/PortalAuthentication.java` | Marker lifecycle, anonymous codes, prompt policy, switching and logout race handling. |
| `WorkBench_Services/pif-service/src/main/java/com/uobkh/pif/portal/PortalController.java` | Account-switch POST endpoint. |
| `WorkBench_Services/pif-service/src/test/java/com/uobkh/pif/portal/PortalSessionStatesTest.java` | 55 session-state and security regression cases. |
| `WorkBench_Services/pif-service/src/test/java/com/uobkh/pif/portal/PortalTokenVersionsTest.java` | Absolute-expiry fixture and exact-cookie forwarding regression. |
| `WorkBench_Services/pif-service/AGENTS.md` | Append-only behavior and release-blocker note; existing edits retained. |
| `PIF_TR_EAM/shared/src/Portal.tsx` | Three shared login cards, links and native switch form. |
| `PIF_TR_EAM/shared/src/styles.css` | Switch-form spacing and 44px minimum login-action height. |
| `PIF_TR_EAM/shared/tests/portal.test.tsx` | Login-state, switch-form, auth-error and retry coverage. |
| `PIF_TR_EAM/shared/tests/login-session.e2e.cjs` | Real-adapter browser regression with Microsoft navigation intercepted. |
| `PIF_TR_EAM/shared/tests/login-session-responsive.e2e.cjs` | Viewport, reflow, keyboard, overflow and target-size checks; optional built-UI fixtures. |
| `PIF_TR_EAM/TR/nginx/nginx.conf` | Narrow Microsoft form-action allowlist for switch redirects. |
| `PIF_TR_EAM/EAM/nginx/nginx.conf` | Same necessary CSP adjustment. |
| `PIF_TR_EAM/AGENTS.md` | Current source behavior and blocked-release guidance. |
| `PIF_TR_EAM/POST_IMPLEMENTATION_CHECKLIST.md` | Actual verification and pending-release record. |
| `PIF_TR_EAM/docs/decisions/0001-independent-portals.md` | Short approved session-history decision note. |
| `PIF_TR_EAM/docs/login-session-states-plan-20261112.md` | Scoped implementation and verification plan. |
| `PIF_TR_EAM/docs/login-session-states-report-20261112.md` | This report. |

The required frontend backup was made before editing at
`PIF_TR_EAM/.local/backup-login-session-20261112/`, containing shared source/tests
and both Nginx folders. Existing repositories/worktrees remain on `dev`; parent
PIF_TR_EAM is not a Git repository. Existing changes, including additional backend
and child-portal edits, were preserved. Nothing was committed, staged, pushed,
stashed or branched. No new dependency was installed.

## Tests and checks

Backend commands ran in `WorkBench_Services/pif-service`, with the existing Java 21
installation selected through JAVA_HOME/PATH.

| Command/check | Actual result |
| --- | --- |
| `mvn -B -ntp -Dtest=PortalSessionStatesTest test` before implementation | Red: 40 cases, 20 expected failures and one missing-cookie error. |
| `mvn -B -ntp -Dtest=PortalSessionStatesTest,PortalAuthenticationTest,PortalTokenVersionsTest test` | Initial focused green: 48 passed, zero failures/errors/skips. |
| `mvn -B -ntp verify` | **Failed:** 206 discovered, 190 passed, 11 errors, five skipped. Every error was Flyway duplicate V4; Docker/Testcontainers executed. Five PortalDatabaseTest cases skipped because disposable-database environment variables were absent. This full run preceded the final logout-race tests/fix. |
| Logout race regression before its fix | Six expected red failures reproduced the gap. |
| `mvn -B -ntp '-Dtest=PortalSessionStatesTest,PortalAuthenticationTest,PortalTokenVersionsTest,PortalControllerTest,PortalPresentationTest' test` | Final source: **79 passed**, zero failures/errors/skips. Includes 55 session-state cases. |
| `npm exec --workspace shared -- vitest run --config ../vitest.config.ts` from PIF_TR_EAM | Initial red: five new cases failed, eight passed. Final: **13/13 passed**. |
| `npm run build:tr` | Final TypeScript and Vite build passed. |
| `npm run build:eam` | Final TypeScript and Vite build passed. |
| Both build logs | Non-failing TanStack `use client` bundling warnings. |
| `git diff --check` in pif-service, TR and EAM | Passed. Existing dirty/untracked work remains. |
| `docker compose <current files plus prepared overlay> config --format json` for backend/TR/EAM | Passed; comparison confirmed only intended image fields differ from current resolved settings. Secret-bearing resolved output was neither saved nor reported. |
| `docker run --rm --network pif_portals_backend --read-only --tmpfs /tmp:size=16m,mode=1777 --user 101:101 --entrypoint nginx --mount type=bind,source=<portal>/nginx/nginx.conf,target=/etc/nginx/nginx.conf,readonly <portal rollback image> -t` for TR and EAM | Both updated source configurations passed in ephemeral containers using existing images. |

Backend logs: `target/login-session-verify.log` and
`target/login-session-final-portal.log`. Final frontend build logs are private under
`.local/login-session-release-20261112/`.

## Browser and E2E evidence

The existing Playwright installation was used through
`PIF_PLAYWRIGHT_MODULE=C:/Projects/PlayWright_Test/node_modules/playwright-core`.
All crafted timestamps were generated only in isolated browser contexts. No real
Microsoft session or credential was used or recorded.

- `node shared/tests/login-session.e2e.cjs`: **failed against the unchanged old
  deployment**, as expected. TR no-cookie card and normal Microsoft redirect passed
  with no unexpected console/network errors. The expired-marker case returned the
  old `SIGN_IN_REQUIRED` code instead of `SESSION_EXPIRED`. The full new-state/switch
  journey remains pending a safe backend/frontend release; it is not reported green.
- Native-form CSP diagnostic in Chromium: the deployed `form-action 'self'`
  blocked the Microsoft redirect. With each updated source policy and a stubbed
  authorization destination, the redirect succeeded for TR and EAM without a CSP
  error. This isolated policy check does not prove a deployed new switch endpoint.
- `PIF_RESPONSIVE_NEW_ONLY=1 node shared/tests/login-session-responsive.e2e.cjs`:
  current old TR/EAM no-cookie pages loaded at 13 configurations each, with no
  overflow, clipping or keyboard-focus failures. Exit 1 exposed the existing 43px
  sign-in link, below the 44px target.
- `PIF_RESPONSIVE_DIST_FIXTURE=1 node shared/tests/login-session-responsive.e2e.cjs`:
  the initial built-UI fixture run exited 1 on action height; after the small CSS
  correction and both rebuilds, **all 78 cases passed**. These use actual final
  production bundles and synthetic 401 session responses, not the deployed adapter.
- Widths: 320, 390, 399, 401, 599, 601, 768, 999, 1001, 1024 and 1440px, plus
  844×390 landscape and a 720 CSS-pixel viewport with scale 2 for reflow. This covers
  both sides of the CSS breakpoints. No navigation shell appears on these login
  screens. The reflow check is not an actual browser-zoom or physical-device test.
- Mobile/landscape/reflow fixture screenshots were visually inspected. Final
  screenshots remain private in the release-evidence folder.

On both `http://localhost:5193` and `http://localhost:5192`, the unchanged deployed
page and `/healthz` returned 200, and anonymous `/session` returned the expected 401.
The new expired/future-marker cards and switch POST were not verified in deployed
containers. The real Microsoft password step cannot be automated by these checks.

## Release preparation and blocker

Current images were tagged from their running image IDs:

- `local/pif-portals-backend:rollback-login-session-20261112`
- `local/pif-tr-portal:rollback-login-session-20261112`
- `local/pif-eam-portal:rollback-login-session-20261112`

Current private overlays were retained in the prepared Compose file chains. Unique
new-image overlays were prepared privately but **not built or applied**. PostgreSQL
backup commands were `docker exec pif-portals-postgres-1 pg_dump -U pif -d pif -Fc
-f /tmp/pif-login-session-20261112.dump`, followed by `docker cp` to the private
release folder. `pg_restore --list` passed. `createdb`, `pg_restore --exit-on-error`
and a schema-history query verified a complete restore in
`pif_login_restore_20261112`; only that disposable database was then removed with
`dropdb`. The original database and retained backup remain intact.

The source has these conflicting pairs:

- V4: `V4__batch_test_cache_tokens.sql` and `V4__pif_portals.sql`.
- V5: `V5__batch_test_prompt.sql` and `V5__portal_notice_labels.sql`.
- V6: `V6__batch_test_request.sql` and `V6__portal_order_reference_and_stage.sql`.

The current local database history already records the portal V4/V5/V6 migrations.
Renumbering or removing migrations without an agreed history policy could damage
compatibility with other environments. None was changed. The full-verification gate
failed, so the runtime image build, migration-only release gate, backend replacement
and subsequent TR/EAM image releases were stopped.

Final inspection confirmed the original container IDs and image IDs for
`pif-portals-pif-portals-backend-1`, `pif-tr-preview` and `pif-eam-preview` remain
unchanged and healthy. Backend readiness returned `UP`. No service named `backend`
was created on the shared Workbench network. No shared service, Workbench, Source,
kind cluster, credential or private overlay was modified.

## Decisions, risks and remaining work

- Nginx proxy routing already covered the new POST. Only CSP needed adjustment:
  form-action now explicitly allows the validated Microsoft host while retaining
  all other restrictions.
- Login-action minimum height changed only to satisfy the accessibility check.
- Independent review caught the idle-expiry sign-out race; the final fix and
  regression cases were re-reviewed without further source blockers.
- Runtime impact is covered by the existing API proxy plus the included Nginx CSP
  change. No new host, egress rule, Secret, configuration, filesystem write,
  replica state, migration or cluster manifest is required by the login feature.
- A separate, approved migration-history repair is required before full Maven
  verification and local release can proceed. Do not bypass tests or rewrite an
  applied migration to force deployment.
- After repair, rerun full verification, build the tested jar image, run the gated
  migration step, replace backend first and then only TR/EAM with current overlays,
  and rerun the real-adapter E2E script until green. Verify all three marker states
  and switch on both deployed URLs, then manually confirm Microsoft reauthentication.
- Prompt URL correctness is covered by backend tests; password-screen behavior
  still depends on Microsoft and was not manually accepted here.

## Agents used

Subagent: java_expert | model: gpt-6.1-sol (high) | task: implement and test backend session markers and account switching.

Subagent: frontend_developer | model: gpt-6.1-sol (medium) | task: implement and test the shared TR/EAM login cards.

Subagent: code_reviewer | model: gpt-6.1-sol (medium) | task: independently review session security, prompt handling and login UI.

Subagent: responsive_design | model: gpt-6.1-terra (medium) | task: check both login screens at mobile, breakpoint-adjacent and desktop widths after release.

The responsive task used built-UI fixtures when the release gate failed; no agent
claims a deployed new-state check. No e2e_tester role was spawned; the primary agent
wrote and ran the redirect/switch browser regression.

Skipped: local release and full deployed new-state E2E, because backend verification failed.
Risk: existing Flyway collisions require a separate repair decision; real Microsoft password acceptance remains manual.

## Follow-up security corrections (12 November 2026)

Fixed both reviewed switch-flow issues. Only switch login receives a cookie-free
request wrapper, so Entra creates a new session even if best-effort logout fails.
The response retains the local session-cookie clear, marker clear, then Entra's
new session Set-Cookie in that order. Switch login failures now return 302 to the
configured app origin's `/?auth_error=SIGN_IN_UNAVAILABLE` login alert. Origin
rejection remains outside the catch; normal login, callback, session and exact
cookie-forwarding code are unchanged.

Files changed in this follow-up:

- `WorkBench_Services/pif-service/src/main/java/com/uobkh/pif/portal/PortalAuthentication.java`: switch-only cookie isolation and failure redirect.
- `WorkBench_Services/pif-service/src/test/java/com/uobkh/pif/portal/PortalSessionStatesTest.java`: real local-HTTP regressions for both portals after logout 401, 503 and transport failure; ordered cookie headers; unchanged normal-login/callback forwarding; switch-failure redirects and ordinary-login error control.
- `PIF_TR_EAM/docs/login-session-states-report-20261112.md`: this appended note.

The test-first run `mvn -B -ntp "-Dtest=PortalSessionStatesTest" test` reproduced
nine expected failures in 65 cases: six old-cookie forwarding failures and three
switch-error redirect failures. With Java 21, the final requested command was:

```powershell
mvn -B -ntp "-Dtest=PortalSessionStatesTest,PortalAuthenticationTest,PortalTokenVersionsTest,PortalControllerTest,PortalPresentationTest" test
```

Result: **89 tests passed; zero failures, errors or skips**. Counts: session states
65, authentication 3, token versions 5, controller 15, presentation 1. The final log
is `WorkBench_Services/pif-service/target/login-session-switch-followup.log`.
File-snapshot/hash comparisons confirmed the source changes are confined to the
two files above; production edits are confined to switchAccount and its imports.
Independent review found no blockers. No platform impact: the redirect uses the
existing validated configured origin, with no new route, host, setting or resource.

Subagent: java_expert | model: gpt-6.1-sol (high) | task: fix switch cookie isolation and error redirects, with regression tests.

Subagent: code_reviewer | model: gpt-6.1-sol (medium) | task: review the switch-only fix and its HTTP regression tests.

Deviations: none. The wrapper avoids changing shared exchange/login signatures.
No Git operations, release, database, frontend or shared-service changes were made.
Full Maven verify and deployed browser/E2E checks were not rerun for this scoped,
no-release correction. The previously recorded Flyway migration collision remains
unaddressed; real Microsoft behavior still requires later manual acceptance.

## Approved Flyway repair and local release completed (12 November 2026)

The approved blocker repair, clean verification and local login release completed.
This section supersedes the earlier blocked-release status; earlier failures are
retained as history. Only the local PIF database was repaired. Shared services,
Workbench, Source files, kind clusters, credentials and unrelated containers were
not changed. No commit, push, branch, stash, staging or Git history operation occurred.

### Source changes and conflict check

Source inspection found no schema/object or ordering conflict: committed V4-V8
change batch/Bedrock objects; V9 creates mailbox objects and adds inbound-email
columns; the portal files change portal objects and pif_order reference/stage data.
Portal V11 still follows V10, and V12 follows both. Committed V7's dependency on
committed V5 is retained. Independent review agreed with this assessment.

Files changed during this step, relative to `C:/Projects/WorkflowSystem/DEV/`:

| File | Change |
| --- | --- |
| `WorkBench_Services/pif-service/src/main/resources/db/migration/V10__pif_portals.sql` | Renamed from untracked portal V4; identical contents. |
| `WorkBench_Services/pif-service/src/main/resources/db/migration/V11__portal_notice_labels.sql` | Renamed from untracked portal V5; identical contents. |
| `WorkBench_Services/pif-service/src/main/resources/db/migration/V12__portal_order_reference_and_stage.sql` | Renamed from untracked portal V6; identical contents. |
| `WorkBench_Services/pif-service/AGENTS.md` | Append-only numbering, approved repair and verified release notes; existing user content preserved. |
| `WorkBench_Services/pif-service/README.md` | Current portal migration references updated. |
| `WorkBench_Services/pif-service/database/sample-local-case-statuses.sql` | Fixture prerequisite updated to V12. |
| `WorkBench_Services/pif-service/database/sample-local-case-statuses.dump.sql` | V12 prerequisite and explicit original inbound-email column list, so V9 defaults apply. |
| `PIF_TR_EAM/AGENTS.md` | Current numbering, completed local release and rollback guidance. |
| `PIF_TR_EAM/POST_IMPLEMENTATION_CHECKLIST.md` | Numbering and actual repair/release verification record. |
| `PIF_TR_EAM/docs/decisions/0001-independent-portals.md` | Approved local repair and completed release note. |
| `PIF_TR_EAM/docs/workflow-integration-assessment.md` | Current portal version reference updated. |
| `PIF_TR_EAM/docs/login-session-states-report-20261112.md` | This appended evidence. |

SHA256 comparisons before and after confirmed identical contents for all three
renamed portal files and all committed V1-V9 files. Versions are unique 1-12.
No test pinned the old portal filenames or version numbers, so no test edit was
necessary. No Java application code, application dependency, runtime setting or
committed out-of-order option was added by this repair.

The dump's old `INSERT ... SELECT *` would supply NULL for V9's new non-null
`extraction_attempts` column. Its explicit original 12-column insert/select list
lets PostgreSQL apply the new default. A clean-schema import verified all 20
fixture emails have the default zero. No fixture identities or notice history
were rewritten on the real database.

### Backup, rehearsal and real repair

Fresh backup (private):

`C:/Projects/WorkflowSystem/DEV/PIF_TR_EAM/.local/login-session-repair-20261112/pif-before-repair.dump`

The PIF backend alone was stopped before this backup and remained quiesced during
the repair/build window, preventing application writes from being lost if restore
became necessary. PostgreSQL and all unrelated services remained running.

The private release directory contains the backup inventory, migration hash
manifest, original/final container metadata, prepared release/rollback overlays,
logs and these one-off helpers: `relabel-history.sql`, `OneOffFlyway.java` and
`invoke-flyway.ps1`. None is a serving or committed configuration change. The Java
helper uses the project's resolved Flyway **12.4.0** libraries and passes database
credentials only through process environment; no credential value appears in a
command or this report. Out-of-order is true only in its explicit `migrate-once`
invocation; normal validation runs in a new process with it false.

The rehearsal restored the full backup to `pif_login_rehearsal_20261112`. A guarded
transaction locked schema history and required exactly the expected six versioned
rows before updating only the three portal rows' version/script fields. Versions
4/5/6 became 10/11/12; installed ranks, descriptions and checksums were preserved.
Flyway then applied committed V4-V9 exactly once. Normal validation/info passed.

An extra fixture import into the populated restored copy initially failed with a
duplicate primary key: that copy already contained the fixtures. This was a test
setup error, not a migration conflict. The disposable copy was restored from the
original backup, then recreated with the migrated schema only for the clean
fixture check, which passed. The real database was still untouched at that point.

The same guarded history update and one-time six-migration application then passed
on **only** `pif-portals-postgres-1`, database `pif`, schema `pif`. Original portal
checksums were confirmed unchanged. The disposable database was dropped; the real
application database and fresh backup remain intact. No real-database restore was
needed because its repair had no failure.

Normal Flyway info for both repaired rehearsal and real databases:

| Versions | State | Meaning |
| --- | --- | --- |
| 1-3, 10-12 | SUCCESS | Applied and resolved. |
| 4-9 | OUT_OF_ORDER | Successfully applied by the approved one-time operation. |
| Pending | 0 | Nothing remains to apply. |

Normal validation accepts all 12 versioned migrations. Flyway's log count of 13
also includes its unversioned schema-creation record. The normal image migration
gate subsequently reported current version 12 and no migration necessary.

### Commands and actual results

All commands ran from the relevant active DEV workspace. Java 21 was selected for
Maven and the private Flyway helper. `<release>` below means
`PIF_TR_EAM/.local/login-session-repair-20261112/`; `<files>` means the exact
pre-existing Compose file chain from `containers-before.json` plus the corresponding
new `backend.release.json`, `tr.release.json` or `eam.release.json`. These chains
retain every current private overlay; their full resolved secret-bearing
configuration was not logged. Only the selected image fields differed.

| Command/check | Actual result |
| --- | --- |
| `git status --short`, `git branch --show-current`, `git ls-files -- src/main/resources/db/migration` | Read-only preflight: existing changes retained, active branch dev, committed V1-V9 distinguished from untracked portal files. |
| Migration source/DDL conflict check and SHA256 comparisons | Passed; no schema/order conflict; all 12 migration contents preserved. |
| `mvn -B -ntp dependency:build-classpath -Dmdep.outputFile=<release>/migration-classpath.txt` | Passed; resolved project Flyway 12.4.0 classpath, no dependency edits. |
| `docker stop pif-portals-pif-portals-backend-1` | Stopped only the application writer for the repair window. |
| `docker exec pif-portals-postgres-1 pg_dump -U pif -d pif -Fc -f /tmp/pif-login-repair-20261112.dump` | Passed, fresh custom-format backup. |
| `docker cp ...:/tmp/pif-login-repair-20261112.dump <release>/pif-before-repair.dump` | Passed. |
| `docker exec pif-portals-postgres-1 pg_restore --list /tmp/pif-login-repair-20261112.dump` | Passed; inventory retained privately. |
| `createdb -U pif pif_login_rehearsal_20261112`, then `pg_restore -U pif -d pif_login_rehearsal_20261112 --exit-on-error <backup>` inside the PIF PostgreSQL container | Passed; disposable full restore. |
| `psql -U pif -d pif_login_rehearsal_20261112 -v ON_ERROR_STOP=1 -f <relabel-history.sql>` | Passed; exactly three guarded portal rows relabeled. |
| `invoke-flyway.ps1 -Mode migrate-once -Database pif_login_rehearsal_20261112` | Passed; exactly six committed migrations applied. |
| `invoke-flyway.ps1 -Mode validate-info -Database pif_login_rehearsal_20261112` | Passed with normal configuration; 12 applied versions, pending=0. |
| `psql ... -d pif_login_rehearsal_20261112 -f <sample-local-case-statuses.dump.sql>` against populated copy | Initial auxiliary check failed on existing fixture IDs; real DB untouched. |
| Disposable-copy restore reset, migrated schema-only export/restore and repeat fixture import | Passed; 20 emails, all with extraction_attempts default 0. |
| Same guarded relabel SQL against `-d pif` | Passed; portal checksums preserved. |
| `invoke-flyway.ps1 -Mode migrate-once -Database pif` | Passed; exactly V4-V9 applied once. |
| `invoke-flyway.ps1 -Mode validate-info -Database pif` | Passed with out-of-order false; all 1-12 applied, pending=0. |
| `dropdb -U pif pif_login_rehearsal_20261112` inside the PIF PostgreSQL container | Passed; only the disposable copy removed. |
| `mvn -B -ntp clean verify` in pif-service | **Passed: 233 discovered, 228 passed, zero failures/errors, five skipped.** Docker/Testcontainers checks executed. The five PortalDatabaseTest skips require their separate disposable-DB environment, which was not provided. |
| `npm exec --workspace shared -- vitest run --config ../vitest.config.ts` | Passed: 13/13. |
| `npm run build:tr`, `npm run build:eam` | Both passed; existing non-failing TanStack directive bundling warnings remain. |
| `docker compose <files> config --format json`, compared privately to current configuration | All three passed; only intended image fields differ. An early optional test-report probe found no file while Maven was still running; final reports were subsequently checked. |
| `docker compose <backend files> build pif-portals-backend` | Passed, using the clean-verified jar. |
| `docker compose <backend files> --profile tools run --rm --no-deps migrate` | Passed normally; schema version 12, nothing to migrate. |
| `docker compose <backend files> up -d --no-deps --no-build --wait pif-portals-backend` | Passed; backend replaced and healthy before frontend images were built. |
| `docker compose <TR files> build web`, and corresponding EAM command | Both passed. |
| `docker compose <TR files> up -d --no-deps --no-build --wait web`, then corresponding EAM command | Both passed; only their selected web containers replaced. |
| `docker exec <TR/EAM container> nginx -t` | Both deployed configurations passed. |
| Backend `/actuator/health/readiness` via `docker exec ... curl -fsS` | Passed, UP. Running jar SHA256 matches the tested host jar. |
| Browser E2E command below | Passed all six portal/state journeys on first post-release run. |
| Deployed responsive command below | Passed all 78 portal/state/viewport cases. |
| `git diff --check` in pif-service, TR and EAM; final read-only status checks | Passed; unrelated existing dirty work retained. |

One combined release shell call was rejected by automatic policy before execution.
The narrower, separately scoped migration-gate and rollout commands then completed;
no rejected action ran and no approval bypass was used.

### Images, health and rollback

Built and deployed, in backend-first order:

| Image | Replaced container | Final state |
| --- | --- | --- |
| `local/pif-portals-backend:0.1.0-SNAPSHOT-login-session-20261112` | `pif-portals-pif-portals-backend-1` | Healthy; readiness UP; tested jar hash matches. |
| `local/pif-tr-portal:0.1.0-login-session-20261112` | `pif-tr-preview` | Healthy; localhost:5193 page/healthz 200. |
| `local/pif-eam-portal:0.1.0-login-session-20261112` | `pif-eam-preview` | Healthy; localhost:5192 page/healthz 200. |

All 37 unrelated containers retained their original container and image IDs,
including PostgreSQL, shared Entra and existing Workbench/kind containers. Backend
Workbench-network aliases are only its container name and `pif-portals-backend`;
no `backend` service/alias was created. There is no persistent out-of-order
application environment setting. Serving Flyway remains disabled.

All three existing `rollback-login-session-20261112` tags still point to the original
images. Private rollback overlays were prepared but not applied; no deployment
failure occurred, so no rollback was needed. If rollback is required later, restore
the old **serving** images only with the existing file chains plus the prepared
rollback image overlays. Do not run the old migration bundle against relabeled
history. Database backup restore is a separate operation for an actual DB failure;
none occurred on the real repair.

### Deployed E2E and UI results

Using the already-installed Playwright through
`PIF_PLAYWRIGHT_MODULE=C:/Projects/PlayWright_Test/node_modules/playwright-core`:

```powershell
node shared/tests/login-session.e2e.cjs
node shared/tests/login-session-responsive.e2e.cjs
```

Both exited 0 against the actual deployed portals and adapter APIs. Only Microsoft
navigation was stubbed in the first test; the responsive run used no API fixtures.

| Portal | Confirmed behavior |
| --- | --- |
| TR — http://localhost:5193 | Initial card and no prompt; expired-marker exact message and prompt=login; future-marker timeout card with both actions; Sign in again has no prompt; native switch POST sends exact Origin/returnTo, redirects with one prompt=select_account, clears marker, then returns to the initial card. No unexpected console errors, failed requests or HTTP errors. |
| EAM — http://localhost:5192 | The same three-state, redirect, POST, marker-clear and console/network checks passed independently. |

Anonymous `/session` 401 is expected and excluded from unexpected-error counts.
Both portals were checked across 13 configurations for each of three states: 320,
390, 399, 401, 599, 601, 768, 999, 1001, 1024 and 1440px; 844x390 landscape; and
720 CSS px with scale 2 for simulated 200% reflow. All 78 cases passed overflow,
clipping, action separation, keyboard focus and 44px target checks. Actual deployed
mobile/desktop screenshots of each portal were visually inspected. This is not a
physical-device or true browser-zoom test.

Logs: `<release>/maven-clean-verify.log`, `migration-gate.log`,
`rehearsal-validate-info.log`, `real-validate-info.log`, build/rollout logs,
`deployed-login-e2e.log` and `deployed-responsive.log`. The existing responsive script
keeps screenshots in `.local/login-session-release-20261112/`. No credentials,
identity-bearing cookies, tokens or complete authorization URLs were recorded in
these release/browser artifacts or this report.

### Decisions and known limitations

- The one-time out-of-order operation uses private project-version libraries;
  no permanent flag or application-code change was needed.
- The fixture column-list fix is necessary compatibility work discovered before
  migration. Migration contents and checksums remain untouched.
- No additional platform change is required. Existing API routing, CSP changes
  from the login feature, transport guards and disabled business workers remain.
- Cloud rollout, real Microsoft password interaction and signed-in multi-user
  business acceptance were not performed. The actual Microsoft password step
  still needs manual acceptance; stubbed redirects prove the requested prompt URL.
- Five isolated portal DB tests were skipped; the full suite's other 228 tests,
  local repair rehearsal and normal image migration gate passed.

Subagent: database_architect | model: gpt-6.1-sol (high) | task: check portal migrations against V4-V9, renumber migrations and update references/fixture compatibility.

Subagent: code_reviewer | model: gpt-6.1-sol (medium) | task: review migration renames, repair safeguards and fixture compatibility.

Subagent: responsive_design | model: gpt-6.1-terra (medium) | task: check the deployed login cards across viewport sizes and inspect both portals visually.

Skipped: real Microsoft reauthentication, signed-in business acceptance, physical devices and cloud rollout.
Risk: retained old images are serving-only rollback targets; never run their old migration bundle against repaired history.
