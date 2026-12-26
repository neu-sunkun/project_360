# Independently deployed federated modules

Each MFE is built and deployed separately **inside the existing shell**. The shell still owns login, navigation and the authenticated API client. This is custom manifest/ES-module federation, not the `@module-federation/vite` plugin. A remote preview serves its bundle; it is not a standalone application with its own login.

PIF and Reporting follow the same operation boundary as Client 360 and Master
Search: package-local builds and shell-injected HTTP, with native feature APIs
in the independent Java API packages `com.workbench.pif` and `com.workbench.reporting`. Their allowed prefixes are
`/pif` and `/reporting`; no top-level `services/` checkout or separately running
PIF/Reporting API is required. Server logic, persistence and authorization stay
in the main backend, not inside browser MFEs. Legacy service URLs remain API
aliases for previously released bundles.

## Cases shared-source exception

The original five root MFEs follow the package-local contract below. The new mfe-cases is independently built/deployed but imports frontend/flowable-shared-components source and uses frontend/package-lock.json. Its v1 entry is src/entry.tsx; build/check commands run in frontend/. Manifest /ui/cases/manifest.json uses the same-origin gateway asset proxy, with integrity-verified styles[] metadata in addition to JS. Legacy JS-only manifests remain supported. Workflow and Email are local SPA pages, not remotes. See [Workflow SPA integration](workflow-spa-integration.md) for the exact boundary and [ADR-001](decisions/ADR-001-workflow-email-spa-and-cases-mfe.md).

## Contract v1

Navigation labels and groups may change independently of remote identity. For
example, Cases is labelled Workbench but retains registry key `cases`, matching
its manifest, with a single `/workflow/cases` registration. Do not rename its
key or add a competing entry at the same route to move it in the sidebar.

Every remote owns these files, with no source imports from the shell, backend or another MFE:

| File | Responsibility |
| --- | --- |
| `mfe.config.json` | Package name, public module key, base route, contract version and allowed API prefixes |
| `src/entry.jsx` | Export `mount(container, props)`, `unmount(container)` and `contractVersion` |
| `src/contracts.js` | Validate capabilities, manage each React root, scope HTTP and abort pending requests on unmount |
| `src/MfeBoundary.jsx` | Catch rendering errors inside the remote's separate React root |
| `scripts/generate-manifest.mjs` | Produce the manifest from the actual built bytes |
| `scripts/verify-contract.mjs` | Check identity, lifecycle exports, single JS bundle and SHA-384 |
| `test/contract.test.js` | Package-local lifecycle, API scope and import-boundary tests |

The shell passes plain props:

```js
{ apiClient, roles, pathname, navigate }
```

- `apiClient` retains the shell's `/api` base, token/session interceptors and response format. Use paths such as `/master-search`, not `/api/master-search` or database/service URLs.
- `roles` is a read-only copy of effective backend roles. UI affordances are not authorization; backend checks remain authoritative.
- `pathname` belongs to the registered base route. The shell remounts on route changes; feature state is not shared across roots.
- `navigate('/clients/360/account/123')` delegates navigation to the shell. Do not import sibling components or host router context.

The generated manifest includes:

```json
{
  "version": "<traceable release>",
  "contractVersion": 1,
  "moduleKey": "master-search",
  "basePath": "/clients/master-search",
  "entry": "mount.<content-hash>.js",
  "integrity": "sha384-<hash of bundle bytes>"
}
```

`frontend/src/modules/remoteLoader.js` verifies metadata and integrity before importing. Existing manifests without the three new contract fields remain accepted as v1 during rollout. Present identity/route fields must match registration. Incompatible versions fail only that module, with Retry available; the shell remains usable.

## Isolation rules

- Bundle your own React/ReactDOM in **one self-contained ES module**. Blob-URL imports cannot resolve relative code-split chunks. Do not externalize React or import host source.
- Scope selectors to your root (e.g. `.mfe-mastersearch`), namespace animations and keep styles inside the mounted tree. Use `var(--wb-*)` tokens; do not leave global `document.head` styles behind.
- Use the package-local lifecycle helper. Unmount is idempotent and aborts pending HTTP. Aborting HTTP does **not** cancel a server-side export or roll back accepted database changes; retain explicit job cancellation.
- Declare only APIs the feature uses in `apiPrefixes`. These checks catch accidental coupling; they are **not a security sandbox**. Server authentication, roles and ownership checks still apply.
- SQL, credentials, persistent export workers and producer logic remain in the independent Java backend. They are API dependencies, not MFE build dependencies. Preserve DTO/route compatibility when deploying APIs separately.

## Add a new MFE

1. Copy a current `mfe-*/` package as a structural reference, excluding `dist/`, `node_modules/`, caches and feature code. Keep the package-local contract helper, error boundary and verification scripts.
2. Update package/lockfile names, `mfe.config.json`, entry root class, feature component and Vite port. Folder, npm package and Compose service agree (`mfe-<feature>`); public keys/routes are separate identities.
3. Implement components through injected props and local imports. Preserve single-bundle/production React build settings; adjust allowed API prefixes.
4. Register one `type: "federated"` entry in `workbench_backend/src/main/resources/config/modules.json` (API repository) with unique key, route, roles and stable **browser-reachable** `manifestUrl`. Add a dedicated Compose service using its own package as build context. Follow its Dockerfile/nginx configuration for serving/CORS/cache headers.
5. Inside that package:

   ```powershell
   npm ci
   npm test
   npm run build
   npm run dev
   ```

   Build generates and verifies artifacts; dev builds and starts preview, not HMR. Navigate through the running shell to check routes and authenticated calls. Contract tests do not prove live Entra/Redshift behaviour.
6. After building all registered remotes, run `node scripts/verify-remotes.mjs` from the root. Extend that integration check for the new module. Add feature tests in its `test/` and backend tests when an API changes.

## Release and rollback

Install/test/build **only the changed package**, or build its dedicated Docker context. Publish the hashed bundle before switching `manifest.json` at its stable URL. Keep manifests uncached and hashed assets immutable, with CORS permitting the shell origin. Do not hand-edit generated output.

The host caches manifests for up to 60 seconds and reuses verified bundles. It checks for a new release on a subsequent mount after that interval, not during an already open screen. Retry invalidates the manifest cache. Retain old hashed assets while old manifests/sessions may reference them.

Static-hosting rollback: republish the previous manifest with its matching bundle available. Container rollback: redeploy the previous **MFE image** at the same registry URL. Compatible v1 UI releases do not rebuild the shell/backend. Test incompatible contracts across shell and remote before introducing a new version.

Local example from the repository root:

```powershell
docker compose up -d --build --no-deps mfe-mastersearch
```

API changes still require backend/service deployment. UI independence does not imply independence from authentication, data or API availability.

## Registry configuration without a backend image rebuild

By default the registry remains `workbench_backend/src/main/resources/config/modules.json` (API repository). Optionally set `MODULES_CONFIG_PATH` to a **backend-container path** containing a mounted JSON registry of the same shape (`{"modules": [...]}`). The backend reads it per request and retains role filtering. Relative paths resolve against the process working directory.

The deployment must mount it read-only and publish valid updates atomically; setting the variable alone does not create a mount. the deployment-owned module ConfigMap/mount is an example, not an active deployment. Do not assume ConfigMap `subPath` mounts refresh automatically. Reload the browser's registry view after registration updates. Without an external mount, a new entry requires rebuilding the backend image, as before; an existing remote release does not.

## Verification and deployment references

- `scripts/test-all.ps1`: UI-only shell/remote tests and builds plus registry/artifact checks. Java and opt-in database tests run independently in the API repository.
- `scripts/test-mfe-browser.mjs`: optional built-bundle smoke checks with synthetic APIs; its header explains Playwright/browser setup. It never contacts live databases or signs into Entra.
- `deployment/`: the Helm chart and its `dev.yaml`, `uat.yaml` and `prod.yaml` values that deploy the shell and its modules to EKS.
- Production needs HTTPS, appropriate CORS and a CSP compatible with the current verified Blob-import mechanism. Integrity is not permission enforcement.


## LAN deployment asset addresses

For opt-in LAN HTTPS testing, local-deployment/setup-lan.ps1 copies the registry and converts business MFE manifest URLs to same-origin /ui/... paths. frontend/nginx.conf proxies an explicit upstream allowlist; remote bundle hashes/lifecycle stay unchanged. Supply the API registry explicitly using setup-lan.ps1 -ModulesConfigPath; deploy the Java LAN registry/CORS override separately. Refresh the generated registry on later deployment rather than hand-editing it. See [LAN setup](../local-deployment/LAN-ACCESS.md).
