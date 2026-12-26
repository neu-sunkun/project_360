# Adding or migrating an MFE into Workbench

Source checked: **5 November 2026**. This guide follows the current client-module
implementation in `mfe-mastersearch`, `workbench_backend` and `mastersearch_service`.
Paths below start at the parent folder containing those repositories.

The walkthrough uses **Example** as a proposed new feature. Names, ports and code
labelled Example are instructions for a future implementation; this document does
not create the module, service, database or deployment.

## 1. Understand the three parts

```text
Browser
  Workbench appshell frontend (React)
    └── mounts mfe-example (React UI)
          │ injected apiClient.get('/example/items')
          ▼
  /api/example/items on the browser's Workbench origin
          │ frontend nginx or Vite proxy
          ▼
  workbench_backend (Java gateway)
    Authenticate user/session → resolve application roles → route request
          │ private service key + verified user identity
          ▼
  example_service (independent Java feature API)
    Verify private channel → authorize operation → service/repository/SQL
          ▼
  Feature-owned PostgreSQL database
```

| Part | Owns | Does not belong here |
|---|---|---|
| Appshell + React MFE | Shell login/navigation, rendering, user input, calls through the injected HTTP client | Database connections, server credentials, Java business logic |
| Java gateway | Browser authentication/session, current RBAC identity, module registry and feature API routing | The new feature's domain SQL or background worker |
| Java feature service | Feature endpoints, validation, operation/record authorization, business rules and data access | A second browser login or imports from the gateway repository |

The current business MFEs use **custom manifest/ES-module federation**, with
`mount`, `unmount` and contract version 1. The registry calls them `federated`;
the representative package does not use `@module-federation/vite`.

The browser downloads the MFE's JavaScript separately from calling its API. The
MFE is React; its associated Java service is an independent backend application.
Both the MFE and its API can be built separately, while relying on the existing
shell and gateway at runtime.

## 2. Agree the names and repository layout

Use one mapping throughout the implementation:

| Identifier | Example | Where used |
|---|---|---|
| UI folder/npm package/Compose service | `mfe-example` | Appshell repository |
| Module key | `example` | Registry, manifest, EKS `mfes` and `MFE_KEYS` |
| Browser page route | `/clients/example` | Registry `path`, MFE `basePath` |
| Public API prefix | `/api/example` | Gateway and Java service controllers |
| MFE client prefix | `/example` | `mfe.config.json` and injected `apiClient` calls |
| Java repository folder | `example_service` | Sibling of `workbench_backend` |
| Java runtime/Compose/Kubernetes Service | `example-service` | Private service DNS and deployment |
| Gateway environment setting | `EXAMPLE_SERVICE_URL` | Fixed private destination |
| Feature database setting | `EXAMPLE_DATABASE_URL` | Feature service only |

```text
TROP/
├── workbench_appshell/
│   ├── frontend/                 React shell
│   ├── mfe-example/              New independent React MFE
│   ├── docker-compose.yml        UI services only
│   └── deployment/               Shell/MFE images and EKS packaging
├── workbench_backend/
│   ├── src/main/java/com/workbench/
│   │   ├── navigation/           Module registry/API
│   │   ├── security/             Existing user/session authentication
│   │   └── servicebridge/        Routes to independent feature APIs
│   └── deployment/
├── example_service/              New independent Java repository
│   ├── pom.xml
│   ├── mvnw / mvnw.cmd / .mvn/
│   ├── src/main/java/com/workbench/
│   │   ├── example/              New feature implementation
│   │   ├── configuration/        Feature database configuration
│   │   ├── servicebridge/        Package-local private-channel implementation
│   │   └── shared/               Required package-local helpers
│   ├── src/main/resources/
│   ├── src/test/java/
│   ├── docker-compose.yml
│   └── deployment/
└── workbench_sharedservices/     Existing export/notification integrations
```

The `_service` repository suffix and `-service` runtime name are intentionally
different, as in `mastersearch_service` / `mastersearch-service`.
Choose unused local ports; `5190` for the new MFE and `4016` for its API below are
illustrative allocations, not a check that those ports are currently free.

## 3. If migrating existing functionality, inventory it first

Record the current routes, request/response fields, role/owner checks, SQL,
database ownership, configuration, background work and tests before moving code.

- Move business implementation into the new service; preserve public `/api/...`
  contracts while changing the gateway's private destination.
- Keep the React UI inside its own `mfe-*` folder in appshell.
- Preserve IDs, timestamps, audit actors and outstanding jobs/outboxes. An existing
  queue/table move needs an explicit data migration and a single-writer cutover.
- Do not remove the old implementation until the replacement passes acceptance
  checks and rollback is available. Do not run two writers against the same store.

For a completely new feature, start with the following scaffolding steps instead.

## 4. Create the React MFE package

Use `workbench_appshell/mfe-mastersearch/` as a **structural reference**. Reuse its
package-local contract and build files, not its search/SQL-specific functionality.
Do not copy `.git`, `.env*`, `node_modules`, `dist`, caches or private files.

| File in the new package | What to adapt |
|---|---|
| `package.json`, `package-lock.json` | Package identity; retain compatible dependency/build versions |
| `mfe.config.json` | Module key, page route and allowed client API prefixes |
| `src/entry.jsx` | New root class and feature component; retain lifecycle exports |
| `src/contracts.js` | Keep lifecycle, scoped HTTP and unmount cancellation |
| `src/MfeBoundary.jsx` | Keep the local rendering error boundary |
| `vite.config.js` | Local port; retain the self-contained ES-library build |
| `scripts/generate-manifest.mjs`, `scripts/verify-contract.mjs` | Keep generation/integrity verification |
| `test/contract.test.js` | Update feature-specific identities/fixtures |
| `Dockerfile`, `nginx.conf`, `.dockerignore` | Own build context, port and static asset hosting |

Example `mfe.config.json`:

```json
{
  "name": "mfe-example",
  "moduleKey": "example",
  "basePath": "/clients/example",
  "contractVersion": 1,
  "apiPrefixes": ["/example"]
}
```

Follow `src/entry.jsx` in the reference package: export `contractVersion`,
`mount(container, props)` and `unmount(container)` using `createMfeLifecycle`.
The shell supplies `{ apiClient, roles, pathname, navigate }`.

Inside your feature component, call:

```jsx
const response = await apiClient.get('/example/items');
const items = response.data.items;
```

The client already has `/api` as its base. Do not add another `/api`, use the
service's private URL, or construct another token/session client. Use
`navigate('/clients/example/...')` for navigation through the shell.

Bundle React/ReactDOM in the single hashed JavaScript entry. Keep styles scoped to
`.mfe-example` inside the mounted tree and use the existing `var(--wb-*)` theme
tokens. Do not import shell/router/sibling source or leave global styles behind.

The build generates `dist/manifest.json` with module key, base path, contract
version, hashed entry filename and SHA-384 integrity. Do not edit generated files.

After adapting the copied package/lockfile, run in `mfe-example/`:

```powershell
npm ci
npm test
npm run build
npm run test:contract
npm run test:artifact
```

If changing the copied package makes its lockfile inconsistent, first regenerate
it with `npm install --package-lock-only`, then verify `npm ci` succeeds.
The reference `npm run dev` builds and starts Vite **preview**, rather than HMR.
Update its port consistently in the package scripts and Vite configuration.

## 5. Create the independent Java feature service

Use `mastersearch_service` as the service-boundary reference. Its current source
baseline is **Java 21 / Spring Boot 4.1.2**. The shell's package currently requires
Node `>=26.13.0 <27`; retain package lockfiles and check each copied Docker build
image against that package's requirements.

Create a separate repository at `example_service/`. Adapt these reference files:

| Reference under `mastersearch_service/` | Required adaptation |
|---|---|
| `pom.xml`, Maven wrappers | Artifact/name to `example-service`; update jar paths in Dockerfile |
| `src/main/java/com/workbench/ServiceApplication.java` | Keep component scanning and the existing custom security-filter setup |
| `src/main/resources/application.yml` | Application name and existing HTTP/JSON configuration |
| `servicebridge/ServiceChannel.java`, `ServiceAuthentication.java` under the Java package | Preserve private-channel verification and verified user handling |
| `servicebridge/ServiceHealth.java` | Check the new service's own dependencies; remove Master Search/gold-specific checks |
| `configuration/Database.java` | Map only the new pool to `EXAMPLE_DATABASE_URL`; preserve parameter binding/TLS |
| `security/User.java`, required `shared/` helpers | Keep only the package-local helpers the new service actually needs |
| `docker-compose.yml`, `Dockerfile`, `deployment/` | Rename service/image/configuration/ports and readiness target |

Do not carry across `mastersearch/`, its SQL, favourites/history initialization,
report handlers or Client 360 account-scope dependency unless the new feature
actually needs that functionality. There must be no imports/build contexts pointing
at a sibling Java repository. Do not copy another repository's `.git` directory.

Implement the feature under `com.workbench.example`, following controller →
service/repository → database. `SearchController.java` is the current endpoint
reference. For this example the controller prefix is `/api/example`, so its items
endpoint is `/api/example/items` **on the feature service as well as the gateway**.

The private filter populates `User.from(request)`. Use that verified identity for
owner filtering, business checks and audit stamps. For an admin-only operation,
apply the existing pattern before invoking business logic:

```java
User user = User.from(request);
if (!user.has("admin", "superadmin")) {
  throw new ApiException(403, "Access denied");
}
```

Menu visibility and the MFE's API prefix restrictions do not enforce API access.
Implement the required role and record-level checks on the server.

Keep `/health` as liveness and `/ready` as dependency readiness. A running Java
process is insufficient if its database/key is unavailable. Tests should cover
missing/wrong service keys, missing verified user, allowed/denied operations and
feature validation. Follow `src/test/java/com/workbench/servicebridge/` and use
disposable data fixtures for integration tests.

## 6. Provision the feature database and configuration

Create the database, restricted login, tables/migrations and grants before startup.
Do not solve missing tables by granting a runtime superuser. Keep SQL in this
service's resources/repository code and bind values using existing helpers.

Use one explicitly configured database for the new service. If it needs existing
gold data, assess read-only foreign tables as in
`mastersearch_service/database/001_gold_foreign_tables.sql`; that extension/server/
mapping setup is DBA-owned and is not automatic application startup work.

| Ordinary configuration | Credentials |
|---|---|
| Service URLs, DB name/host/username, ports and flags | Passwords, private keys and database URLs containing passwords |
| Regular Helm values → ConfigMap | Kubernetes Secret / ignored local files |

For a minimal service matching Master Search's current pattern, rename its URL
setting to `EXAMPLE_DATABASE_URL` and keep the password-bearing URL in a Secret.
If using separate password files, follow the tested export pattern in
`services/export_service` and keep the password out of URL interpolation.
Choose one pattern and make the service code, chart and preflight checks agree.

The new service and gateway must mount the **same existing** feature-channel key:
`workbench-feature-services/channel.key` in EKS, with
`FEATURE_SERVICE_KEY_FILE` pointing at its mounted file. Local Compose uses the
gateway's `.local/feature-services/channel.key` and each feature's `.local/service.key`;
their contents must match. Do not rotate the shared key as part of adding an MFE.

This is the existing client-feature private-channel protocol. Workflow/Case
service JWT integration has separate configuration and is not automatically
enabled for a new feature service.

## 7. Wire the Java gateway API route

Edit these files in `workbench_backend/`:

1. `src/main/java/com/workbench/servicebridge/FeatureProxyController.java`:
   add `/api/example` and `/api/example/**` to the controller's mappings, and
   map that prefix to **`EXAMPLE_SERVICE_URL`** in its destination selection.
   Adding only the mapping is insufficient: the current selector has an export
   fallback, so the new route must have its own explicit branch.
2. `docker-compose.yml`: add the service URL to `services.api.environment`,
   using `http://example-service:8080` for the shared Docker network.
3. `deployment/dev.yaml`: add the same URL under `featureServices.urls`.
4. Extend tests using `src/test/java/com/workbench/servicebridge/FeatureProxyTest.java`
   and `InhouseSystemsProxyTest.java` as examples. Check destination/path/query,
   forwarded verified identity, response/error status and streamed data if applicable.

`FeatureProxyController` preserves the full `/api/example/...` path. Keep its
streaming/request-header behavior. `FeatureHttp` supplies `X-Workbench-Service-Key`
and the gateway-verified `X-Workbench-Identity`; the browser does not supply them.
Never accept a browser-selected upstream URL or put the new API in the public
authentication-bypass paths in `security/ApiSecurity.java`.

## 8. Register the page in the shell

Add one entry to `workbench_backend/src/main/resources/config/modules.json`:

```json
{
  "key": "example",
  "label": "Example",
  "abbr": "EX",
  "group": "Clients",
  "order": 14,
  "path": "/clients/example",
  "type": "federated",
  "manifestUrl": "http://localhost:5190/manifest.json",
  "roles": ["admin", "superadmin"]
}
```

This is a local-development registration. Its module key/base route must match
`mfe.config.json`; choose roles from the current application role catalogue and
enforce corresponding API rules. `roles: ["*"]` means all users who already pass
Workbench authentication/access checks, not anonymous access.

The shell reads `/api/modules` through `frontend/src/modules/useModules.js`, mounts
through `frontend/src/modules/FederatedModule.jsx` and verifies remote metadata/
integrity in `frontend/src/modules/remoteLoader.js`. Reuse those mechanisms rather
than adding a hard-coded sidebar item or importing the new UI into the shell.

Check `MODULES_CONFIG_PATH`: if the running gateway mounts a registry file, that
file overrides the packaged registry. Update the active deployment-owned registry
as well; a change to the bundled JSON alone will not override a mounted file.

For same-origin local/LAN assets, use a matching `/ui/example/` route in
`workbench_appshell/frontend/nginx.conf`, following its existing MFE upstream rules,
and register that manifest URL instead. Preserve the existing LAN registry/TLS
workflow; do not regenerate unrelated local configuration.

## 9. Start and verify locally

Add `mfe-example` to `workbench_appshell/docker-compose.yml` with its own folder
as build context and the chosen host port. Adapt the Java service's own Compose
file to use `example-service`, host port `4016` → container `8080`, the existing
external `workbench_appshell_default` network and its key/config mounts.

After the database and ignored local configuration are ready:

```powershell
# From example_service/:
.\mvnw.cmd test
.\mvnw.cmd package
docker compose up -d --build --no-deps --wait

# From workbench_appshell/:
docker compose up -d --build --no-deps mfe-example
```

Alternatively run `npm run dev` in `mfe-example/` to serve its built manifest at
the chosen preview port. Use one serving mode per port. Reuse the running shell.

Release the changed gateway through its existing environment's deployment workflow,
preserving active overlays and network aliases. Do not start another gateway from
a base Compose file against an already running environment. Existing deployment
helpers have branch/dependency guards; inspect them before selecting a release.

Verify in the browser:

- The authorized `/api/modules` response includes `example` and the expected manifest URL.
- The manifest and its hashed JavaScript load; `/clients/example` opens.
- `/api/example/items` reaches `example-service`, and returns its expected JSON.
- A user without the required role cannot perform protected operations, including
  direct API calls. Another user's records remain inaccessible.
- Navigating away/back unmounts cleanly and preserves intended route behavior.
- The feature service's `/ready` succeeds; do not rely solely on `/health`.

## 10. Add EKS packaging in all three repositories

### Appshell repository

| File | Change |
|---|---|
| `deployment/dev-deploy.json` | Add an image entry for `mfe-example`, following Master Search's `MFE` build argument and `mfes.example.image.tag` |
| `deployment/dev.yaml` | Add `mfes.example.image.repository` and tag field |
| `deployment/docker/mfe.Dockerfile.dockerignore` | Allow `!mfe-example`, retaining all environment/cache/build-output exclusions |
| `tests/deployment/fixtures/mfe-registry-contract.json` | Add the UI test fixture entry |
| `scripts/verify-remotes.mjs` | Add the module key/folder pair to its explicit remotes list |

Include the new folder, relevant Dockerfile/ignore/nginx files and descriptor
changes in the image's revision inputs. Select a compatible `NODE_IMAGE` build
argument if the copied package's Node requirements differ from the shared default.

The existing `deployment/chart/templates/workbench.yaml` iterates `mfes`:
an init container copies each MFE image's static files to `/srv/modules/<key>` in
the frontend pod. Nginx serves `/modules/example/manifest.json` and its hashed bundle.
**This EKS setup has separate MFE images, not a separate serving pod per MFE.**
Updating a selected MFE image tag rolls the frontend pod to copy those files.

### Gateway repository

- Add `example` to the existing comma-separated `MFE_KEYS` build argument in
  `deployment/dev-deploy.json`, preserving all existing keys.
- Keep the new registry entry, API proxy branch and `EXAMPLE_SERVICE_URL` together.
- `deployment/docker/deployed-registry.mjs` filters the registry using `MFE_KEYS`
  and rewrites federated manifest URLs to the public `/modules/<key>/...` path.
  Missing this key can make a working local module disappear in EKS.

### Java feature-service repository

Adapt the service's `deployment/dev-deploy.json`, `deployment/dev.yaml`, chart,
and Dockerfile so image/release/DNS names are `example-service`.
Keep port `8080`, private key mounts, ConfigMap/Secret references and `/health` /
`/ready` probes aligned with the new application. Rename all copied Master Search
identities, database settings, jar names and readiness queries.

Commit the new `deployment/dev-deploy.json` and include the service in the AWS CodePipeline configuration.
Check the descriptor's required Secret keys against the chart references.

Provision the real EKS database, migrations, restricted user, credentials and TLS
trust before deployment. Creating a Secret does not create its database or role.
Likewise, changing ConfigMap names does not migrate tables or data.

## 11. Validate, release and roll back

Run the new package's tests/build/contract/artifact checks from step 4, and the
Java service/gateway Maven tests in their own repositories. In the shell, run
`npm run test:host` and `npm run build` from `frontend/` when host integration changes.
Extend the existing deployment tests for the new module; the EKS packaging pattern
is demonstrated by `tests/deployment/eks-access.test.mjs` in appshell and
`deployment/test/deployed-registry.test.mjs` in the gateway.

After all registered remotes are built, run in appshell:

```powershell
node scripts/verify-remotes.mjs
docker compose config --quiet
```

For a first deployment: provision data/configuration → deploy the Java feature
service and check readiness → publish/serve the new MFE assets → activate the
gateway API/registry registration. Coordinate those first releases so users are
not shown a link before both assets and API are available.

Later compatible UI-only changes rebuild just the MFE image; the current EKS
packaging still rolls the frontend pod when its image tag changes. Java service
changes release that service; new gateway routes/registry changes release the
gateway. Preserve endpoint/DTO compatibility across independently deployed versions.

Retain previous MFE/service images and the old registry/configuration. Roll back
the affected image/registration together if needed, with its matching manifest and
hashed assets. A database migration needs its own rollback plan; image rollback
does not undo writes or schema changes.

## 12. Common integration failures

| Symptom | Check |
|---|---|
| No module registered / missing menu | Runtime registry override, module key, roles and gateway `MFE_KEYS` |
| Manifest 404 or HTML response | Browser-reachable asset URL, MFE image, Docker allowlist and EKS `mfes` entry |
| Integrity/contract error | Regenerate manifest from actual bundle bytes; key, route and contract version must match |
| Gateway forwards to export unexpectedly | New prefix needs its own destination branch in `FeatureProxyController` |
| API 401/403 | Browser session/current roles, matching private channel key and server operation/owner checks |
| Service Running but 0/1 Ready | `/ready` response and pod logs; database existence/login/grants, CA trust and key-file readability |
| API 502/503 | Fixed private service URL, cluster/Docker DNS, port and feature-service readiness |
| MFE changes do not appear | Rebuild preview/image; verify generated assets, active registry and manifest revalidation |

Optional exports and notifications should reuse `services/export_service`
and `services/notification_inbox_service`. They have their own APIs,
stores, credentials and source/event contracts; register any new report adapter or
notification producer/source explicitly instead of copying those workers/tables
into the new service. The browser continues to call the gateway.

## Reference files

- [MFE contract and lifecycle](mfe-mastersearch/src/contracts.js)
- [MFE entry point](mfe-mastersearch/src/entry.jsx)
- [Federated module guide](docs/federated-module-integration.md)
- [Gateway feature proxy](../workbench_backend/src/main/java/com/workbench/servicebridge/FeatureProxyController.java)
- [Gateway registry](../workbench_backend/src/main/resources/config/modules.json)
- [Private feature authentication](../services/mastersearch_service/src/main/java/com/workbench/servicebridge/ServiceAuthentication.java)
- [Feature API example](../services/mastersearch_service/src/main/java/com/workbench/mastersearch/SearchController.java)
- [Feature EKS configuration](../services/mastersearch_service/EKS-SETUP.md)
- [Sharedservices EKS configuration](../services/shared_services/EKS-SETUP.md)
