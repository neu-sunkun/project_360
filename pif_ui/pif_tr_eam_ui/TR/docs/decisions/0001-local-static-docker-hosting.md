# 0001 - Serve the local static mockup with Nginx in Docker

The user requested independent Docker hosting for the three existing page apps. This app previously had only a local Vite preview.

Use its existing production build in a dedicated Nginx image and its own Compose project. Build with the host Node toolchain, then copy only dist and the Nginx configuration into the runtime image. This follows the existing local static build and requires no package, API or application logic changes. Running Vite in the container was considered; the production bundle and static Nginx runtime provide the intended hosting behavior.

The container runs as UID/GID 101, listens on 8080 and publishes only 127.0.0.1:5193. Its root filesystem is read-only; temporary Nginx files use a bounded /tmp tmpfs. Logs use stdout/stderr, /healthz is dependency-free, and SIGQUIT allows graceful shutdown. No named data volumes or shared backend networks are used.

The page is a static sample with no secrets, authentication or outbound calls. CSP permits same-origin packaged assets, denies connections, objects and form submissions, and allows framing only by the same origin. No HSTS is set for local HTTP. HTML/config revalidate; hashed assets cache for one year and missing assets return 404. The root path remains unchanged; the TR app uses fragment routing.

This adds only this independent local container and port. There is no Kubernetes, cloud, database, existing application-container or shared-service rollout. The first deployment has no previous container image; stopping this Compose project is its initial rollback. Preserve a prior image tag before any subsequent replacement.
