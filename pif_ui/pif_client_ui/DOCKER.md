# Local Docker hosting

The independent Compose project/container pif-client-preview serves http://127.0.0.1:5191/ using local/pif-client-preview:0.1.0. Docker must be running. Build the bundle on the host before building the runtime image:

```powershell
npm ci
npm run build
$env:PIF_GATEWAY_ORIGIN = 'http://127.0.0.1:4000'
docker compose build
docker compose up -d --wait
```

PIF_GATEWAY_ORIGIN defaults to http://127.0.0.1:4000. This must be the gateway origin reachable by the client's browser, not a Docker-internal hostname. Use an HTTP(S) origin without a path or trailing slash; invalid values fail container startup. The startup script validates it, writes /tmp/config.json and renders /tmp/nginx.conf from the same value, then execs nginx. No token or secret belongs in this variable. Production HTTPS pages require an HTTPS gateway. The gateway must permit the page origin via CORS and expose the public view/accept endpoints without login.

```powershell
curl.exe -i http://127.0.0.1:5191/healthz
curl.exe -i http://127.0.0.1:5191/
curl.exe -i http://127.0.0.1:5191/config.json
docker compose ps
docker compose logs --tail 50 web
```

Confirm health returns 200; config returns the configured apiBaseUrl; CSP includes `connect-src 'self' http://127.0.0.1:4000` (or the chosen origin), `frame-ancestors 'none'`; X-Frame-Options is DENY; Referrer-Policy is no-referrer; HTML and config are no-store. Hashed assets cache for one year; missing assets return 404. Gateway errors do not make the static health check fail.

Stop with `docker compose down`. Start the existing image with `docker compose up -d --wait`. Bundle changes require another host build and image build; origin changes require container recreation, not a bundle rebuild.

Nginx runs as UID/GID 101 on port 8080 with a read-only root filesystem and bounded /tmp tmpfs, no capabilities and no-new-privileges. The binding is loopback only, there are no data volumes, logs use stdout/stderr, and SIGQUIT plus 15-second grace allows shutdown. The image includes only dist and nginx startup/configuration files: no mock API. The Kubernetes deployment (Helm chart, per-environment values and the dev pipeline descriptor) is in deployment/. [ADR 0002](docs/decisions/0002-client-acceptance-link.md) supersedes the original static/no-network policy in ADR 0001. Preserve the previous image tag for rollback before replacement.
