# Shared Entra integration

## Active local Docker/kind deployment (2026-11-03)

Latest shared Entra source is running as the independent Docker service
`workbench_shared_entra-entra-service-1`. Gateway remains in the existing
`kind-workflow-jwt-local` cluster; no legacy Compose API was started. Its matching
frontend is deployed locally and `/api/auth/config` selects `backend` using
`ENTRA_AUTH_MODE=service`. The registered application origin for this activation
is `http://localhost:5173`; use that address for the browser acceptance check.

The Gateway gained only the private identity URL, matching channel Secret mount
and Docker host alias. Existing workload JWT/TLS, ServiceAccounts/projections,
business session/RBAC guards, keys, storage and LAN listeners were retained.
Docker/private development HTTP is explicitly selected; EKS settings remain off
and unchanged. Confidential application credentials were reused from the matching
existing directory application, without rotation or new Entra permissions.

The existing RBAC cache migration and the two shared-service additive migrations
were rehearsed against a restored backup before live application. Seven RBAC tables
remain. The new sync role has no superuser, CREATEDB or CREATEROLE authority. Live
sync succeeded with saved delta checkpoints. Frozen-backup comparison verified
preservation of original roles/assignments, local groups/memberships, user IDs and
suspensions; inactive groups were not reactivated.

All 11 shared-service tests passed without skips, including synthetic confidential
login/refresh, encrypted Redis sessions and restored-copy publication. All 18 live
service-JWT checks passed after activation. Gateway preflight verified a Microsoft
authorization-code redirect, S256 PKCE, the expected Web callback and an HttpOnly
cookie, without exposing state or cookies. A real signed-in browser acceptance
check still requires the user to complete Microsoft sign-in.

Private configuration, backups, release scripts, original Gateway deployment and
evidence are under `services/entra_service/.local/deploy-20261103/` and its existing
`.local` credential files. Retain them. Do not rerun initial credential generation
or blindly recreate Gateway from legacy Compose. Coordinate future service IP/key
mount updates through the saved local release script. A rollback selects bearer
mode again while retaining all additive database objects and current data.

The independent `services/entra_service` service owns confidential Entra
login, token renewal, encrypted identity sessions and Graph synchronization.
Workbench retains signature/issuer/tenant/audience/scope/allowed-client checks,
PostgreSQL RBAC, five-minute role caching, local policy management, business API
guards and existing Workbench sessions. Domain ownership and Workflow/Case rules
remain independent. Workload JWTs are not user login tokens.

`ENTRA_AUTH_MODE=bearer` preserves existing MSAL login during staging/rollback.
`ENTRA_AUTH_MODE=service` obtains the original Entra access token using the private
channel, independently verifies it, resolves RBAC and binds its login UUID to the
canonical Workbench session. The token is injected into the server-side request
so Workflow/Case/recovery code receives the same delegated-token contract. Tokens
and private keys never appear in browser JSON or headers. The frontend receives
an HttpOnly application cookie and a session-bound CSRF token for unsafe methods.
Role/session expiry and revocation still apply; revoked bindings cannot create new
sessions. Changed-account/session headers are rejected until the old tab reloads.

Public entry points are `/api/auth/config`, `/api/auth/entra/login`,
`/api/auth/entra/callback/{registered-app}`, `/api/auth/entra/status` and the
validated Graph notification route `/api/entra-sync/notifications/{tenant}`.
The callback uses a separate **Web redirect URI**, e.g.
`http://localhost:5173/api/auth/entra/callback/workbench`. The existing root SPA
redirect remains available for rollback. The gateway forwards code/state to the
identity service and never exposes redeemed tokens to the browser. Existing
SPA-only configuration cannot be silently reused as a public
client or bypassed by spoofing Origin. The status endpoint returns authentication
availability only, never tokens/profile/roles. It allows a staged service login
check while the global browser flow remains MSAL.

Configure `ENTRA_SERVICE_URL`, `ENTRA_SERVICE_APP_ID` and
`ENTRA_SERVICE_KEY_FILE` using the service's per-application channel file. HTTPS is
required unless `ENTRA_SERVICE_ALLOW_HTTP=true` explicitly selects a private
development transport. Compose overlay `compose/compose.entra-service.yml` must
be added to **all existing overlays**, retaining current feature, inbox, JWT,
recovery, LAN, TLS and private mount settings. It loads ignored `.env.entra.local`.
The shared service's setup script prepares that sidecar with bearer mode selected.

Helm's `entraService` section is disabled until the operator has provisioned and
validated the separate shared service, credentials, encrypted Redis and existing
Web callback. Changing that flag selects frontend authentication at runtime; no
new client secret/browser build argument is introduced. The frontend image stays
compatible with both modes during cutover. Existing active sessions may need an
explicit new login when switching to service-bound sessions.

Live Directory browsing keeps its routes and JSON shape, using the shared service
after activation and retaining existing superadmin/OID guards. Superadmin can read
`GET /api/entra/groups/sync-status` or queue `POST /api/entra/groups/sync`.
The sync writer is separately restricted and cannot change local roles,
administrative grants, suspensions, local groups/memberships or freshness policy.
The existing role-cache notification triggers see its committed publications.
`RbacService.dashboard` now explicitly selects public sync fields, excluding opaque
Graph checkpoints/subscription state. The owner migration also excludes those
fields from browser-readable audit JSON. The seven-table design remains.

Run the gateway's full Java21 test suite with disposable PostgreSQL fixtures,
including `EntraServiceClientTest`, `ApiSecurityRbacTest` and `BoundSessionsTest`.
The shared service's synthetic OIDC provider exercises PKCE, nonce/signature,
refresh and logout; its directory fixtures verify preservation/rollback and
least privilege. Build/test the shell and shared Cases contract. Real Entra Web
platform registration, signed-in acceptance and cloud rollout remain explicit
deployment checks, not claims inferred from health probes.

The full regression run also exposed the existing PIF test route selecting the
export URL. Its setting selection now uses PIF_SERVICE_URL for that route, with
the existing no-fallback test retained; no PIF domain behavior is changed.

## EKS development rollout

The committed EKS values now select `entraService.enabled=true`, matching local
backend login. The explicit private-HTTP exception is scoped to namespace `dev`;
it carries original user tokens over the private cluster network, matching this
environment's existing development transport. A production release needs a trusted
TLS/mesh endpoint and `allowPrivateHttp=false`.

Sharedservices owns ordinary configuration, stable generated keys and an
owner-only migration Job; its serving pods never receive RDS admin credentials.
It derives public identifiers/origin/timeouts from the existing gateway and reuses
existing Redis and RDS references. Existing gateway Entra Secret references are
discovered and mounted directly; no reseeding is required. Its local OAuth seed
script is only a fallback if the private client credential is absent from EKS.
No secret value belongs in a commit. The
existing Entra app needs the deployed `/api/auth/entra/callback/workbench` URI
under Web, retaining the SPA root for rollback.

Deploy sharedservices first, then a compatible appshell, then this backend. Before
Helm replacement the backend pipeline validates the matching private key, service
readiness, a recent successful directory publication, and a frontend bundle that
supports `/api/auth/config`. Failure leaves the gateway deployment untouched.
An in-progress scheduled poll is accepted only when its last committed success is
still recent. Missing, malformed, stale or implausibly future publication times
fail the deployment preflight. This deployment check adds no application access
freshness block.
Its existing workload JWT/inbox/domain settings and RBAC checks remain independent.
No local supervisor/default-role grant is added. The five-minute cache and commit
notifications retain their existing behaviour. Webhooks remain off; five-minute
delta reconciliation runs in the shared service.

Explicit rollback uses `entraService.enabled=false`; the preflight permits it
without a healthy shared service. Retain the SPA registration and compatible
frontend. No EKS deployment or commit is performed by preparing these files.

## Local release status (2026-11-02)

The shared service, gateway integration and new frontend are deployed locally.
The user explicitly approved local deployment from `dev`, overriding the UI guide's
branch restriction for this release. Existing URLs, Docker networks, mounts and
unselected services are retained; EKS is unchanged. The frontend host/component
suites and production Docker build pass.

The user confirmed the existing root URI is SPA and completed registration of the
separate Web callback `http://localhost:5173/api/auth/entra/callback/workbench`.
The identity service now uses that exact callback. Its synthetic OIDC test passes
with the new URL; a live gateway preflight returns S256 PKCE, service-owned state
and an HttpOnly cookie. The user completed Microsoft sign-in, and the private
session status returned `authenticated:true`, verifying real confidential code
redemption. The gateway now selects `service` / `backend`. Signed-in acceptance
verified the application, PostgreSQL reviewer/superadmin roles, unchanged canonical
session across reload, 30-minute idle / 10-hour absolute limits, the RBAC dashboard
and live directory retrieval through the shared service. No access/refresh tokens
appear in browser session JSON. The existing SPA registration remains for rollback.
Webhook subscription activation separately awaits a public HTTPS delivery URL.

Before frontend replacement, gateway readiness was already degraded because the
Workflow/Case platform upstreams were unreachable. Gateway health and Cases/Admin
static manifests passed. Those independently owned services were not started or
replaced; their business-flow acceptance remains pending their availability.
The Admin MFE's obsolete manual-import notice was replaced with guidance to monitor
the latest successful import/attempt. Its 23 tests, build and artifact integrity
checks pass, and only that MFE was replaced for this wording change.

The directory schema was backed up before its additive migration and separate
restricted writer provisioning. Seven tables and the local freshness=false policy
are retained. Local service configuration selects five-minute delta reconciliation;
webhooks are off until a reachable public HTTPS endpoint is supplied. Private
configuration, credentials, backups and rollback manifests remain ignored.

The first live publication completed on 2026-11-02 at 12:56:28 SGT. Both delta
checkpoints were stored. Existing roles, assignments, local groups/memberships,
suspensions and freshness policy matched their pre-release preservation checks;
new users received reviewer defaults. The dedicated RBAC LISTEN connection remains
active. The directory now contains 5,000 stored users, 1,917 stored Entra groups,
one local group, 34,639 Entra memberships, five local memberships and 5,001 role
assignments. Stored identity counts include retained soft-deleted records.
A subsequent queued incremental run also succeeded, advancing directory version
to 3 and processing the queued generation with zero changed users/groups or
membership refreshes. This confirms the saved checkpoints support subsequent
incremental reads without a repeated full import.


## PIF TR/EAM portal authentication through Gateway (source, 16 November 2026)

Gateway now owns the existing `/api/portal/{tr|eam}/auth/login`, `auth/logout`,
`auth/switch`, `/session` and fixed `/api/auth/entra/callback/pif-tr|pif-eam` browser
contract. The shared identity service still owns OAuth and its per-app encrypted
sessions. Gateway independently checks signature, fixed issuer/JWKS, audience,
tenant, token version, UUID user identity, delegated `scp` and expiry, using the
ported portal verifier. Workbench's TokenVerifier has different global scope,
allowed-client and development-role policy and remains unchanged.

`ENTRA_PIF_TR`, `ENTRA_PIF_EAM` and `ENTRA_WORKBENCH` remain separate. Only the exact
app cookie reaches its private identity endpoint; access tokens remain inside
Gateway/shared Entra. Portal guests never resolve Workbench RBAC or create
Workbench sessions. Portal cookies do not authorize Workbench routes; the
Workbench cookie does not authorize either portal. Portal routes have their own
exact configured origin and CSRF checks; their origins do not become allowed
Workbench origins. Host and forwarded Host/Proto never select an origin or app.
Ambiguous encoded/traversal portal paths are rejected before the Workbench filter
exemption. Callback parameters and redirect destinations retain the original limits.

Portal business requests use `PIF_SERVICE_URL` and feature protocol v2:
`X-Workbench-Feature-Authorization: Bearer <ES256 assertion>`, with audience
`pif-service`, subject/kid `gateway`, issuer `workbench-feature:gateway`, a 60-second
lifetime and exact method/path/raw-query binding. The signed actor adds
`application=pif-tr|pif-eam` to provider, oid, name, empty roles and claims.tid.
PIF accepts only Gateway-signed assertions whose application matches the path;
legacy key/identity headers are rejected even alongside a valid assertion. Only
this verified signed identity can populate the portal identity request attribute.
Browser cookies, Entra access tokens, CSRF and browser-supplied authority are never
forwarded. PortalAuthentication still requires its configured tenant and current
explicit tenant/object-ID mappings. The anonymous-cookie optimization is unchanged.

Legacy `/api/pif-test`, `/api/pif-batch-test` and other non-portal PIF routes remain
on `PIF_SERVICE_KEY_FILE` / `FEATURE_SERVICE_KEY_FILE` and unsigned identity for
compatibility. Their separate trust review/migration remains follow-up work; these
credentials no longer grant portal authority.

The `/session` split preserves browser JSON: PIF returns authenticated, authorized,
name, scope, portal and workflowCommandsEnabled; Gateway adds csrf and binding
from its independently validated shared-Entra session. The `_RECENT` cookie is
still an app-specific HttpOnly absolute-deadline presentation marker, never an
identity credential. Initial/idle/absolute-expiry codes, server-selected prompts,
portal-only switch, and logout after idle expiry retain their existing behavior.
Workflow submit/return integration remains disabled and unimplemented.

### Gateway configuration

These are server environment keys, read through Env; they are not browser inputs.
`ENTRA_SERVICE_APP_ID` still selects Workbench only (normally `workbench`).

| Key | Value or purpose |
| --- | --- |
| `PIF_PORTAL_ENABLED` | `true` to enable the two portal apps; defaults false |
| `PIF_TR_ORIGIN` | Exact browser origin; default `http://localhost:5193` |
| `PIF_EAM_ORIGIN` | Exact browser origin; default `http://localhost:5192` |
| `PIF_TR_TENANT_ID`, `PIF_EAM_TENANT_ID` | Required tenant UUID per app |
| `PIF_TR_API_AUDIENCE`, `PIF_EAM_API_AUDIENCE` | Required v2 audience, also accepted for explicit v1 |
| `PIF_TR_API_TOKEN_VERSIONS`, `PIF_EAM_API_TOKEN_VERSIONS` | Comma-separated `2.0` by default; select `1.0,2.0` only for a registration issuing v1 |
| `PIF_TR_API_V1_AUDIENCE`, `PIF_EAM_API_V1_AUDIENCE` | Required exact v1 audience when enabling `1.0` |
| `ENTRA_SERVICE_URL`, `ENTRA_SERVICE_KEY_FILE` | Reuse Gateway's existing private Entra endpoint and caller credential |
| `ENTRA_SERVICE_ALLOW_HTTP` | Existing explicit private-development HTTP opt-in; HTTPS required otherwise |
| `PIF_SERVICE_URL` | PIF base URL reachable **from the Gateway pod**, with no API suffix |
| `PIF_SERVICE_KEY_FILE` | Legacy non-portal PIF routes only; matches PIF `FEATURE_SERVICE_KEY_FILE` |
| `FEATURE_SERVICE_ID` | Gateway only: existing `gateway`; unused by the PIF portal receiver |
| `FEATURE_SIGNING_KEY_FILE` | Gateway only: existing private P-256 key; PIF portal receiver needs no signing key |
| `FEATURE_TRUST_FILE` | Gateway: shared six-entry registry; PIF portal receiver: pinned Gateway public entry |

PIF retains only `pif.portal.enabled`, `pif.portal.apps[0].portal=tr`, its `.tenant`,
`pif.portal.apps[1].portal=eam`, its `.tenant`, plus existing
`pif.portal.workflow-commands-enabled=false`. Indexed Spring environment names
are `PIF_PORTAL_APPS_0_PORTAL`, `PIF_PORTAL_APPS_0_TENANT`,
`PIF_PORTAL_APPS_1_PORTAL`, `PIF_PORTAL_APPS_1_TENANT`; relaxed binding also accepts
the existing private property overlay. Remove PIF portal entra-url,
allow-private-http, application/origin/audience/token-version/key-file settings and
its shared-Entra caller-key mount. PIF no longer handles browser auth or validates
Microsoft tokens. It uses Nimbus 10.9.1 (matching Gateway) solely for feature-v2
assertions; dependency inspection confirmed no existing JWT dependency covered it.
Retain its legacy key only for non-portal routes.

### Ordered release checklist (not executed by this source change)

- [ ] Shared Entra registry: change **both** `pif-tr` and `pif-eam` entries'
  `gatewayKeyFile` to the **same existing caller-key file used by `workbench`**.
  Its contents must match Gateway's mounted `ENTRA_SERVICE_KEY_FILE`; do not rotate,
  print or copy the key into code/browser configuration. The registry currently
  selects one caller key per app, so this replaces the old PIF caller. Keep app IDs,
  browser origins, Web callback URIs, audience/token registration and existing
  `absoluteHours=10` / `idleMinutes=30` unchanged. Old PIF login must be quiesced
  during cutover; retaining the old registry/key and images supports coordinated rollback.
- [ ] Release/configure Gateway next: supply all portal identity keys above and
  PIF URL and feature signing/trust mounts while retaining existing Workbench JWT/TLS/RBAC/session,
  private overlays, bridge and Secrets. Current kind Gateway needs these new
  environment values; source alone does not update its Deployment or ConfigMap.
  `pif-portals-backend:8083` is a Docker-network alias, not automatically reachable
  or resolvable from kind. Provision and verify a protected Gateway-pod-to-PIF
  route before selecting `PIF_SERVICE_URL`; no new live route was created here.
- [ ] Before Gateway/PIF replacement, provision the signed-channel objects below.
  Release PIF with its existing migrations/configuration guards and reduced portal
  tenant settings. Verify missing/forged assertion and every legacy portal key/
  identity request are rejected, while mappings are rechecked on valid assertions.
  Do not enable Workflow commands or workers.
- [ ] Release portal Nginx images last: frontend worker uses `http://backend:4000`
  on `workbench_appshell_default`, the existing TLS-verifying
  `workflow_jwt_local_proxy-gateway-1` bridge to kind NodePort 30400 / workbench-api.
  Both portal containers must join that existing network and retain their current
  private overlays/CSP. Route portal API and fixed PIF callbacks through Gateway.
  Do not point them directly at PIF. Never depend on rewritten Host for origins.
- [ ] Check deployed TR/EAM first/idle/absolute-expiry/switch/logout and signed-in
  read/edit/preview/accept journeys, plus unchanged Workbench login and isolation.
  Microsoft Web app registrations and real signed-in acceptance remain operator
  work. Roll back registry, Gateway/PIF/images and portal routing together; old
  PIF migration bundles must never run against the repaired V1-V12 history.

Validation uses `PortalGatewayHttpTest`: real HTTP through Gateway's filter/MVC,
private Entra/JWKS and PIF stubs, with synthetic signed tokens only. No live UI,
Microsoft account, shared Entra registry, container image or deployment was changed.


Portal identity requests without the exact app session cookie return the existing
anonymous 401 code locally, without reading the private caller key or calling
shared Entra. Login, switch and callback exchanges retain their existing behavior.
Follow-up: Gateway's per-IP rate-limit bucket is shared by all portal users behind
Nginx; its rate limiting and bucket partitioning are unchanged by this fix.


### Portal feature-v2 trust provisioning (source only; no live files changed)

PIF is a receive-only verifier. Its only portal trust setting is
`FEATURE_TRUST_FILE`, pointing at a public JSON object with the `gateway` public
P-256 JWK, e.g. `{ "gateway": <existing Gateway public JWK> }`. It rejects private
Gateway material and pins JWT kid `gateway`; no token-supplied key/URL is used.
Only that entry is loaded; unrelated peers are neither trusted nor configuration
or rotation dependencies. No PIF signing Secret, private key,
`FEATURE_SIGNING_KEY_FILE` or `FEATURE_SERVICE_ID` is required by the receiver.

Gateway and the other feature peers require exactly `gateway`, `client360`,
`mastersearch`, `inhousesystems`, `export`, and `pif-service` in the shared
`workbench-feature-trust` registry. See `feature-service-authentication.md` for
the release sequence and provisioning of PIF's outbound signing key.

- [ ] Gateway: retain `workbench-api-feature-signing`,
  `FEATURE_SERVICE_ID=gateway`, and its existing
  `FEATURE_SIGNING_KEY_FILE=/run/secrets/feature-signing.jwk`. Mount the six-entry
  `workbench-feature-trust` public ConfigMap read-only at
  `/etc/workbench/feature-trust.json`, selected by `FEATURE_TRUST_FILE`.
  Preserve existing peer keys when adding PIF's public entry.
- [ ] PIF: provision public ConfigMap `pif-portal-gateway-trust`, containing
  `trust.json` with only the existing `gateway` public JWK. Mount it read-only at
  `/etc/workbench/portal-gateway-trust.json` and set
  `FEATURE_TRUST_FILE=/etc/workbench/portal-gateway-trust.json`. The PIF signing
  Secret is mounted for the outbound Client 360 call when enabled.
- [ ] Keep PIF enabled/tenant/business settings and legacy `FEATURE_SERVICE_KEY_FILE`
  for non-portal APIs only. Legacy material never authenticates a portal route,
  including encoded/matrix/normalized portal spellings. Only Gateway's verified
  public key can validate portal assertions. No peer rotation changes PIF trust;
  only a Gateway signing-key rotation requires its pinned public entry to change.
- [ ] Verify unchanged method/path/raw-query/application/time checks: Gateway signs
  only GET/HEAD/POST/PUT under fixed TR/EAM portal prefixes with matching app;
  PIF admits only gateway issuer/subject/kid, audience pif-service, type
  workbench-feature+jwt and ES256. The portal receiver has no key fallback. PIF's only
  outbound feature permission is the Client360 contact lookup (see feature-service-authentication.md).
- [ ] Retain compatible images and registry versions for coordinated rollback.

This reuses the established v2 protocol, including its five-second future-time
allowance and no distributed replay cache. A captured assertion can be replayed
for the same method/path/query within its short lifetime; protect it in transit
with TLS or the approved private transport. No new token URL/key discovery or
Microsoft token forwarding is introduced. The browser session contract and Nginx
upstream (`http://backend:4000` on the existing bridge network) are unchanged.

Receive-only review follow-ups: body binding/replay protections and Nginx cookie
filtering remain separately recorded work; neither is changed by loading only
Gateway's public key or the ambiguous-path filter regression fix.
