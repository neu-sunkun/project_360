# PIF TR/EAM: implementation and remaining work

Prepared 4 November 2026. This records local implementation, not production acceptance.

## Implemented locally

The TR business views are Awaiting Review (including newly received orders),
Awaiting Acceptance, Returned for Correction and Completed. V12 supplies stable
PIF-YYYY-MM-NNNN references with a counter per Singapore month starting at0001.
Linked Workflow Case numbers are retained separately. Completed requires a client
completion marker; EAM acceptance alone leaves Awaiting Acceptance unchanged.
The client acceptance command and all three portal-to-Workflow action integrations
remain future work; see `docs/workflow-integration-assessment.md`.

`../WorkBench_Services/pif-service/database/sample-local-case-statuses.sql`
creates five synthetic records in each business view (20 total) for existing TR123/EAM firmABC
mappings. Completed is simulated and its audit says so. No real sends, cases,
access mappings or acceptance evidence are created. Run only against local data.
The initial local set was inserted after a successful backup restore and the portal
reference migration (originally V6, now V12):
references0007–0010 cover the four views; the six retained records use0001–0006.
The expanded set preserves those first four samples and adds16 more.
The adjacent `sample-local-case-statuses.dump.sql` exports only the20 status
synthetic records and their parent records. Its earlier restore was verified in an
empty portal V6 schema (now V12); it excludes identity mappings and genuine acceptance evidence. Use the
seed script for safe reruns in the existing local database, and the dump for a
clean local restore. Retain the active private status-release Compose overlays on
future releases so images and the existing token/credential settings remain intact.

TR status pages and EAM outstanding/accepted pages sort by the owning email's
received time descending before pagination, with stable descending UUID ties.
Client cells show `Client Name [Account number]`. Synthetic account strings have
seven random digits and can start with zero. The owner-run
`refresh-local-sample-clients.sql` refreshes only audit-proven local fixtures and
appends revised synthetic notices; old snapshots and acceptance evidence remain
untouched. Only current synthetic notice revisions are listed, while real business
notices retain every sent version. No new migration or Workflow action is involved.
The local refresh covers all26 synthetic orders, including the20 status samples.
The current dump includes only current synthetic notice revisions; earlier snapshots
and any earlier acceptance evidence remain in the local database and private backup.
The status samples mix simulated client registration flags: three true and two
false per status. Other three-row sample groups alternate true/false/true.
`refresh-local-sample-registration.sql` applies this local-only mix without changing
real register data, portal identity mappings, business stages or historical evidence.

- Separate TR/EAM production entry points and Docker images, using one npm workspace
  and a shared confidential-login/API package. Existing table styling and rounded frames remain.
- PIF PostgreSQL database/schema on `127.0.0.1:15437`, persistent volume
  `pif-portals_pif-pgdata`. It is separate from Workbench, sharedservices and the
  retained legacy Node PIF file-data volume. Private credentials are in `.local/`.
- Explicit migration-only jar mode and a gated cloud migration Job template. Serving
  startup does not run Flyway. V10 adds mappings/notices/acceptance; V11 widens display labels.
- Shared Entra server-side login adapter in Java pif-service, independently verifying
  signatures, issuer, audience, tenant and expiry. Tokens never reach the browser.
- Separate TR/EAM HttpOnly cookies. Unsafe requests require exact Origin and session CSRF.
- Explicit tenant/object-ID mappings to a TR code or EAM firm. No users were granted access.
- TR list/detail/save/preview APIs enforce current TR ownership. EAM APIs expose only
  minimal per-client notice snapshots for the mapped firm. Acceptance binds exact
  notice/version and writes append-only identity/time evidence and order audit once.
- New notices are captured in the existing order-send/outbox transaction. Account-firm
  changes affect future snapshots only. No historical notices or orders are backfilled.
- Local mailbox, workflow-task/outbox workers and Bedrock are disabled. No emails are sent.

## 1. Register the Microsoft Web redirect URIs (administrator required)

The attempt using the existing confidential application credential returned HTTP403.
No permission grants or credential changes were attempted. The shared-service entries
exist locally, but successful browser sign-in still requires this external registration.

In Microsoft Entra admin center, open **App registrations**, select the existing app
used by Workbench/shared Entra, then **Authentication → Web → Add URI**:

```text
http://localhost:5193/api/auth/entra/callback/pif-tr
http://localhost:5192/api/auth/entra/callback/pif-eam
```

Save both as **Web**, not SPA. Retain every existing Workbench redirect URI and other
authentication setting. Do not paste secrets into frontend config or create broader
Graph permissions merely to automate this change.

The local addresses are:

- TR: `http://localhost:5193`
- EAM: `http://localhost:5192`

Use `localhost` consistently; `127.0.0.1` is a different configured origin. Production
origins need their own exact HTTPS Web callbacks, secure cookies and protected private
transport. If separate production Entra registrations are chosen, provision their
credentials/scopes deliberately; local entries currently reuse the existing OAuth client.

The resource's access-token version can differ from the v2 authorization endpoint.
The working local Gateway explicitly accepts versions1.0 and2.0. PIF must match that
configured trust: each app's server-side `token-versions` selects the accepted versions
and `v1-audience` supplies the exact registered URI. Default remains v2-only elsewhere.
No signature, tenant, issuer, audience, expiry or delegated-user check is disabled.
Microsoft may reuse its existing SSO session without showing a credential form;
returning to PIF should then resolve a portal session or show Access not configured.

## 2. Provision verified identities and account-to-firm mappings

Entra authenticates the person; PIF's business mapping authorizes their records.
Prefer the authoritative TR/client register for the long term. Until its source/API
is selected, an administrator explicitly provisions mappings in the PIF database.
Use the user's Entra **tenant ID and object ID**, not display name/email/domain.

Owner-run psql scripts in the sibling Java repository:

- `../../services/pif_service/database/provision-portal-identity.sql`
  requires `tenant_id`, `object_id`, `portal` (`tr` or `eam`) and `scope_key`
  (the exact TR code or firm key).
- `../../services/pif_service/database/provision-account-firm.sql`
  requires `account_number` and `firm_key` from a verified register.

Pass these as psql variables using the existing secure connection, then run the script
with `-v ON_ERROR_STOP=1`. No real identities or client records belong in source control.
An unmapped user can sign in but sees **Access not configured**. To revoke access,
disable the corresponding `pif.portal_identity` row. Reads/writes recheck current mapping.
The same identity needs an explicit mapping in each portal if it requires both.

EAM external users need the agreed guest/B2B onboarding and application assignment.
Do not assume that anyone in another tenant or with a matching email domain is allowed.

## 3. Connect the authoritative register (remaining implementation)

The existing PIF `LocalRegister` is still a synthetic JSON fixture. Select the actual
TR/client register API or database, define stable account/TR/firm identifiers, and
implement its authenticated, bounded adapter. Cover ownership changes, missing records,
offboarding and errors. Never silently treat a lookup failure as successful ownership.
Administrator mappings are an explicit local starting point, not a production register.

## 4. Implement the secured Workflow/Case connection (remaining implementation)

This is a code integration gap, not a setting that can safely be switched on now.
PIF's existing `WorkflowClients` sends legacy `X-Actor` headers. The active local
Workflow/Case APIs require original verified Entra identity, an exact active Gateway
session and the configured service-JWT trust, plus current Case/task authorization.

Implement and test that supported Gateway/session path before enabling portal submission
or return. Preserve creator/current-approver checks, independent business authorization,
transaction boundaries, idempotent retry, and all existing JWT/TLS/role guards. Never
substitute a machine identity for user authority or disable downstream authentication.

`pif.portal.workflow-commands-enabled` currently defaults to `false`; the backend rejects
these commands and the UI explains their unavailability. Do not turn it on as a shortcut.
Draft saving and EAM acceptance are independent. Configure and verify the Notification
template API before using real email previews. Workers stay off until the single-writer,
broker and downstream trust checks are complete. The legacy Node writer stays stopped.

EAM acceptance records an acknowledgment of the referenced notice; it does not alter
workflow stages, resend mail, establish delivery confirmation or add EAM email CCs.
Confirm register-based recipient policy and business-calendar/due-date rules separately
before implementing those changes. No arbitrary due dates or new recipients are inferred.

## 5. Browser acceptance after registration and mappings

- Sign into each portal; verify the expected display name and assigned TR/firm.
- Reload and deep-link into a permitted order. Test Back navigation and sign-out.
- Verify TR A cannot list/read/edit TR B's order, including by changing a URL/request ID.
- Verify an EAM firm cannot list/accept another firm's notice or a different version.
- Verify no raw order email/internal pricing/other-client data appears in EAM responses.
- Test two users accepting the same notice concurrently: one acceptance/audit event.
- Disable a mapping and verify the next operation is denied. Test session expiry and
  cross-origin/invalid-CSRF rejection. Check that credentials/tokens do not enter storage.
- Confirm that both portal applications can be deployed independently and Workbench
  authentication/Cases still work. A real signed-in multi-user check remains required.

## 6. Releases, rollback and source control

From this folder, `npm ci` installs the shared workspace. Build only the selected app:

```powershell
npm run build:tr
docker compose -f TR/compose.yaml -f TR/compose.portal.yaml up -d --build --wait

npm run build:eam
docker compose -f EAM/compose.yaml -f EAM/compose.portal.yaml up -d --build --wait
```

For backend releases, run the Java repository's verification first. Build its tested
jar into the image, back up the PIF database, run the migration-only service, then
replace only the backend. Do not run a Maven build inside the runtime Dockerfile.

```powershell
docker compose -f compose.backend.yaml build pif-portals-backend
docker compose -f compose.backend.yaml --profile tools run --rm migrate
docker compose -f compose.backend.yaml up -d --no-build --wait pif-portals-backend
```

Never use `down -v` against retained databases. Keep tested backups and verify restore
before business use. Separate owner/migration and least-privilege serving DB credentials
for production; local bootstrap currently owns only its dedicated PIF database.

The backend service name is `pif-portals-backend`, including on the shared Workbench
network. Do not rename it `backend`: Compose advertises service names on every
attached network, and `backend` belongs to Workbench's Gateway. When upgrading from
the former service name, stop and retain the old backend container before starting
the renamed service with the same tested image. Do not run both serving containers.
This local DNS correction needs no image rebuild, schema or cloud platform change.
Retain the current private release overlay when invoking Compose. Its backend
service key must also be `pif-portals-backend`; changing that key preserves the
tested image override without recreating the old colliding service.

The private shared-Entra override is `.local/entra.portal.override.json`. Retain it with
the existing Entra Compose files on future local releases, or the PIF channel-key mount
will be lost. Registry backups are `.local/entra-applications-before-*.json`. Do not
rerun initial credential generation or overwrite newer operator registry changes.

The original preview frontend images remain available for rollback. Source Compose
files alone select the retained static preview images; the portal overlays select the
new images. Do not rebuild the old tags from changed source when rolling back.

TR and EAM currently have separate Git repositories; the parent workspace and new
shared/scripts/docs files have no parent Git repository. Decide how to version the
complete workspace (prefer a coordinated parent repository preserving existing history,
or a versioned shared package) before CI/shipping. Committing only the two child
repositories would omit required shared code and deployment files. No Git history was
restructured, committed or pushed by this implementation.

No cloud deployment was performed. Portal mode remains off in existing cloud settings.
Cloud enablement requires reviewed origins/redirects, Secret mounts, network paths to
shared Entra/Redis/JWKS and downstream APIs, routing, migration gate, resources and
current authentication/authorization acceptance. Keep random-UID/read-only-root controls.

## Verification record

Layout release, 5 November 2026: live TR/EAM lists, header and TR review use90%
viewport width. Mock-style tabs, blue actions, badges, rounded frames and readable
14px table text are retained; visible360 branding is replaced by PIF. Both production
builds,7 live portal tests and6 retained TR reference tests passed. Isolated built-app
rendering with synthetic HTTP fixtures verified1680px and375px viewports:90% width,
no page-wide horizontal overflow, table-only mobile scrolling and stacked mobile
review panels. Screenshots/metrics are private under .local/. The in-app browser
connection was unavailable; these are synthetic rendering checks, not a signed-in
multi-user business acceptance. No backend, schema, permission or platform change.

Login compatibility fix, 4 November 2026: PIF now supports the existing explicitly
configured v1/v2 token policy with per-version validation. The signed-token regression
suite and clean backend verification passed104 tests;13 unchanged Testcontainers
checks were skipped. This includes private cookie forwarding, rejection of forged,
expired, wrong-tenant/audience/version/app-only tokens and runtime property binding.
The user confirmed the browser reaches **Access not configured** after this release:
Microsoft sign-in succeeds; identity mapping is still required. This confirms the
reported login loop is resolved for the tested user flow, not all multi-user or
business-action acceptance. Frontend wording/design and shared Entra were retained.

- Clean backend verification: 112 discovered, 99 executed successfully, 13 skipped.
  All five new portal authentication/database tests executed, including concurrent acceptance.
- Both TypeScript/production frontend builds passed. Six live portal UI tests and
  six retained TR reference navigation/model tests passed.
- Dev Helm rendering validated the migration Job and explicit portal-off cloud flags.
- PostgreSQL and Java backend are healthy; schema is at V5. No user mappings, orders
  or business fixtures were inserted into the local application database.
- A private backup restored successfully into a separate disposable database.
- TR/EAM containers are healthy. Each returned page200, anonymous session401 and
  Microsoft login302 with the exact configured Web callback, HttpOnly cookie and
  same-origin CSP. Existing Workbench auth config still reports backend mode.
- The pre-existing PIF private-channel API rejects calls without its configured
  channel credential; it was not opened to anonymous/browser actor headers.

Backend verification uses an explicit disposable `pif_portal_tests` database. It does
not mount Docker's control socket. The existing 13 Testcontainers checks require that
access and were skipped; they are not recorded as passing. The new ownership and
concurrent-acceptance PostgreSQL tests ran independently. Live Entra sign-in and real
workflow/email processing are not certified by source, unit tests or HTTP smoke checks.

Local deployment and smoke results are retained privately under `.local/`.

## Login session-state update (12 November 2026)

Source implementation and focused checks are complete; release is blocked.
The shared UI renders initial Microsoft sign-in, absolute-expiry password wording,
and idle-timeout sign-in/account-switch actions. The adapter's per-app HttpOnly
timestamp marker is only a presentation hint; token and identity verification remain
server-side. Exact-Origin account switching clears local session/history and uses
Microsoft account selection without global sign-out. Explicit logout forgets history,
including the race where idle expiry occurs before the click. Both Nginx policies
allow the native form redirect to the validated Microsoft destination.

Final focused backend checks passed 79 tests, shared UI checks passed 13 tests and
both production builds passed. Full Maven verification failed on existing duplicate
batch/portal migration versions V4, V5 and V6; do not bypass that release gate.
No application images were built and no running application containers were replaced.
Current images were tagged for rollback; the database backup restored successfully
in a disposable database, which was then removed. The updated three-state deployed
browser journey and real Microsoft password step remain unverified. See
`docs/login-session-states-report-20261112.md` for actual commands, fixture checks
and remaining work before release.

## Approved migration repair and local release completed (12 November 2026)

Portal files have been renumbered without content changes: original V4/V5/V6 are
now V10/V11/V12. Committed batch/Bedrock/Graph V4-V9 remain untouched. Prior failed
verification and deployment records above are historical evidence, not current
repair results. A fresh custom-format backup and restored-copy rehearsal passed.
Only the local PIF history was relabeled, preserving portal checksums; V4-V9 were
applied once with invocation-only out-of-order mode. Normal validate/info accepts
all 1-12 applied and nothing pending. Clean verification passed 233 discovered
tests: 228 passed, zero failures/errors and five isolated-DB tests skipped because
their environment was not supplied. Docker/Testcontainers checks ran successfully.
The normal migration-only gate passed before backend-first TR/EAM replacement.
The synthetic status dump now names inbound-email columns explicitly so V9's new
non-null extraction-attempt counter receives its default; no fixture identity,
notice snapshot or prior acceptance evidence is changed. A clean-schema fixture
import passed. Both portals passed all three deployed login states, redirect prompt
checks, native switch POST and marker clearing, with no unexpected console/network
errors. All 78 deployed responsive cases passed. All three containers are healthy;
rollback tags remain intact and were not needed. Real Microsoft reauthentication
still needs manual acceptance. Detailed commands, the initial duplicate-fixture
test failure and final results are in docs/login-session-states-report-20261112.md.
