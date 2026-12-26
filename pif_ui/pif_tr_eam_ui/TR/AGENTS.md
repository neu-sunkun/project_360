# Awaiting Approval

## Live portal (2026-11-04)
The production entry now mounts src/LiveApp.tsx with shared Entra login and real PIF
APIs. The original App.tsx/model/routes remain reference mockup fixtures only. Follow
../AGENTS.md for security, workspace builds, scoped API data and release gates. Use
compose.yaml plus compose.portal.yaml for the independent live frontend release.
API traffic is same-origin through Nginx; CSP now permits same-origin connections.
No tokens or keys are stored in browser storage. Preserve the design below. Legacy
static action descriptions below apply only to retained reference files.

Local Docker hosting is now configured: Compose project/container `pif-tr-preview`, host `127.0.0.1:5193`, Nginx port 8080. Build the production bundle on the host before building the runtime image. The container runs as UID/GID 101 with a read-only root and bounded /tmp tmpfs, no capabilities and no-new-privileges. Health is /healthz; shutdown uses SIGQUIT and a 15-second grace period. No shared data volumes or backend network are used. HTML/config revalidate; hashed assets cache for one year and missing assets return 404. CSP allows only same-origin packaged assets, denies outbound connections, objects and form submissions, and allows only same-origin framing. This policy matches the static sample's absence of APIs, external assets, credentials and authentication. See DOCKER.md and docs/decisions/0001-local-static-docker-hosting.md. There is no Kubernetes or cloud rollout.

Standalone React and TypeScript static mockup of the supplied TR awaiting-review screenshot. Vite builds static files into `dist/`. Preserve the browser title Awaiting Approval, visible heading Awaiting your review, 360 header, compact table, rounded border, three check-badge colours and explanatory notes. Narrow screens scroll the table horizontally.

Sample data and all tab counts are fixed reference-image content. Tabs only switch local views. Review links use hash routes with selected order references and open the Review and approve page. Preserve browser Back, refresh, the list breadcrumb and safe handling of unknown references. Keep the instruction panel, read-only Client/EAM fields, editable extracted fields, required Knock-in barrier warning and disabled action for missing fields/unmatched clients. Form edits are local and reset when leaving the page. Approval and correction actions only display explicit preview messages.

There is no mailbox integration, extraction, approval, sender/client validation, Entra authentication, ownership scoping, API or browser storage. Form guards only check sample-text presence and the sample ownership status. Do not imply that a static action sent or approved an order. No new server route, API contract or Nginx fallback is needed for the hash URLs.

Run `npm run build` for strict TypeScript checking and production build. Run `npm test` on Node.js 22.18 or newer for selected-reference routing and approval presentation guards. Use semantic table headings, labelled inputs, named links/buttons and visible keyboard focus. No numerical bundle budget is established; keep dependencies limited to React and build/type tooling. Local Docker hosting is configured as described above; no cloud deployment is implied.
