# PIF TR and EAM portals

Two internet-facing portals for PIF orders, each signed in with Microsoft Entra through the Workbench gateway:

- **TR** (`TR/`): a trading representative reviews the orders assigned to them (Awaiting Review, Awaiting
  Acceptance, Returned for Correction, Completed).
- **EAM** (`EAM/`): an external asset manager sees and acknowledges the order notices for its firm.

Each is a separate React/Vite build, Docker image and release. They share login and API handling through the
`shared/` workspace package. The browser calls only its own origin: `/api/portal/{tr|eam}/...` (session, auth/login,
auth/logout, auth/switch, orders and notices). Each portal's nginx proxies `/api/` to the gateway, so the HttpOnly,
app-specific session cookies stay first-party. No token or key reaches the browser. [AGENTS.md](AGENTS.md) has the
security and business rules.

## Build and test locally

Use Node.js 22.18 or newer, from this folder:

```powershell
npm ci
npm exec --workspace shared -- vitest run --config ../vitest.config.ts
npm test --workspace TR
npm run build:tr
npm run build:eam
```

Run one portal with Vite: `npm run dev --workspace pif-tr` (or `pif-eam`). Local Docker hosting, including the
local PIF backend Compose project (`compose.backend.yaml`), is in `TR/DOCKER.md` and `EAM/DOCKER.md`.

## Runtime configuration

The images contain only the built bundle and nginx. At start, `nginx/start.sh` validates `PORTAL_BACKEND_URL` (an
`http(s)://host[:port]` origin, no path), renders `/tmp/nginx.conf` with it and starts nginx, so the root filesystem
stays read-only with only `/tmp` writable. The default, `http://pif-portals-backend:8083`, is the local Compose
backend; Kubernetes sets the Workbench gateway. Health is `/healthz` on port 8080.

## Deployment

`deployment/` holds the Helm chart and its values:

- `deployment/chart/`: one chart for both portals (`portals.tr` and `portals.eam`), each with its own Deployment,
  Service and, when enabled, Ingress and PodDisruptionBudget (`pif-tr-ui`, `pif-eam-ui`).
- `deployment/dev.yaml`, `uat.yaml`, `prod.yaml`: per-environment values. UAT and production hold `<placeholders>`
  (hosts, certificate, ingress class and scheme, WAF, gateway host) to fill in before their first release.
- `deployment/dev-deploy.json`: what the dev pipeline builds and deploys. Its build step, `deployment/build.sh`,
  runs `npm ci`, the tests and both builds in a Node container, then each image copies its `dist/`.

Each environment also needs:

- Entra Web redirect URIs `<tr-origin>/api/auth/entra/callback/pif-tr` and
  `<eam-origin>/api/auth/entra/callback/pif-eam`;
- the gateway's portal settings: `PIF_PORTAL_ENABLED=true`, `PIF_TR_ORIGIN` and `PIF_EAM_ORIGIN` set to the exact
  portal origins, and the tenant and audience keys in the gateway's `docs/shared-entra-service.md`;
- edge protection for internet-facing pages (WAF with rate limiting) in front of both hosts.
