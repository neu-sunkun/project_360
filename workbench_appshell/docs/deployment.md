# UI deployment after Java API separation

## EKS images and chart (2026-12-14)

The EKS images are built in two steps. Each image's `build` command in `deployment/dev-deploy.json` runs
`deployment/docker/build-dist.sh` first: `npm ci` and the package's npm build (plus `check:cases` for Cases) in a
throwaway `node:26.13.0-alpine` container, without `.env` files or `node_modules`, writing `<package>/dist`. The
deploy-only Dockerfiles in `deployment/docker/` then only copy that `dist` into nginx; their `.dockerignore` files let
nothing else in. The pipeline host needs only Docker. The shell's `VITE_*` settings are in its build command. Local
Compose and the Dockerfiles in `frontend/` and `mfe-*/` are unchanged; Delegation's EKS image now uses
`mfe.Dockerfile` because the chart only copies its files.

The chart spreads the frontend pods across zones and nodes, adds a PodDisruptionBudget when there is more than one
replica, and can create the shell's own internal Network Load Balancer (`loadBalancer` in the values, AWS Load
Balancer Controller, TLS on 443 with an ACM certificate). `dev.yaml` leaves it off until the hand-applied
`workbench-nlb` Service is replaced; see the comment there.

## GitHub and AWS CodePipeline

Neusoft will configure AWS CodePipeline for the AppShell using the `uobkh/project_360` GitHub repository.
Run the image builds from `workbench_appshell/`. Use the image definitions in `deployment/dev-deploy.json`
and supply the target environment's `VITE_ENTRA_*` values for the shell at build time.

For the Helm release, use `deployment/chart/` with `deployment/dev.yaml`, `deployment/uat.yaml`, or
`deployment/prod.yaml`. Supply the target ECR registry and the published tags for the shell and each
MFE enabled by that environment's values.

## CDB and local branch policy (2026-11-13)

Local UI deployment is no longer restricted by branch name, as explicitly
requested by the user. The helper checks that Git can identify HEAD and that it
does not change before replacement. Historical branch-only instructions below
are superseded. All selected-service and infrastructure/configuration protections
remain; no commit or push is required for a local release.

CDB is an independent `mfe-cdb` service (loopback5183), key `cdb`, at the existing
`/clients/inhouse-systems/cdb` route. The Regulatory Services chooser links to it;
the shell's existing longest-path lookup loads its own v1 manifest. Browser API
calls go through the existing gateway to `cdb_service`, never directly to it.
Deploy the CDB service/gateway contract before activating this UI. This phase
contains only authenticated UI-review metadata and synthetic account screens.

Full upstream preflight remains the default. For a scoped UI release while
unrelated upstreams are already unavailable, `-AllowExistingDegradedUpstreams`
requires PowerShell7 and records `/ready` before/after, rejecting any previously-up
dependency that regresses. Gateway liveness, selected assets, Cases assets and the
CDB owning-service readiness still pass their checks. Do not use it to hide new
failures or start unselected dependencies.

## Backend-managed Entra login cutover

For the current authentication change, deploy **sharedservices/entra first, then
this appshell, then the Workbench backend activation**. The existing backend must
already expose `/api/auth/config`; this shell uses that response to choose backend
login or the explicit MSAL rollback mode. The backend deployment preflight checks
that the installed shell supports this endpoint before enabling backend login.

In backend mode the browser uses same-origin `/api/auth/entra/login` and the backend
callback. The shared service owns token exchange/refresh; the shell sends the
session cookie and server-issued CSRF token. Private Entra credentials remain in
sharedservices. Keep the deployed Web callback registration and the existing SPA
registration for rollback. `VITE_ENTRA_*` build arguments are public rollback
configuration, not a request to select browser authentication.

Include `frontend/src/pages/Login.css` with both login component changes. It is a
source import and must be committed; generated `dist` files and local credentials
must stay out of the commit.

The feature-specific API-first orders below apply when activating those features
separately; they do not override this authentication cutover order.

## EKS Access Rights release

`mfe-admin` is deployed as registry key `access`, route `/admin/access`, with its
manifest at `/modules/access/manifest.json` on EKS (local Compose still uses
`/ui/admin/manifest.json`). Four inputs must agree: this repository's
`deployment/dev-deploy.json` image entry, `deployment/dev.yaml` `mfes.access`,
`deployment/docker/mfe.Dockerfile.dockerignore`, and the independent Java API's
`deployment/dev-deploy.json` `MFE_KEYS` entry `access`. Use the registry key, not
the folder name `mfe-admin` or the shorthand `admin`.

Validation: `node --test tests/deployment/eks-access.test.mjs`; in the API repo,
`node --test deployment/test/deployed-registry.test.mjs`. To include the optional
cross-repository parity check, set `WORKBENCH_API_REPOSITORY` to the API checkout
before running the UI test. Neither application build imports sibling source.

Commit and push the API and frontend changes. Deploy the API first, then deploy
the AppShell through its AWS CodePipeline release.
The shell and every MFE build on Node26.13.0. Chart
init containers copy Admin assets into `/srv/modules/access`; no new application
pod, Service, origin or local Compose change is required. PIF stays excluded.

Before rollout, the EKS API must already have a secure
`ENTRA_ACCESS_DATABASE_URL` pointing to the provisioned RBAC database with its
restricted login, tenant data and effective admin/superadmin grants. Local
`.env.rbac.local` is not copied into deployment images. The backend's current chart
configures that connection from its existing restricted RBAC credential Secret.
In shared Entra mode, Live Directory browsing uses the shared service's Graph
application credentials/consent through the backend. Do not copy local credentials
into values files or enable a role/authentication bypass to make the page load.

After deployment, check the signed-in `/api/modules` response includes key
`access`, `/modules/access/manifest.json` returns JSON with moduleKey `access`,
its hashed bundle loads, and `/api/rbac/dashboard` returns its expected data and
capabilities. Confirm a non-administrative user
cannot access RBAC management. Health `/health` alone does not verify this feature.

## Access Rights (2026-10-22)

Release the Java API's /ui/admin asset integration, then run the existing guarded
helper with `-Services @('mfe-admin')`. It checks both API and shell manifests.
For initial activation, back up the mounted LAN registry and replace only access
with the bundled Java registry's federated entry; retain other navigation/TLS.
The API reads the mounted registry on requests; coordinate its activation with
the API asset-route release.
Retain both prior images and registry backup for rollback. No RBAC data/grants change.

Dev descriptors now include workbench-mfe-admin with tagValue mfes.access.image.tag
and matching gateway MFE_KEYS. The shared Dockerfile selects Node26 for the Admin package;
the existing chart copies public dist files into /modules/access. No dedicated
MFE pod/service is added. Build descriptors and chart rendering do not prove cloud
deployment; RBAC DB connection/roles must already be configured there.

## Timed delegation release (2026-10-21)

Apply Source timing migrations V19/V20 and deploy Workflow Service before
mfe-delegation1.1.0. Enable timed creation only after all backend replicas support
it. Deploy the UI with `-Services @('mfe-delegation')`, preserving existing local
and LAN/TLS overlays. No shell, Cases, gateway or shared Notification replacement.

With explicit user approval, the helper no longer requires the stopped legacy
Workbench Flowable container. Existing health probes verify the current Source
Workflow Service, Case API, Notification and independent Java API; other required
infrastructure, branch and configuration guards remain. Local release passed
health, deep-link and served asset integrity checks. Retain a time-capable backend
rollback image after precise periods exist. See Source ADR-020.

Dependency-review releases require the Java API watch migration and Source V13/V14 gated migrations before frontend. Reuse the private publisher channel; no UI env/secrets, new origin or LAN/TLS change. Use the guarded helper with `-Services @('frontend')`. Cases passes shared-source build/check but need not be replaced. See [feature notes](../docs/workflow-dependency-review.md).

Dependency-review releases require the Java API watch migration and Source V13/V14 gated migrations before frontend. Reuse the private publisher channel; no UI env/secrets, new origin or LAN/TLS change. Use the guarded helper with `-Services @('frontend')`. Cases passes shared-source build/check but need not be replaced. See [feature notes](../docs/workflow-dependency-review.md).

## Default completion after validation (2026-10-15)

The user's default is to deploy affected local Docker services after an agent's
authorized implementation passes validation. A separate deployment request is
not required; explicit read-only/no-deploy instructions still take precedence.
This uses the existing scoped helper, branch guard, rollback images and saved
local/LAN configuration. It does not enable continuous file watching or an
on-push local pipeline.
Source Workflow Service releases must retain their case-notification override;
deploy a changed API contract before its consuming SPA. Never commit/push or
recreate unrelated services as a side effect of this completion rule.

This directory owns shell/MFE deployment only. Independent `workbench_gateway_api` owns API/infrastructure/server credentials.

## RabbitMQ DLQ application feature retired (2026-10-13)

The user now requires Flowable recovery only. Workflow Incidents and the existing
supervisor-protected Retry workflow step remain. The retired
/workflow/dead-letters/notifications route redirects to /workflow/dead-letters;
no Notification DLQ screen, preview, recipient/history dialog or broker replay
client remains. Notification incidents retain safe status guidance and cannot
restart a workflow. Native Flowable APIs, approvals, case totals, email templates,
explicit email/reminders and personal inbox/SSE remain unchanged.

SMTP delivery retry remains separately protected by the Java gateway supervisor
guard and NotificationRecoveryAuthorization. The runtime variable/header are
NOTIFICATION_RECOVERY_GATEWAY_KEY_FILE / X-Notification-Recovery-Key; legacy
key-file environment names and the existing host key file remain compatible.
The current Java API preserves the recovery guards and credential mounts.
Java recovery/available-API parity and the local cutover are verified. Build/test
the SPA and Cases, then release only those UI artifacts when authorized.
Server-only key files never enter frontend images.
Older Notification DLQ descriptions below are historical and superseded.


## Case approval route release (2026-10-13)

Cases-only release: selected-route approval totals now exclude unselected
exclusive/conditional branches (two live executions resolve Required 2 instead of
all-configured 5). Release with `-Services mfe-cases`; no API change is needed.
The matching Workbench Cases registration (top-level item, stable key `cases`)
is an API registry release in the Java repository.

## Scoped UI release

Preflight checks include API health/readiness and the API-proxied Cases manifest
when mfe-cases is not selected. Start an existing stopped Cases container before
a frontend-only release, or select mfe-cases if it needs deploying too. The API's
readiness endpoint does not check Cases static assets. A failed preflight stops
before build/replacement; the helper never starts unselected services itself.
HTTP checks retry three times, then report the stage, URL and status without
dumping response bodies. Post-deployment verification failures may leave the
selected UI updated; inspect the reported endpoint before rebuilding. Obsolete
container warnings distinguish whether any old containers were actually stopped.

The unused local deployment helper in the retained legacy
`UI/WorkBenchGateway/workbench_appshell_gateway` checkout was removed on
2026-10-14. Its working copy, including its pending edit, and original supporting
documents are preserved under this checkout's ignored
`.local/retired-deployment-scripts-20261014`. No active Docker mount/Compose label
referred to that checkout. Current UI/API helpers, legacy source/pending changes
and running services are retained. `setup-lan.ps1` remains the explicit LAN
provisioning/renewal tool; routine deployment does not invoke it.

Historical note (2026-10-14): local UI releases previously required one named
branch. That restriction is superseded by the 2026-11-13 local branch policy
above. The helper now accepts any identifiable local revision and rejects a
revision change during deployment before replacing containers.

### Entra assignee-name release (2026-10-14)

The user approved a one-off local frontend deployment from
`feature/workbench_ui_update`; at that release the helper still required `dev`.
Its expected branch has subsequently been updated as described above. The current
SPA image was built with the existing LAN origin redirect argument and deployed
with the same Compose/env/LAN files using frontend-only `--no-deps --no-build`.
The updated PropertiesPanel asset is served. Eight HTTP/CA-and-hostname-validated
LAN HTTPS probes and nginx syntax passed; all other 23 containers and eight
configuration/TLS hashes are unchanged. Signed-in name selection remains a
separate browser acceptance check. Refresh open tabs to load the new assets.
Rollback: `workbench_appshell-frontend:before-entra-name-20261014`.

Run from the actual checkout on any identifiable local revision:

```powershell
pwsh -NoProfile -File local-deployment/deploy-local.ps1 -Services mfe-mastersearch
pwsh -NoProfile -Command "& ./local-deployment/deploy-local.ps1 -Services @('frontend','mfe-cases')"
```

Build happens before replacement; infrastructure/volumes stay unchanged. Strict probes require API and separately owned Workflow/Case/Notification services running. Basic `docker compose up -d --build --no-deps <UI-service>` may serve UI with external modules unavailable; that is not integration acceptance.

The local UI helper supports the frontend, Cases, Access Rights, and the remaining configured remotes. `mfe-admin` serves Access Rights through `/ui/admin/manifest.json`; the seven Workflow/Email Administration pages remain in the SPA. Do not pass backend/pif-service/reporting-service. API releases belong to the separate API repo and require their own parity checks/cutover. The live Java API supplies `backend:4000`; the old Node container is retained stopped for rollback. Both UI and API use `workbench_appshell_default`.

Obsolete cleanup is a verified project/UI allowlist only after replacement checks. It never deletes rollback API/infrastructure/data/external services. No broad prune/remove-orphans/down-v.

## Server overrides and LAN

UI `compose.local.yml` is empty for compatibility. Java keeps the existing networks and mounts through its `compose/compose.local.yml`; do not recreate the API as part of a UI release. Existing deployment/local.env is retained unchanged for later API work; never put its credentials in browser variables.

PowerShell7 and an operator-provided Java registry:

```powershell
./local-deployment/setup-lan.ps1 -LanIp <LAN-IP> -ModulesConfigPath <absolute-modules.json>
./local-deployment/deploy-local.ps1 -Services frontend
```

Ordinary UI releases read existing lan.env and preserve the generated registry
and TLS byte-for-byte; they do not run setup-lan.ps1. Legacy lan.env without
LAN_MODULES_SOURCE works. Explicit setup refreshes the registry and must wait
until its source has the current Workbench/Cases navigation.
The separate `setup-lan.ps1` still requires `dev`; this local UI deployment branch
change does not alter LAN setup or regenerate existing certificates/settings.

Registry source/derived file/TLS/lan.env stay ignored. Recreate Java separately with `compose/compose.lan.yml` and the same generated lan.env for CORS/registry. Entra redirects, client trust and firewall remain prerequisites. LAN-ACCESS.md certificate details still apply; old combined backend,frontend commands are superseded.

## Verification

Run `pwsh -NoProfile -File tests/deployment/test-ui-deployment.ps1` for synthetic
deployment-boundary checks. They reject API service selection before Docker,
verify only selected UI replacement/obsolete UI cleanup, preserve legacy LAN
registry/TLS/env bytes, and reject incomplete LAN settings before side effects.
They never call a real Docker daemon or HTTP service.

API health is liveness; readiness checks upstreams, not databases/SSO. Java `scripts/verify-data.ps1` checks actual restricted databases read-only. Shell5173, MFEs5175–5180, Cases5189, API4000, searchPG5435, FlowablePG5436, FlowableREST8090, Keycloak8180. Other services retain ownership.

Additional historical notes are in `docs/history/deployment-before-java-decoupling.md`. The local Docker installation now runs Java on port4000. Node/PIF are stopped for rollback; the original UI/infrastructure/external containers are unchanged.

## Historical releases before repository separation

The following records describe earlier combined-stack releases. They are not
current deployment instructions; the Java cutover is complete and later API
maintenance follows the independent API deployment guide.

## Actor attribution release (2026-10-08)

The gateway, combined SPA and independent Cases image were rebuilt and redeployed with the stable signed-in actor change. Only these three application containers were replaced; all other 19 container IDs are preserved and all 22 containers remain running. Health/readiness, compiled SPA/deep links, 39 assets, six remote integrity checks and unauthenticated API rejection passed. Built gateway tests: 223 passed, five skipped, four pre-existing session TODOs, zero unexpected failures. Notification and Source services were neither modified nor redeployed; tracked environment files were preserved. Real Entra sign-in and saved-record actor verification remain outstanding. See [actor details and acceptance](../docs/workflow-spa-integration.md#signed-in-actor-attribution-2026-10-08).

## Case interaction notification setup (2026-10-08)

deployment/local.env now also requires CASE_NOTIFICATIONS_KEY_FILE_HOST, pointing
to Source/.local/case-notifications/gateway.key. The local override mounts this
server-only credential read-only. Supply the same file to Source's opt-in
deployment/compose.case-notifications.local.yml override and retain that override
on subsequent Workflow Service deployments. Configure Source's directory group
map and Graph membership permissions for named candidate groups. Never put
credentials in frontend build variables or overwrite existing tracked .env files.
Build/deploy Source Workflow Service plus Workbench backend/frontend only; Cases,
Case API and shared Notification Service stay unchanged. See
[contracts and limitations](../docs/case-interaction-notifications.md).

### SSE release verification

Workflow Service, gateway and SPA were rebuilt/redeployed and are healthy. V12
migrated populated Source PostgreSQL. Other 19 container IDs and four tracked
environment hashes are preserved; all 22 Compose containers run. Live synthetic
intake/duplicate/isolation/Clear all checks passed and were cleaned up, SSE rejects
unauthenticated access, and deployed SPA/remote asset checks passed. Entra group
mapping/Graph consent and a real signed-in case interaction remain outstanding.
Three legacy unmapped recipient intents remain pending safely. See HANDOFF and
the case notification guide for configuration/limitations.


## LAN hosting (2026-10-08)

The optional LAN HTTPS setup uses local-deployment/setup-lan.ps1 and compose.lan.yml. When ignored deployment/lan.env exists, deploy-local.ps1 includes it automatically; use PowerShell 7. See [complete LAN instructions](../local-deployment/LAN-ACCESS.md). Keep the existing Source/Notification credential/network override. Only frontend needs a new build; gateway needs recreation for its mounted registry/CORS configuration. Entra SPA registration, client certificate trust and administrator firewall access remain necessary.

LAN release verification: 32 host tests and two registry tests passed, frontend
Docker typecheck/build passed, Compose configuration and nginx syntax passed.
Recreated only gateway/frontend; the other 20 container IDs are unchanged and all
22 containers remain running. Using an explicitly trusted public testing CA
without disabling TLS validation, host checks verified the certificate chain/IP,
four HTTPS SPA routes, four unauthenticated 401 responses, all six manifests and
seven SHA-384 JS/CSS assets. HTTP localhost and its remote paths still respond.
Generated registry preserves all roles/routes/metadata; four tracked environment
file hashes are unchanged. Real login/notifications from a second PC remain
unverified until Entra registration, certificate trust and firewall are complete.
No app registration, trust store, task/case assignment or domain data was changed.
Public root SHA-256: 7A3B3E3E00BFB48374649221368EB2E8ED09F02B63BA3A2E55FD5BBE11599531.
## Workflow Incidents release (2026-10-12)

Built and deployed DEV `dev` backend, frontend and mfe-cases only. The registered
module now opens all Workflow Service incidents; Notification recovery is
retained under `/workflow/dead-letters/notifications`. Both frontend artifacts
passed typecheck/build and Cases integrity/lifecycle checks; gateway image tests
passed 249 with six skips/four existing TODOs and zero failures. Full feature
suite passed 229 tests, then the added route checks passed; 32 host tests passed.
All 22 containers run, other 19 IDs/start times and eight environment/TLS hashes
are unchanged. LAN override/current registry and server credentials are retained.
115 localhost/certificate-validated HTTPS API/asset checks passed, including
41 JS/CSS assets per origin, Cases SHA-384, incident/history and 401 rejection.
No Source/Notification rebuild, migration or incident retry was performed.
Signed-in visual acceptance remains unverified because browser connection was
unavailable. See HANDOFF.md for files, evidence and image identifiers.

For an array of selected services in an existing PowerShell 7 session use
`& ./local-deployment/deploy-local.ps1 -Services @('backend','frontend','mfe-cases')`.
When invoking `pwsh -File` from another process, a comma-separated argument can
arrive as one string; use `pwsh -Command` with an explicit PowerShell array.

The historical -PreserveRetiredApis switch is no longer needed or accepted by
the UI-only script: it never retires backend/pif-service/reporting-service. Notification SMTP retry accepts both
old/new internal headers during independent releases; only server-derived keys
are forwarded. The old host key-file variable remains an interpolation fallback.
