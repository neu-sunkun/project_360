# Independent TR and EAM portals with confidential shared Entra login

## Context
The two static mockups already deploy separately. Shared Entra supports confidential
per-application sessions, while the existing Workbench Gateway selects one application.
PIF's legacy Workflow client does not satisfy the active local JWT/session contract.

## Options
One combined SPA couples releases. Runtime microfrontends add a shell/loader dependency.
Two standalone apps with a shared source package preserve the current structure and
allow separate releases. Browser-held tokens would duplicate login policy.

## Decision
Keep two frontend images and one shared build-time package. Add a browser-facing auth
adapter to Java pif-service using the existing shared Entra private protocol, independent
JWT verification, isolated cookies and exact-origin CSRF. Preserve the existing Workbench
private-channel API guard. Portal routes independently authorize against current
tenant/object-ID mappings. No automatic grants or production register assumption.

Use additive PostgreSQL tables for explicit mappings, send-time minimal per-client
notice snapshots and append-only acceptance. Capture notices in the existing send
transaction; do not backfill, duplicate notifications or infer email delivery. Use the
existing order audit and row lock for acceptance. Migrations run separately before serving.

## Consequences
Frontend releases and rollback stay independent; shared package changes require each
consumer to rebuild when adopted. A common PIF backend/Entra outage affects both portals.
Auth adapter configuration is server-side; each production origin needs a Web callback,
secure cookies and private HTTPS transport. Cloud exposure requires separately reviewed
ingress/network/Secret configuration; it is not enabled here. Existing active Workbench
JWT/TLS/session/role and Case checks remain unchanged. New portal workflow commands
default disabled until the downstream trust/session contract is implemented and tested.

## Login session history (12 November 2026)

The approved login update uses an app-specific, 30-day HttpOnly timestamp marker
to distinguish first visits, idle timeout and the existing absolute deadline.
It contains no identity and grants no access. The adapter alone chooses `login`
after the deadline and `select_account` for an exact-Origin switch POST; switching
ends only the portal session, without Microsoft global sign-out. Explicit sign-out
forgets the marker. Native form redirects require the narrow Microsoft form-action
allowlist in both Nginx configurations. Source checks are recorded separately from
deployment. The approved local migration repair moves the unchanged portal files
to V10-V12, leaving committed batch/Bedrock/Graph V4-V9 untouched. Rehearsal and the
local-only history relabel precede the one-time out-of-order application of V4-V9;
normal validation and the full build/release gates remain required. The local
repair, clean verification, backend-first release and deployed TR/EAM login checks
completed successfully on 12 November; the report records the evidence. Serving
configuration retains normal Flyway settings, and no shared service was changed.
