# Outstanding Notices

## Live portal (2026-11-04)
The production entry now mounts src/LiveApp.tsx with shared Entra login and scoped
PIF notice APIs. The original App.tsx remains a reference mockup only. Follow
../AGENTS.md for security, workspace builds, exact-version acceptance and release
gates. Use compose.yaml plus compose.portal.yaml to release independently. API
traffic is same-origin through Nginx; CSP permits same-origin connections. No keys
or tokens enter browser storage. Static action descriptions below apply only to
the retained reference file. Do not invent due dates or claim confirmed delivery.

Local Docker hosting is now configured: Compose project/container `pif-eam-preview`, host `127.0.0.1:5192`, Nginx port 8080. Build the production bundle on the host before building the runtime image. The container runs as UID/GID 101 with a read-only root and bounded /tmp tmpfs, no capabilities and no-new-privileges. Health is /healthz; shutdown uses SIGQUIT and a 15-second grace period. No shared data volumes or backend network are used. HTML/config revalidate; hashed assets cache for one year and missing assets return 404. CSP allows only same-origin packaged assets, denies outbound connections, objects and form submissions, and allows only same-origin framing. This policy matches the static sample's absence of APIs, external assets, credentials and authentication. See DOCKER.md and docs/decisions/0001-local-static-docker-hosting.md. There is no Kubernetes or cloud rollout.

This standalone React and TypeScript app recreates the supplied EAM notice list screenshot. Vite builds static files into `dist/`. Preserve the requested Outstanding Notices page title, compact desktop table, blue actions, due badges and rounded outer table border. Narrow screens scroll the table horizontally.

All notice records and due values are fixed reference-image examples. Tabs and checkboxes use local component state. Acceptance buttons only show a demo message; they must not imply a persisted acceptance. The reference footer mentions Entra and firm access, but this mockup has no authentication, authorization, API, audit or browser storage integration.

Run `npm run build` for strict TypeScript checking and production build. Use semantic table headings, named checkbox controls, native buttons and visible keyboard focus. No numerical bundle budget is established; keep dependencies limited to React and build/type tooling. Local Docker hosting is configured as described above; no cloud deployment is implied.
