# mfe-pif

The PIF Trade Notification module's UI, built and deployed independently
of the `workbench/frontend` shell - with no shared library, shared React
instance, or shared build-time dependency between the two.

## Contract with the shell

This package builds to a single self-contained, content-hashed ES module
(`dist/mount.<hash>.js`) that exports two functions:

```js
export function mount(container, props)  // props: { apiClient, roles }
export function unmount(container)
```

The shell never imports this package at build time. At *runtime*, it:

1. Fetches `manifest.json` (short/no-cache) - the one mutable pointer:
   ```json
   { "version": "2026.09.17-3fa1c9", "entry": "mount.3fa1c9e2.js", "integrity": "sha384-..." }
   ```
2. Fetches `entry`, verifies its bytes hash to `integrity`.
3. Only then imports it, from a `Blob` URL built from the verified bytes.

`backend/src/config/modules.json`'s `pif` entry holds `manifestUrl` - a
stable URL that never changes across releases. Everything downstream of
it (the hashed file) does change, on every release, and is never reused.

## Why this shape

- **Shipping a new PIF UI never touches the shell.** `npm run build`
  content-hashes the output and regenerates `manifest.json` with its SRI
  hash (`scripts/generate-manifest.mjs`). Upload the new hashed file to
  wherever you serve this from, overwrite `manifest.json` last so the
  swap is atomic, done. `modules.json` in the shell repo is edited
  exactly once, ever, to point at this module's `manifestUrl` - not once
  per release.
- **Rollback is instant.** Old hashed files stay in storage (they're
  immutable and cheap to keep). Rolling back is republishing a previous
  `manifest.json` - no rebuild.
- **No shared runtime dependencies.** React and ReactDOM are bundled into
  the entry file, not shared/externalized - nothing to keep in version
  sync with the shell. The cost is ~45KB gzip of duplicated React per
  remote, and the fact that the shell can't rely on a `<script integrity>`
  attribute (dynamic `import()` doesn't support one) - which is why the
  shell verifies the SHA-384 hash itself before executing anything.
- **No React context crosses the boundary.** `mount()` receives
  `apiClient` and `roles` as plain props, not via the shell's
  `useOutletContext()` - this component tree is mounted by its *own*
  `ReactDOM.createRoot`, a separate instance from the shell's.
- **Visual integration still works.** All styling here references the
  shell's CSS custom properties (`var(--wb-navy)`, etc. from
  `frontend/src/theme.css`) directly - those are plain browser-global CSS
  variables, unaffected by the two apps having separate React instances.

## Production serving

`Dockerfile` here is now the production build: a multi-stage image that
runs `npm run build` then serves `dist/` via `nginx.conf`, which sets:
- `manifest.json` → `Cache-Control: no-cache, must-revalidate`
- `mount.*.js` → `Cache-Control: public, max-age=31536000, immutable`

For AWS/ROSA deployment specifics (ECR, OpenShift Deployment/Route,
CodeBuild pipeline scoped to just this module), see
`../deploy/rosa/mfe-pif/` and `buildspec.yml` here, and the "Deploying on
AWS + ROSA" section of `../docs/federated-module-integration.md`.

## Local dev

The MFE uses the shell-provided authenticated `apiClient` against `/pif`.
Submission, lookup, owner-scoped history and PWM verification live in
`backend/src/pif/`; no separate service folder, M2M client or port 5103 is needed.
The native backend API is `/api/pif`; old `/api/services/pif/pif` URLs remain
compatible for cached bundles. Browser code must not import backend source.

Run the main backend and shell alongside this remote. Its own `npm ci`,
`npm test`, `npm run build` and `npm run test:artifact` need only this package.
Rebuild only `mfe-pif` for UI-only releases, or `backend` for API changes.
Docker reuses the existing `pifdata` volume; direct Node development uses
`backend/pif-data/submissions.json` unless `PIF_DATA_FILE` is configured. PIF
email remains simulated; no new mail delivery integration is introduced.

```bash
npm install
npm run dev   # builds (hash + manifest) and serves dist/ on :5174
```

The shell's `modules.json` should point this module's `manifestUrl` at
`http://localhost:5174/manifest.json`.

There's no HMR loop here on purpose - `npm run dev` re-runs the same
build+manifest steps a real release does, so the deploy contract you're
testing locally is the one you'll actually ship. Re-run it after each
change.
