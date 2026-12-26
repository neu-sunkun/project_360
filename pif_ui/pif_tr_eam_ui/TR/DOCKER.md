# Local Docker hosting

This app is hosted independently at http://localhost:5193/ in container pif-tr-preview. Its Compose project is pif-tr-preview and its image is local/pif-tr-preview:0.1.0. Docker must be running on this PC.

From this folder, build and start it:

```powershell
npm ci
npm run build
docker compose up -d --build --wait
```

Run `npm test` before building when changing TR navigation or form guards. The first review page is http://localhost:5193/#/review/PIF-20261022-0417.

Check status or logs:

```powershell
docker compose ps
docker compose logs --tail 50 web
```

Stop this app independently with `docker compose down`. Start its existing image with `docker compose up -d --wait`. Changes require another production build and image build.

The container publishes only 127.0.0.1:5193, runs Nginx on port 8080 as UID/GID 101 and uses a read-only root filesystem with a temporary /tmp mount. It restarts with Docker unless explicitly stopped. Only the production bundle and Nginx configuration are included. There are no data volumes, backend integrations or real approval/acceptance actions.

Health is available at /healthz. HTML revalidates, hashed assets cache for one year and missing assets return 404. Nginx's security headers follow the static-app policy recorded in AGENTS.md.

The image proxies `/api/` to `PORTAL_BACKEND_URL`, an `http(s)://host[:port]` origin without a path. It defaults to `http://pif-portals-backend:8083`, the local backend that compose.portal.yaml reaches; set the variable to use another backend. At start, nginx/start.sh validates it and renders /tmp/nginx.conf, so the read-only root and /tmp tmpfs are unchanged. The Kubernetes deployment (Helm chart and per-environment values) is in ../deployment; see ../README.md. See docs/decisions/0001-local-static-docker-hosting.md for the deployment choice and initial rollback.
