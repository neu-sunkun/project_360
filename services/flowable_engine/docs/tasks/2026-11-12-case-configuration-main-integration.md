# Case Configuration main Source integration — 12 November 2026

Integrated the Case Configuration personal-authoring implementation into
`C:\Projects\WorkflowSystem\Source`, branch `dev`, HEAD `88ab75c`.
The six production configuration Java files are byte-identical to be1f.
Existing Workflow Service source was preserved byte for byte. No helper agents,
commits, staging, branches, pushes, deployments or live application replacements
were used; be1f and 087a were read-only sources.

## File inventory

Paths below are relative to the main Source checkout. Existing unrelated changes
are excluded from this task inventory.

| File | Change |
| --- | --- |
| `services/case-api/src/main/java/com/uobkh/caseapi/configuration/ConfigurationAuthoringAccess.java` | be1f Gateway bearer/session/domain/actor verification, current editor/publisher roles, existing ServiceJwt target validation. |
| `services/case-api/src/main/java/com/uobkh/caseapi/configuration/ConfigurationAuthoringController.java` | be1f authenticated structured-authoring HTTP endpoints. |
| `services/case-api/src/main/java/com/uobkh/caseapi/configuration/ConfigurationAuthoringDtos.java` | be1f revision-bound command, content, snapshot, history and paging JSON contract. |
| `services/case-api/src/main/java/com/uobkh/caseapi/configuration/ConfigurationAuthoringService.java` | be1f transactional owner drafts, revision history, independent publication and explicit restart. |
| `services/case-api/src/main/java/com/uobkh/caseapi/configuration/ConfigurationController.java` | be1f legacy configuration mutation rejection; published reads retained. |
| `services/case-api/src/main/java/com/uobkh/caseapi/configuration/ConfigurationService.java` | be1f approved-publication application to operational routing/numbering and configuration audit. |
| `services/case-api/src/main/resources/db/migration/V11__configuration_personal_authoring.sql` | Additive be1f authoring tables, existing configuration capture, active-owner uniqueness and append-only history triggers. |
| `services/case-api/src/test/java/com/uobkh/caseapi/configuration/ConfigurationAuthoringAccessTest.java` | be1f identity/session/domain forwarding and rejection of legacy writes. |
| `services/case-api/src/test/java/com/uobkh/caseapi/configuration/ConfigurationAuthoringPostgresTest.java` | be1f baseline plus 087a independent-editor/immutable-publication regression and standalone migration subprocess; baseline target remains 10. |
| `services/case-api/src/test/java/com/uobkh/caseapi/configuration/ConfigurationPublicationBoundaryTest.java` | 087a regression rejecting legacy direct publication. |
| `services/case-api/src/test/java/com/uobkh/caseapi/live/CaseRecoveryPostgresTest.java` | Update latest-migration assertion from 10 to 11 so the existing explicit fixture suite accepts V11. |
| `services/case-api/AUTHORING.md` | 087a operational guide corrected to current workbench-rbac settings, ServiceJwt transport, V1–V10 baseline and unresolved release gates. |
| `docs/configuration-authoring.md` | Newer 087a behavior guide, corrected for main Source security/migration baseline and actual Gateway settings. |
| `docs/tasks/2026-11-11-configuration-personal-edit-verification.md` | Preserve 087a verification record with explicit historical provenance; its old frontend/Email/browser results are not claimed for this integration. |
| `docs/superpowers/plans/2026-11-11-personal-configuration-drafts.md` | Preserve 087a plan with historical provenance and main-checkout settings/baseline note. |
| `AGENTS.md` | Add dated Case Configuration authoring and release-gate note. This file is Git-ignored locally. |
| `HANDOFF.md` | Add dated integration/compatibility and release-gate note. This file is Git-ignored locally. |
| `docs/tasks/2026-11-12-case-configuration-main-integration.md` | This integration report and complete generated-file inventory. |

Both optional extras were omitted: be1f role-denial messages already preserve
`CONFIGURATION_AUTHORING_FORBIDDEN`, and dev's `MigrateApplication` was retained
unchanged. The 087a transport implementation, transport test, application.yml
and migration-program copy were not ported. No production configuration settings
were changed. Documentation uses `workbench-rbac.base-url` / `WORKBENCH_RBAC_URL`
for the Gateway origin. The flag used at the time was removed by N10. Checks found none of the
three prohibited obsolete setting names in the imported files.

## Verification

| Environment and command | Result |
| --- | --- |
| Windows Java 21.0.13, Maven 3.10.0: `mvn -f services/case-api/pom.xml -B -ntp clean verify` | BUILD SUCCESS: 95 discovered, 68 passed, 0 failures/errors, 27 skipped because RECOVERY_PROBE_DB_URL was absent. All seven authoring/publication tests passed. |
| Windows Java 21.0.13, Maven 3.10.0: `mvn -f services/workflow-service/pom.xml -B -ntp clean verify` | BUILD SUCCESS: 266 discovered, 265 passed, 0 failures/errors, 1 skipped. The skipped PostgreSQL history-trigger test assumes PostgreSQL but this class uses H2. |
| Linux Java 21, `maven:3.9-eclipse-temurin-21`: `mvn -f services/case-api/pom.xml -B -ntp clean verify` with disposable recovery fixtures | BUILD SUCCESS: 95 discovered, 95 passed, 0 failures/errors/skips; includes all authoring/publication and 27 recovery/broker/snapshot/result fixture tests. |
| Frontend: `npx vitest run --configLoader native --pool threads --maxWorkers 2 --testTimeout 15000 flowable/workflow-platform/src/pages/CaseConfigurationPage.test.tsx flowable-shared-components/src/components/StructuredAuthoringWorkspace.test.tsx` | 2 files, 18 tests passed, 0 failed/skipped. Frontend source remained read-only. |
| `graphify update .` | Completed: 4,712 nodes, 14,094 edges, 296 communities; final rerun after the V11 expectation correction found no topology changes. |
| `git diff --check` | Passed for tracked modifications. |

No Windows Java socket failure occurred. Linux Case verification was added to
exercise all 27 explicit fixture tests, rather than accept their default skips.
It runs the final V11 migration assertion correction; the earlier Windows Case
run skipped that test. Linux Workflow rerun is unnecessary because its Windows
suite passed without the reported loopback problem.

The Linux runner mounts the main Source checkout at `/workspace`, the existing
Maven repository cache, and `/var/run/docker.sock` for Testcontainers, and sets
`TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`. Its isolated Docker network
provides disposable PostgreSQL database `recovery_probe` and the existing test
broker hostname contract. No shared application database or broker was used.
The disposable Maven runner, PostgreSQL, RabbitMQ and their isolated network
were removed after successful verification; no task fixture container remains.

Raw build/test logs remain in the Windows temporary directory under
`case-authoring-case-windows.log`, `case-authoring-workflow-windows.log`,
`case-authoring-case-linux.log` and `case-authoring-vitest.log`. Final Case
Surefire XML in `services/case-api/target/surefire-reports` is from the Linux run;
Workflow XML in `services/workflow-service/target/surefire-reports` is from Windows.

Graphify initially crashed in Windows `os.execvpe` while pinning its hash seed
(exit `0xC0000005`). A Python-interpreter retry completed, and explicitly setting
`PYTHONHASHSEED=0` made the final normal CLI run complete without re-exec. The
command refreshes the code graph, not document semantic extraction; it reports
11 unsupported-extension files skipped and 124 community names regenerated from
hubs because the saved label set changed. No LLM cost was incurred.

## Frontend contract check

Read-only inspection covered `structuredAuthoring.ts`,
`CaseConfigurationPage.tsx`, `CaseConfigurationDetailPage.tsx`,
`CaseConfigurationAuthoringPage.tsx`, `StructuredAuthoringWorkspace.tsx` and
their shared API/types. All 13 structured-authoring method/path contracts match
`ConfigurationAuthoringController` under `/api/v1/configuration-authoring`:

| Method/path suffix | Request JSON/query | Response |
| --- | --- | --- |
| `GET /access` | None | domain, actor, editor, publisher; domain is CASE_CONFIGURATION. |
| `GET /mine`, `GET /candidates` | page, size | Page of draft summaries. |
| `POST /drafts` | resourceKey, optional content | Snapshot. |
| `GET /drafts/{id}` | UUID id | Snapshot. |
| `PUT /drafts/{id}` | revision, content | Snapshot. |
| `POST /drafts/{id}/validate` | revision | valid, errors. |
| `POST /drafts/{id}/submit`, `POST /drafts/{id}/archive` | revision, note | Snapshot. |
| `POST /drafts/{id}/restart-latest` | revision, publishedVersion | Snapshot. |
| `GET /drafts/{id}/revisions` | page, size | Page of saved revisions. |
| `GET /drafts/{id}/revisions/{revision}` | UUID id, positive revision | Snapshot. |
| `POST /drafts/{id}/publish` | revision, contentSha256, baseVersion, note | Snapshot. |

Draft summary fields match exactly: id, resourceKey, owner, revision, baseVersion,
state, note, updatedAt, publishedVersion, latestPublishedVersion, staleBase.
Snapshot fields match: draft, content, contentSha256, latestPublishedVersion,
contributors, canPublish, staleBase. Content fields match: code, name, description,
workflowDefinitionKey, numberingScheme; the scheme contains prefix, effectiveFrom
and effectiveTo with ISO dates/nulls. Revision fields match: id, revision,
baseVersion, state, note, action, actor, occurredAt, contentSha256. Page fields
match: items, page, size, totalElements, totalPages. UUID/Instant/LocalDate map to
the strings expected by TypeScript; nullable fields and all four states match.
The shared client's optional forkLegacy field is Email-only; Case never sends it.

The existing published reads intentionally live in `ConfigurationController`,
not the authoring controller: `GET /api/v1/request-types`,
`GET /api/v1/request-types/{id}`, `GET /api/v1/request-types/{id}/audit` and
`GET /api/v1/workflow-catalog/main`. Their methods, paths and DTO fields match the
Case list/detail/editor callers. Audit additionally retains first/last paging.
Display-name lookup remains the existing Workflow Service endpoint
`GET /api/v1/directory/users/{id}`, consumed through Gateway.

The passing frontend tests cover catalogue/detail/history rendering, Gateway
draft open/save, wrong-domain denial, same-route resource changes, StrictMode
open/resume, Create behavior, explicit retry, and stale/historical read-only
behavior. No frontend source, API origins or authentication configuration changed.

## Limitations and release follow-up

Live browser/E2E checks of the Case Configuration catalogue, published detail
and authoring/review screens were skipped as explicitly instructed: verifying
this new backend contract live requires deployment, blocked by unresolved
single-writer/backup gates. The Vitest fixtures and PostgreSQL lifecycle tests
are not a live browser acceptance claim. No new browser E2E file was added in
the read-only frontend repository.

Retain current JWT/TLS/session/RBAC checks, active pod templates and storage.
Before separately authorized release, resolve single-writer/backup gates, freeze
legacy writers, apply the standalone V11 migration gate, deploy a compatible
Case API and confirm real Gateway/browser behavior. Retain additive authoring
history/publications on rollback and the legacy-write rejection boundary.
Source integration is complete without a Git commit or deployment handoff action.
Final scope/diff review found only the listed task additions on top of the initial
dirty checkout; initial Workflow source hashes and frontend Git status match.

## Generated graph files

The following local ignored graph artifacts were refreshed or created by the
requested update; hashed files are AST cache entries, not additional source edits.


| File | Change |
| --- | --- |
| graphify-out/.graphify_labels.json | Updated community-label metadata/signature. |
| graphify-out/.graphify_labels.json.sig | Updated community-label metadata/signature. |
| graphify-out/.graphify_root | Recorded current scan root. |
| graphify-out/2026-11-12/.graphify_analysis.json | Automatic pre-update backup of the previous graph artifact. |
| graphify-out/2026-11-12/.graphify_labels.json | Automatic pre-update backup of the previous graph artifact. |
| graphify-out/2026-11-12/cost.json | Automatic pre-update backup of the previous graph artifact. |
| graphify-out/2026-11-12/GRAPH_REPORT.md | Automatic pre-update backup of the previous graph artifact. |
| graphify-out/2026-11-12/graph.json | Automatic pre-update backup of the previous graph artifact. |
| graphify-out/2026-11-12/manifest.json | Automatic pre-update backup of the previous graph artifact. |
| graphify-out/cache/ast/v0.9.67-s4/03ea550964a4821959330ec128e49e6f8b39b09234f1e41eff0ff600375a08fc.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/0df6feb30c71b002f96015cc083e9aeb3c035621a05b05e4d98bb3a5fa216e77.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/0fdff27739b86b3357ed5e0a9c39e20ae803e6c94927bb53e85b87dd1633db12.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/1b4d351900a90bb9495d24f3d127c18813c1159c222a62e5ff02a99ff9b77ae0.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/20027bd70fa3e8560463422853ec6a0b7e202c6ca675e060b5ba484bda32e976.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/24c3e68f539702b5d2c8c66998d67a385e23998b8ea077f77630a4cdad4b5980.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/258a336632874c744c69d8f50a03805604e246f62a21185f9e4db5708b16024f.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/30b390acfa6a81cfbc71039f0d13691be4dfe4d4926d2f057f1ad7fb3c9bdf98.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/319a23b9fa5ba4e613c9833452034eb360c76c916374f82582d7125f52bbebf7.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/32804b9dbf0c02b6b114f229835c93d05afc478f6a8bca0e86439c4dde6b6a5a.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/3500aa45bf5299efbb80b26692acb0b137e9a80fdea2caaf706d19fb2b0bb4e8.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/37e19521f9f8ada8efc35c62cbe63da100283ab7501bc7c3fd337f2b1083f349.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/3e5880055bdde8f624e2b609f46d4ae647ffcf4990e160c79417c2b5a46ecfab.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/3ea62f210f150c9fd306bd510dcd058a9317e32f604d62c19a8d9f3d17d66e4f.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/401ad440d49dfdafe172e3682523f6fb94029d34adf034655dbfe519844e3095.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/41189720f5afcca85ffce0c753a6e29549b762d5ce7d74466790627f37b124d0.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/472a1bdcc2de2f59316c9a913306ccf0cdabbc235fd99fdb05382ff488daa389.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/4a387c502471606ed2cb63689362283ef492c0e1333180400bbc6c5e2a2dd0ac.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/4aae695f8ce41c5b107302b7ea43ab563fbe8ea4b8d95702ca12dbb52b8bff12.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/579f0d75bf209f1ea8297b44b900ce093acc650fd51beee709d89fb70a71062e.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/5e2c143485a4a30ffa7c4c71cb54b3598233df1267b8ee4fa7b4248bfacc24ac.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/63b4d1b2d7dca2b3614b2a8cce8b763daf6de19874e9e733862b1b58047825c2.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/640f27a08c5ecd044dda19e1488796fca7c79cbeec2135ad343f55f4eec5210a.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/64270508b9c0599c95d7bfb0a279ef3392389e666c85d89fa6047024791c9976.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/66f22e572e33245a8fc1024230574b6cd495baa44638771cc92f9461f02715a5.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/679f32a1a7f882cd0e5564f88512bb7cced068644d7f22ce44b720a392f565b8.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/67fa38b7b2f20f89ddef630b8979451a947af1deff1b2a2fef85a3f90c07d035.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/71f3f43d9af16d353845703254a3fdf0b2fe96399a6fd97dff0cca1f1877df15.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/73f2a6dd8f61f94fd216e53120db65ce4a15dce5c2bf12a91be66e505446b213.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/742a5a3321c5b6200d96d068a478e4a839828e3e4d45304b72cb0add2927c38d.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/79574fbcb293322257cfb2d210198be02fa32e8566171287309e45d6f981bfe4.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/79fbc70efc2468bab33e650dcf0d7aefb07ee807dedc4892131ba0e3d0d62182.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/7a32ac18fdcfedfa48aeaa71bb976bc0626f6c2fa358556fd87dd92040a3aa77.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/7b5cf025a37b5791d5f064394908f1d4880085560d55281f0649f4b1322fd553.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/7f39dfadd8eb368b04570e14adf90b870bd808f2b8b1b0839fb20c05882a6f99.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/8a6673dae675ffd2ac835e396a49cc75319863bec6383eaa7d7b66dc779a863d.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/8d14206eda78cd4b10667c312748a92b84e26b34a84c83d4cad06c23aa93fb90.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/930a54df5e635847e07bce4add92fc24eb8dca658557586e21cacb8c95948eba.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/97e601036b058572ce53e40f005c9706fcab897c950c13bc7bba29cf586a9dce.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/98d19328534c24e52b0eaaddf9e6c5823c5d930390cf7933429c8efad48faa16.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/9eee82a2dc8169b756310d52af257a60528861660030ec9610e6f83dd7c3df6c.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/a81d492e31bfd4ee72b9a410958bfc188742349dce3bbb0d9a35a675fb4a7f6e.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/aca7524e857ca2143d3ec58fde9f00e7142c0176a87356c2bf2dc9b2255ce056.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/adfecb769601b60a871f7d7940eb2b4e323801c8350aaef4ffa92cc618e7140f.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/b28b09e4a411ecc58e03e42cf174c8c536228f6c2f312ad6a2316bf605dfba65.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/b458fdf08119db47432f7b16657ad9e45f89038f4d867a1177b1c37b5709490b.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/b4cd4ea9f3711b39eb0208dd2e36047c4affd233b62678783fb7d147f1960e1a.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/b722f0e20a82183079190933ae925fc9b9524176c45bd7b2c4dbbdc56594c78b.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/c9cc004f5ecec663db89935ceefe92ff70b631a1f03fc696b05fe264f0c39a54.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/cb65a43c2d9b6a519304105c627909fd405f8bcb503e0483f029a541f48d1d15.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/d3b5af9dae8b8799fae57398135877e0ae2dcc840b449a399b6ffa33913ab86b.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/dca0e8aab2fbdd2ca1a210da2b0e9b5764cb066107039a2d06f0b2c5d9d70b4a.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/e3d0044104eeffbd2bd7753171c3f5fa47fafdb3df79b6fc9b56b84399038dd5.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/eee4e7144c576eaf623e7a3ae3c60040c7da37ca9ae3e170d021b251b19af9bb.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/f47ec8159366bb1dfe7dcc676a22a6c7afd8e54448a1dbcb44cde25ac1c7f2bd.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/f5f1b405cd50df8f3c7ab0472856d35a6a5948f7fa46990dd3f02340fb505ac9.json | Generated AST cache entry. |
| graphify-out/cache/ast/v0.9.67-s4/f6c8dc607d0aa1397ec7dbe1a5320dfeef71b26daaa6b723791b262702890c46.json | Generated AST cache entry. |
| graphify-out/cache/stat-index.json | Refreshed code-file stat index. |
| graphify-out/GRAPH_REPORT.md | Regenerated graph audit report. |
| graphify-out/graph.html | Regenerated interactive graph. |
| graphify-out/graph.json | Refreshed knowledge graph. |
| graphify-out/manifest.json | Updated scan/hash manifest. |
