# Java API migration note

Gateway responsibilities and HTTP contracts now live in the independent `workbench_backend/src/main/java/com/workbench/gateway` package. Configuration is in `src/main/resources/config/microservices.json`; controller/service/repository additions use Java and Maven, not the historical Express files below. See the current API README. The protocol/design examples below remain reference material, not source paths or startup commands.

# Gateway Integration Guide for a New Module

This guide explains how to integrate your module with the workbench gateway so your UI can call backend APIs through a consistent path, auth, and policy layer.

## Integrated Workflow application services

The existing dispatcher now also proxies workflow-platform, workflow-platform-cases and workflow-platform-notifications, preserving request streams, verified identity and auth. Configure the matching MS_WORKFLOW_PLATFORM_*_BASE_URL values. Workflow/Email UI is local SPA source; Cases assets use /ui/cases/ and UI_CASES_BASE_URL. Recovery/replay credentials are server-side mounted files and require a verified supervisor. Existing business service registrations/startup are retained. See [Workflow SPA integration](workflow-spa-integration.md) for paths, deployment and verification.

## What "gateway integration" means here

In this repository, integration usually has two parts:

1. API path integration through the backend gateway at `/api/services/<serviceKey>/...`.
2. Optional navigation integration so your module appears in the shell via `modules.json`.

If your module is UI-only and does not call a separate upstream service, you can skip the gateway route setup and only register shell navigation.

## Architecture boundaries

- Browser never calls upstream services directly.
- Browser calls backend routes under `/api`.
- Gateway dispatches `/api/services/*` based on [backend/src/config/microservices.json](../backend/src/config/microservices.json).
- Auth is enforced by backend middleware unless explicitly disabled per service.

## Prerequisites

- Working local stack (`docker compose up -d --build`).
- Local env files present:
  - `backend/.env`
  - `frontend/.env`
  - `services/<your-service>/.env` (if applicable)
- Auth mode aligned for local dev (bypass on both sides, or real login on both sides).

## Part A: Add a new gateway-proxied service

### 1) Define service in gateway config

Edit [backend/src/config/microservices.json](../backend/src/config/microservices.json) and add an entry in `services`.

Example:

```json
{
  "serviceKey": "my-module",
  "baseUrlEnv": "MS_MY_MODULE_BASE_URL",
  "pathPrefix": "/api/services/my-module",
  "stripPrefix": true,
  "requiresAuth": true,
  "roles": ["sup", "fin"],
  "m2m": true,
  "m2mClientIdEnv": "MS_MY_MODULE_M2M_CLIENT_ID",
  "m2mClientSecretEnv": "MS_MY_MODULE_M2M_CLIENT_SECRET",
  "m2mTokenEndpointEnv": "M2M_TOKEN_ENDPOINT"
}
```

Notes:

- `serviceKey` must be unique.
- `pathPrefix` is what the browser/backend client calls.
- `stripPrefix: true` means upstream receives only the remainder path.
- `roles` controls access after auth.
- `m2m: true` makes gateway fetch a service token for upstream calls.

### 2) Add environment variables

Add these to `backend/.env` (and keep `.env.example` updated if needed):

```env
MS_MY_MODULE_BASE_URL=http://localhost:5301
MS_MY_MODULE_M2M_CLIENT_ID=my-module-service
MS_MY_MODULE_M2M_CLIENT_SECRET=change-me
```

If your upstream does not require M2M, set `m2m` to `false` and omit the M2M vars.

### 3) Ensure upstream validates expected auth mode

Decide one model:

- Forwarded user token (`forwardAuthorization: true`, `m2m: false`), or
- Gateway-issued service token (`m2m: true`, recommended for service-to-service).

Avoid enabling both unless you intentionally need that behavior.

### 4) Rebuild backend service

```powershell
docker compose up -d --build backend
```

### 5) Verify route behavior

- Open backend health endpoints: `/health`, `/ready`.
- Call your route through gateway, for example:
  - `GET /api/services/my-module/health`
- Inspect backend logs for status, timeout, auth, or circuit-breaker issues.

## Part B: Register module in shell navigation (optional)

If your module should appear in the workbench sidebar, add an item in [backend/src/config/modules.json](../backend/src/config/modules.json).

Use one of the types based on your UX:

- `"type": "microservice"` for shell-hosted placeholder/integration route.
- `"type": "federated"` for independently built UI remote with manifest.
- `"type": "internal"` for pages rendered by shell code.

Example (`microservice`):

```json
{
  "key": "my-module",
  "label": "My Module",
  "abbr": "MM",
  "group": "Clients",
  "order": 20,
  "path": "/clients/my-module",
  "type": "microservice",
  "service": "my-module",
  "roles": ["sup", "fin"]
}
```

After updating `modules.json`, rebuild backend container because config is baked into image:

```powershell
docker compose up -d --build backend
```

## Part C: Call the gateway from UI

Use the injected/authenticated `apiClient` and call relative `/api` paths.

Example:

```js
const response = await apiClient.get("/services/my-module/accounts");
```

Do not call upstream host URLs from browser code.

## Security and policy checklist

- Keep `requiresAuth: true` unless endpoint is intentionally public.
- Restrict `roles` to minimum required access.
- Keep request validation in upstream API even when gateway validates auth.
- Do not log credentials or tokens.
- Keep secrets in `.env`, never commit them.

## Troubleshooting

### 401 on `/api/modules` or gateway route

Cause: frontend/backend auth mode mismatch.

Check:

- `frontend/.env`: `VITE_BYPASS_AUTH=true` for local bypass mode.
- `backend/.env`: `BYPASS_AUTH=true` for local bypass mode.
- Rebuild affected services after env changes:

```powershell
docker compose up -d --build backend frontend
```

### 502 or 503 from `/api/services/<serviceKey>/...`

Check:

- `MS_<...>_BASE_URL` points to reachable upstream.
- Upstream container/process is running.
- M2M token endpoint/client credentials are valid when `m2m: true`.
- `docker compose logs --tail=100 backend` for gateway error payloads.

### Path looks correct but upstream gets wrong route

Check `pathPrefix` and `stripPrefix` in `microservices.json`.

With `stripPrefix: true`, request:

- `/api/services/my-module/v1/items`

becomes upstream path:

- `/v1/items`

## Integration test quick pass

1. `docker compose ps` shows backend and target service running.
2. `GET /api/modules` returns 200.
3. `GET /api/services/my-module/health` returns expected status.
4. Protected route denies unauthorized role and allows authorized role.
5. UI screen loads and reads data through `apiClient` path under `/api/services/my-module/...`.

## Related references

- [backend/src/config/microservices.json](../backend/src/config/microservices.json)
- [backend/src/config/modules.json](../backend/src/config/modules.json)
- [backend/src/gateway/dispatcher.js](../backend/src/gateway/dispatcher.js)
- [backend/src/auth/auth.js](../backend/src/auth/auth.js)
- [docs/federated-module-integration.md](./federated-module-integration.md)
- [README.md](../README.md)
