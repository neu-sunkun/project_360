# Workbench: FE ⇄ BE ⇄ Flowable Workflow Engine

A Node.js "workbench" starter: React frontend, Express backend, Flowable as the
workflow/BPMN engine, Microsoft Entra ID (Azure AD) **and/or** Keycloak login,
server-side session control, OAuth2 client-credentials (m2m) service auth, a
module-driven navigation system (horizontal top bar + vertical sidebar), and
a gateway for plugging in external microservices.

## Architecture

```
┌────────────┐   Bearer token + x-session-id   ┌────────────┐      REST      ┌───────────┐
│  Frontend  │ ───────────────────────────────▶ │  Backend   │ ─────────────▶ │ Flowable  │
│ (React/    │ ◀─────────────────────────────── │ (Express)  │ ◀───────────── │ (BPMN)    │
│  Vite)     │        JSON / module config       └─────┬──────┘   basic or    └───────────┘
└──────┬─────┘                                          │         oauth2 m2m
       │ login                                          │
       ▼                                                │ proxy (http-proxy-middleware)
┌─────────────┐   OIDC   ┌──────────┐                    │ + m2m bearer token per service
│ Entra ID /  │◀────────▶│  Redis    │◀── session store   ▼
│  Keycloak   │          │ (sessions)│           ┌───────────────────┐
└─────────────┘          └──────────┘            │  Microservices     │
                                                    │  (HR, Finance, …)  │
                                                    └───────────────────┘
```

- **Single source of truth for navigation**: `backend/src/config/modules.json`
  defines every module (key, label, icon, path, required roles, children).
  The frontend fetches `GET /api/modules` (filtered to the caller's roles)
  and renders both the **horizontal NavBar** (top-level modules) and the
  **vertical SideBar** (children of whichever module is active) from that
  one list. Add a module = edit one JSON file; both bars update automatically.
- **Auth (identity)**: OIDC via **Microsoft Entra ID and/or Keycloak** — both
  can be trusted at once. The frontend logs in against whichever provider
  `VITE_AUTH_PROVIDER` names (MSAL for Entra, `keycloak-js` for Keycloak);
  the backend validates incoming access tokens against whichever provider(s)
  are listed in `AUTH_PROVIDERS`, matching each token to its issuer
  (`src/auth/providers.js`, `src/auth/auth.js`) and exposing `req.user.roles`
  for RBAC.
- **Session control**: a bare JWT can't be revoked early, idle-timed-out, or
  limited to N concurrent logins — so every validated request is also tied
  to a Redis-backed session record (`src/auth/sessionStore.js`) with a
  configurable idle timeout, absolute lifetime, and max-concurrent-sessions
  limit (oldest evicted first). `POST /api/auth/logout` revokes the current
  session; `POST /api/auth/sessions/revoke-all` signs a user out everywhere.
  The frontend mirrors this client-side (`hooks/useSessionGuard.js`): it
  warns before an idle timeout fires and detects server-side revocation
  within one poll interval.
- **M2M (service-to-service) auth**: `src/auth/m2m.js` is an OAuth2
  client-credentials token manager, used for calls that aren't made on
  behalf of an interactive user — Flowable (`FLOWABLE_AUTH_MODE=oauth2`,
  replacing the old hardcoded Basic-auth password) and any microservice
  gateway route flagged `"m2m": true` in `microservices.json`. Each m2m
  call carries a real, verifiable bearer token in addition to (not instead
  of) the forwarded `x-user-*` identity headers, so a downstream service
  can cryptographically confirm the call actually came from this backend
  rather than trusting unsigned headers alone.
- **Workflow engine**: Flowable, run via Docker, driven entirely over its
  REST API (`backend/src/workflow/flowableClient.js`) — start process
  instances, list/claim/complete user tasks, query running/historic
  instances. No custom Flowable code needed to get going; drop `.bpmn` files
  into Flowable's deployment folder or deploy via its REST API.
- **Microservices**: `backend/src/config/microservices.json` lists each
  service's env-configured base URL, path prefix, and whether it requires
  an m2m service token. The gateway (`src/services/microserviceGateway.js`)
  reverse-proxies matching routes, validates the caller's token first, and
  forwards user identity via `x-user-oid` / `x-user-roles` / `x-session-id`
  headers plus (when `m2m: true`) a client-credentials bearer token.

## Project layout

```
backend/
  src/
    auth/
      providers.js          # multi-provider OIDC config (Entra + Keycloak)
      auth.js                # requireAuth / requireRole - token verify + session
      sessionStore.js        # Redis-backed session control (idle/absolute/concurrent)
      m2m.js                  # OAuth2 client-credentials manager (service-to-service)
      entraAuth.js            # deprecated shim -> auth.js, kept for compat
    config/modules.json      # nav/module registry (edit this to add modules)
    config/microservices.json # microservice base-url + m2m registry
    modules/moduleRegistry.js # loads + role-filters modules.json
    workflow/flowableClient.js # Flowable REST wrapper (basic or oauth2 auth)
    services/microserviceGateway.js
    routes/{auth,modules,me,workflow}.routes.js
    server.js
frontend/
  src/
    auth/
      provider.js            # AUTH_PROVIDER flag (entra | keycloak)
      msalConfig.js / keycloakConfig.js
      KeycloakContext.jsx    # keycloak-js provider, mirrors useMsal's shape
      apiClient.js            # provider-agnostic axios client + session-id echo
      bypass.js
    hooks/useSessionGuard.js  # idle-timeout warning + revoked-session polling
    modules/{useModules,iconMap}.js
    components/NavBar/           # horizontal top bar
    components/SideBar/          # vertical collapsible sidebar
    pages/{WorkbenchLayout,ModulePage,Login}.jsx
    App.jsx / main.jsx           # branch by AUTH_PROVIDER / BYPASS_AUTH
keycloak/realm-export.json   # pre-built realm: clients, roles, demo users
docker-compose.yml           # Flowable + Postgres + Redis + Keycloak + backend + frontend
```

## Setup

### Option A — Keycloak (fastest way to try this locally)
The repo ships a ready-to-import realm, so there's no manual IdP console work:

```bash
cp backend/.env.example backend/.env      # AUTH_PROVIDERS already includes keycloak
cp frontend/.env.example frontend/.env
sed -i 's/^VITE_AUTH_PROVIDER=.*/VITE_AUTH_PROVIDER=keycloak/' frontend/.env

docker compose up postgres flowable redis keycloak
```

Keycloak admin console: `http://localhost:8180` (`admin` / `admin`).
Pre-created clients: `workbench-frontend` (public, PKCE), `workbench-backend`
(confidential, service account enabled — this is the backend's m2m identity),
`hr-service` (confidential, service account — example downstream m2m
consumer). Pre-created users: `supervisor` / `supervisor123` (role `sup`,
sees every module) and `advisor` / `advisor123` (role `ta`).

Then run the backend and frontend as in steps 4–5 below and sign in as
`supervisor`.

**Before anything beyond local dev**: change the `change-me` / `change-me-too`
client secrets in `keycloak/realm-export.json` (and the matching
`M2M_CLIENT_SECRET` / `MS_HR_M2M_CLIENT_SECRET` in `backend/.env`), and swap
`start-dev` for `start --optimized` with a real database in
`docker-compose.yml`.

### Option B — Microsoft Entra ID
1. **Backend API app** — expose an API scope, e.g. `access_as_user`
   (App registrations → your backend app → Expose an API).
2. **Frontend SPA app** — add a Redirect URI (`http://localhost:5173`,
   type SPA), and under API permissions add the backend app's
   `access_as_user` scope, then grant admin consent.
3. (Optional, for RBAC) Define app roles (`Admin`, `HR`, `Finance`, …) on the
   backend app registration and assign them to users/groups — these show up
   as `roles` in the access token and drive both module visibility
   (`modules.json` → `roles`) and the microservice gateway's identity headers.
4. Leave `VITE_AUTH_PROVIDER=entra` (the default) in `frontend/.env`.

### Both at once
Set `AUTH_PROVIDERS=entra,keycloak` on the backend (the default in
`.env.example`) to accept tokens from either — useful when staff federate
through Entra ID and external partners/contractors come in through
Keycloak. `VITE_AUTH_PROVIDER` only controls which one *this particular
frontend build* logs in against; you'd ship two builds (or a runtime
picker) to let end users choose.

### 1b. (Optional) Skip auth entirely for local dev
Both apps support a `BYPASS_AUTH` flag so you can run the workbench before
any IdP is configured at all:

```bash
# backend/.env
BYPASS_AUTH=true
BYPASS_USER_ROLES=sup   # comma-separated persona keys: ta, fin, cus, sup

# frontend/.env
VITE_BYPASS_AUTH=true
VITE_BYPASS_USER_ROLES=sup
```

With both set, the backend skips token validation *and* session control
entirely and attaches a mock user/session (`src/auth/auth.js`), and the
frontend skips both the MSAL and Keycloak login flows entirely
(`src/auth/bypass.js`), landing straight on the workbench shell.

**This is a local-dev convenience only.** Both flags default to `false`.
There's no environment check beyond the flag itself — a deployed server
with `BYPASS_AUTH=true` has no authentication at all, and
`VITE_BYPASS_AUTH=true` is baked into the built client bundle. Never set
either outside your own machine, and don't set only one side (mismatched
flags just mean API calls will 401).

### 2. Configure environment
```bash
cp backend/.env.example backend/.env
cp frontend/.env.example frontend/.env
# fill in the provider values for whichever option(s) you chose above
```

### 3. Run Postgres, Flowable, Redis, (and Keycloak if using Option A)
```bash
docker compose up postgres flowable redis keycloak
```
Flowable REST will be at `http://localhost:8090/flowable-rest` (default
creds `rest-admin` / `test` — change these, or switch
`FLOWABLE_AUTH_MODE=oauth2` for m2m auth, for anything beyond local dev).
Redis persists session state; without it the backend falls back to an
in-memory session store (single process, local dev only — see the loud
warning it prints).

### 4. Run backend
```bash
cd backend
npm install
npm run dev
```

### 5. Run frontend
```bash
cd frontend
npm install
npm run dev
```

Visit `http://localhost:5173` → redirected to your chosen IdP's login →
lands on the workbench shell with the module-driven nav bars.

## Session control
- `SESSION_IDLE_TIMEOUT_MIN` (default 30) — no request for this long signs
  the session out, even if the underlying token is still valid.
- `SESSION_ABSOLUTE_TIMEOUT_HOURS` (default 10) — hard cap on a session's
  lifetime regardless of activity.
- `SESSION_MAX_CONCURRENT` (default 5) — oldest session is evicted once a
  user exceeds this many concurrent logins.
- `GET /api/auth/session` — current session's timing, for the frontend's
  idle-timeout countdown.
- `GET /api/auth/sessions` — every active session for the caller.
- `POST /api/auth/logout` — revokes the current session (and returns the
  IdP's end-session endpoint, for Keycloak's SSO cookie cleanup).
- `POST /api/auth/sessions/revoke-all` — "sign me out everywhere".

## M2M (service-to-service) auth
- `M2M_CLIENT_ID` / `M2M_CLIENT_SECRET` / `M2M_TOKEN_ENDPOINT` — the
  backend's own service-account credentials, used when
  `FLOWABLE_AUTH_MODE=oauth2` and as the default for any `microservices.json`
  entry with `"m2m": true` that doesn't specify its own client.
- Per-service m2m clients: set `m2mClientIdEnv` / `m2mClientSecretEnv` /
  `m2mTokenEndpointEnv` on a `microservices.json` entry (see the `hr`
  example) to give that one downstream service its own dedicated client,
  so a leaked secret can't be replayed against every service.
- Tokens are cached and refreshed ~30s before expiry (`src/auth/m2m.js`),
  not fetched on every call.

## Customizing modules / navigation
Edit `backend/src/config/modules.json`. Each entry:
```jsonc
{
  "key": "hr",              // unique id
  "label": "HR",            // nav label
  "icon": "users",          // maps to frontend/src/modules/iconMap.js
  "order": 3,               // position in horizontal bar
  "path": "/hr",            // route prefix
  "type": "microservice",   // "internal" | "workflow" | "microservice"
  "serviceKey": "hr",       // ties to microservices.json when type=microservice
  "roles": ["HR", "Admin"], // roles allowed to see this module ("*" = everyone)
  "children": [ { "key": "hr-employees", "label": "Employees", "path": "/hr/employees" } ]
}
```
No frontend code changes are required to add, hide, reorder, or role-gate a
module — the NavBar and SideBar both re-render from this list.

## Adding a microservice
1. Add an entry to `backend/src/config/microservices.json` (serviceKey,
   `baseUrlEnv`, `pathPrefix`, and `m2m: true` + client env var names if it
   needs a verifiable service token rather than just identity headers).
2. Set that env var (and, if `m2m: true`, the client id/secret env vars) in
   `backend/.env` to the service's base URL / credentials.
3. Add a corresponding module (`type: "microservice"`, matching
   `serviceKey`) to `modules.json` so it appears in the nav.
4. The gateway auto-registers a proxied, auth-checked route for it — no
   backend code changes needed, and no frontend rebuild either (the
   frontend reads modules.json's contents live via `GET /api/modules`).

**Worked example:** `services/pif-service` implements the PIF Trade
Notification & Verification process end-to-end (see its own README for
requirements traceability) and is wired in exactly this way — a new
**Orders** group with a **PIF Trade Notification** module, its own m2m
client (`pif-service` in `keycloak/realm-export.json`), and two new
persona roles (`tr`, `pwm`) added to `personas`. Nothing in `frontend/`
changed to add it.

## Federated (independently-deployed) modules
A module can have bespoke UI without being bundled into `frontend/` at
all. Set `"type": "federated"` and a `"manifestUrl"` in `modules.json`
instead of building the screen into the shell:

```jsonc
{ "key": "pif", "type": "federated",
  "manifestUrl": "https://pif-ui.internal/manifest.json", "path": "/orders/pif", ... }
```

`frontend/src/pages/ModulePage.jsx` resolves the current route against
this registry and, for a federated entry, hands off to
`frontend/src/modules/FederatedModule.jsx`, which:
1. fetches `manifest.json` (short-cache - the one mutable pointer),
2. fetches the content-hashed entry file it names and verifies its SRI
   hash against `manifest.integrity`,
3. only then imports the verified bytes (via a `Blob` URL, since native
   `import()` has no `integrity` attribute) and calls the two functions
   it's required to export - `mount(container, props)` / `unmount(container)`.

See `pif-ui/README.md` for the full contract; the short version:

- The remote bundle is fully self-contained (its own React/ReactDOM
  inlined) — no `shared`/`external` config, no version to keep in sync
  with the shell. The trade-off: the shell can't lean on a version
  handshake for trust, which is why it verifies the bundle's hash itself
  before executing it.
- `props` (`{ apiClient, roles }`) is the *only* channel into the remote —
  React context can't cross the boundary, since the remote mounts its own
  React root.
- Shipping a new build of a federated module's UI means: build (hashes
  the output + regenerates `manifest.json`), upload the new file, publish
  the new `manifest.json` last so the swap is atomic. `modules.json` in
  this repo is edited once, ever, per module — never again per release.
  `frontend/` is never rebuilt or redeployed for it, the same way adding
  a microservice already doesn't require touching `backend/` code.
- Rollback is republishing a previous `manifest.json` — the old hashed
  files are still sitting in storage, untouched.

`pif-ui/` is the reference implementation — PIF's UI used to live in
`frontend/src/pages/pif/` and has been moved out entirely.

**Adding another federated module?** See
`docs/federated-module-integration.md` for the full step-by-step — the
structure above is generic (every federated module follows the same
manifest/hash/integrity contract), so it's written once there rather than
re-derived from the PIF example each time.

## Design match
The nav components are styled to match the uploaded TODP design:
- **Vertical sidebar** (`components/SideBar`): navy (`#1A3A5C`), collapsible
  to a 60px icon rail, grouped by business domain ("Clients", "Operations",
  "Reference & Records", "Administration", …), each item shown as a 2-letter
  abbreviation badge + label + optional count badge, with a "Recent" list at
  the bottom (tracked client-side per session).
- **Top bar** (`components/NavBar`): app title + badge, a live search-as-you-type
  box that filters modules, business date, notification bell, help button,
  and a user avatar/name/role menu (with sign-out) sourced from the active
  identity provider — all built with the same hand-drawn CSS shapes (no icon
  library) as the original design. Shows an idle-timeout warning banner when
  a session is close to expiring.
- Design tokens (colors, fonts) live in `frontend/src/theme.css` as CSS
  variables, pulled straight from the design's color palette (navy, red,
  teal, amber, neutral scale).

### Personas → roles
The design's four personas (Trading Adviser, Finance/Operations, Custody,
Supervisor) map directly to `modules.json`'s `roles` arrays as lowercase keys
(`ta`, `fin`, `cus`, `sup`). Role matching is case-insensitive, so define
your Entra app roles or Keycloak realm roles however your org's naming
convention prefers (e.g. `Supervisor`) — they'll match `sup` in the config.
`GET /api/modules` also returns the `personas` list so an admin screen can
label roles consistently.

Further customization: send more design screens and I'll extend the same
components (e.g. the work queue table, client 360 header) using the same
module-registry-driven approach.

