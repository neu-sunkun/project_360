# Local Docker deployment

## Process Execution sidebar release (2026-10-12)

Frontend-only deployment now respects showInNavigation: false in sidebar groups
and Recent shortcuts. The live registry already marks Process Execution hidden;
its authorised module route remains registered for links from other modules.
Eight sidebar/routing tests and 32 host regressions passed; Docker typecheck/build,
nginx syntax and 48 served-asset hashes per localhost/LAN origin passed. Frontend
is healthy; the other 21 containers, its mounts and 13 settings/TLS/environment
hashes are unchanged. Refresh Workbench for the update. See HANDOFF.md for image,
rollback and evidence. Signed-in browser rendering remains unverified.

## Cases created-date release (2026-10-12)

Updated Source Case API first using its existing project/Compose file, then
deployed only DEV mfe-cases with the scoped PowerShell script. Both targets are
healthy; the other 20 of 22 containers retained their IDs/start times. Target
mounts and 14 environment/TLS/settings hashes are preserved. No infrastructure,
Workflow/Notification or gateway/SPA replacement was needed for this release.

Live read-only date-search/validation queries passed. The date-filter bundle and
JS/CSS SHA-384 match on direct assets, localhost and LAN HTTPS with CA validation;
deep links, health, nginx syntax and unauthenticated API rejection pass. See
HANDOFF.md for images, rollback tags and evidence. Refresh/reopen Cases to load
the filters. Signed-in browser acceptance remains user verification.

## Cases error-message release (2026-10-12)

Deployed from DEV on dev with `pwsh -NoProfile -File deployment/deploy-local.ps1
-Services mfe-cases`. Only Cases was rebuilt/replaced; all other 21 container
IDs/start times and seven tracked environment-file hashes are unchanged. All 22
containers run and Cases is healthy. Nginx syntax, localhost/LAN health/deep links,
the new served JS/CSS SHA-384 and unauthenticated Case API rejection passed.
The served bundle includes plain-language workflow errors and removes Retry
start/Review recovery labels. HTTPS verification trusts the existing public CA
and validates the certificate; no auth bypass is enabled. Signed-in browser
acceptance remains user verification. See HANDOFF.md for image/rollback/evidence.

Run from `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on `dev`. The script builds the current working tree, including pending changes, before replacing application containers. It reuses the `workbench_appshell` Compose project and existing named volumes. Both deployment and LAN setup reject other branches before changing local configuration or containers.

```powershell
Copy-Item deployment/local.env.example deployment/local.env
# Verify the three credential paths in deployment/local.env.
pwsh -NoProfile -File deployment/deploy-local.ps1
```

The existing Workbench postgres, search-db, Flowable REST, Redis and Keycloak containers must already be running. Start the separately owned Source Workflow Service / Case API and Notification stack first. The external `workflow-platform-integration` network must exist. The local override adds the gateway's network and read-only server credential mounts; it does not change tracked `.env` files or enable authentication bypass.

Default application services: backend (including native PIF/Reporting APIs), frontend, and seven `mfe-*` remotes (six business remotes including UAM, plus Cases). Frontend compiles Workbench, Workflow and Email once and serves the resulting SPA with nginx, including deep-link fallback and gateway/Cases proxies. Cases is independently built from the repository root with the shared frontend lockfile. Frontend source values such as `VITE_*` are embedded during build; rebuild frontend to change them.

`-Services frontend` rebuilds/replaces only the SPA. `-Services mfe-cases` updates only Cases. `-Services mfe-uam` updates only UAM on port 5179 and probes its manifest after cutover. `-Services backend` updates the gateway. Shared changes need each affected consumer rebuilt. `-SkipBuild` is for images already built from this checkout; it never pulls or verifies the provenance of an arbitrary existing image. Cleanup requires UAM and the other replacement UI services to be running. UAM's separately owned backend is not deployed by this script.

`-RemoveObsoleteContainers` removes only verified `workbench_appshell` containers whose Compose service is in the explicit historical API/UI allowlist in the script. Old remotes holding replacement ports stop only after successful builds; removal waits for replacement readiness and all replacement containers. On a backend cutover the script also stops any retired PIF/Reporting API containers, even without the cleanup flag, to prevent two PIF writers sharing the volume. Workflow/Email's old UI containers and the old business UI/API names are obsolete after this cutover. No global prune, volume deletion or Source/Notification cleanup is performed. Failed deployment probes keep old containers for diagnosis; restoring prior images is a manual rollback. Stop the new backend's PIF writer before restarting an old PIF service.

Local ports: Workbench 5173, gateway (including PIF/Reporting APIs) 4000, business UI assets 5174-5179, Cases assets 5189, Workbench Flowable REST 8090, Keycloak 8180, Redis 6379, Workbench Flowable database 5436 and search database 5435. Ports 5103/5201 are no longer required. Source database 5433 and Notification database 5434 remain separately owned. Existing infrastructure containers are never recreated by this script.

PIF and Reporting now run as authenticated native backend APIs; their retired M2M clients are not required. Preserve the existing realm/users and pifdata volume. Rebuild backend and the affected remotes; remove only retired pif-service/reporting-service containers, never their data volume.

This is a local testing deployment. It does not prove real Entra sign-in, live Redshift writes or production readiness. `/health` checks process liveness and `/ready` checks configured gateway upstreams; neither is a substitute for authenticated acceptance testing.

## Verified current deployment (2026-10-08)

### Current checkout cutover (2026-10-12)

The ten previously running Workbench application services were rebuilt and
recreated from the DEV checkout on `dev`. All ten Compose working-directory and
configuration-file labels identify DEV; all 22 containers are running. The other
12 container IDs/start times and application named volumes are preserved. Existing
TLS and credential files/configuration were retained; the resolved Compose
configuration matches the previous checkout after substituting checkout paths.
UAM was not running and was not added. Previous images carry
`before-dev-20261012` rollback tags. The 2026-10-08 results below are historical.

Built gateway tests: 249 passed, six skipped, four pre-existing TODOs and zero
failures. Both deployment scripts parse and reject other branches before writes.
147 HTTP checks passed across localhost and LAN HTTPS, including eight SPA routes
and 45 assets per origin, six manifests per origin, 14 SHA-384 checks, health,
readiness and unauthenticated API/SSE rejection. TLS chain/hostname verification
used the existing public testing CA. Seven environment/TLS hashes are unchanged.
Actual sign-in and remote-PC acceptance were not repeated. See [handoff](../HANDOFF.md).

For exactly the currently hosted application set, run from this repository root:

```powershell
./deployment/deploy-local.ps1 -Services backend,frontend,pif-service,reporting-service,mfe-pif,mfe-client360,mfe-inhousesystems,mfe-mastersearch,mfe-reporting,mfe-cases
```

All ten application builds and local deployment checks passed. Fifteen Workbench containers and seven Source/Notification containers remain running; twelve obsolete UI containers were removed. Twelve existing infrastructure/Source/Notification container IDs and all persistent volumes were retained. `/health`, `/ready`, SPA deep links and 39 referenced assets, all six SHA-384 remote JS/CSS manifests, unauthenticated API rejection and direct read-only Workflow/Case/Notification API checks passed. The backend-image suite passed with zero unexpected failures (219 passed, five skipped, four existing TODOs).

**Reporting update:** no dedicated Reporting M2M credential is now required. Its synthetic catalogue/data/CSV endpoints use the main backend login. Gateway readiness still checks only configured external upstreams, not user authorization.

Entra is configured and `BYPASS_AUTH=false`; the previous local gateway used bypass, but this deployment uses the requested checkout's settings. A real signed-in browser acceptance run remains outstanding; automated browser connection was unavailable. No live Redshift writes were attempted.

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

The optional LAN HTTPS setup uses deployment/setup-lan.ps1 and compose.lan.yml. When ignored deployment/lan.env exists, deploy-local.ps1 includes it automatically; use PowerShell 7. See [complete LAN instructions](LAN-ACCESS.md). Keep the existing Source/Notification credential/network override. Only frontend needs a new build; gateway needs recreation for its mounted registry/CORS configuration. Entra SPA registration, client certificate trust and administrator firewall access remain necessary.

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
`& ./deployment/deploy-local.ps1 -Services @('backend','frontend','mfe-cases')`.
When invoking `pwsh -File` from another process, a comma-separated argument can
arrive as one string; use `pwsh -Command` with an explicit PowerShell array.
