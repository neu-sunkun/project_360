# Shared Entra service

Independent Java 21 / Spring Boot 4.1.2 service for confidential Entra login,
encrypted Redis sessions, read-only Graph access and transactional synchronization
into the existing `entra_access.rbac` directory tables. Other applications can
register their own ID, origin, API scope, private channel and confidential client.
Workbench remains responsible for local RBAC, roles, denials and business authorization.

## Login and the Web redirect URI
The public application address remains unchanged. Register its separate backend
callback under **Web**: `http://localhost:5173/api/auth/entra/callback/workbench`
locally, or `<deployed-origin>/api/auth/entra/callback/<application-id>` for another
registration. Leave the existing root SPA redirect in place for rollback. The
gateway forwards the callback to this service. Code redemption, nonce/PKCE checks, original
Entra access tokens, refresh tokens and renewal stay server-side. The frontend
does not receive access/refresh tokens. Microsoft sign-in still uses browser redirects.
When Entra refuses a renewal with any OAuth error, the session ends and `/internal/session` answers
401 `SIGN_IN_REQUIRED`, so the Workbench offers sign-in again. Only a transport failure or an
unreadable token reply (`invalid_token_response`) and other exceptions answer 503
`TOKEN_RENEWAL_UNAVAILABLE`. Every renewal failure is logged with its error code and Entra's
description (the AADSTS code and trace IDs, never a token).

**The backend callback must be registered under Web for confidential sign-in.**
An existing SPA-only redirect cannot support this flow. Do not
spoof an Origin header, downgrade to a public-client redemption or change the
current registration implicitly. Verify the Web platform before activation; keep
the current sign-in mode available for the coordinated cutover/rollback. Each
application registry entry defines one exact public origin; configure each deployed
application/origin explicitly, including any separately served LAN environment.

`GET /api/auth/config` in Workbench selects `msal` or `backend`. In backend mode,
the gateway sends only its application's HttpOnly cookie to the private identity
service, independently validates the original Entra token, applies the existing
RBAC resolver/cache and binds the login to one canonical Workbench session UUID.
Reloads retain it; expiry/revocation cannot create a replacement under the same
identity login. Unsafe browser methods require exact allowed Origin plus a
session-bound CSRF header. Workflow/Case forwarding retains the delegated token;
machine credentials never become user credentials.

Every protected Workbench request makes a private identity-service call. Existing
session/revocation checks remain live. Identity service outages produce an explicit
unavailable response; there is no fallback to browser roles, stale authorization
or anonymous access. Tokens in Redis are AES-256-GCM encrypted, including saved
OAuth authorization requests, and application cookies are isolated by registration
ID. All replicas need the same persistent encryption key. Client secrets and private
channel keys are mounted files, not image/build arguments. Production requires
HTTPS, secure cookies and protected Redis/network access. Local loopback HTTP is
explicitly scoped development configuration.

## Directory worker

The worker uses `/users/delta` and `/groups/delta`, following every page before
publication. The group delta query explicitly selects `members` to track membership
changes ([Microsoft contract](https://learn.microsoft.com/en-us/graph/delta-query-groups)).
Group membership changes cause a complete direct-user membership
read for the affected Entra group, avoiding partial membership replacement and
ordering assumptions. Only direct user membership is used; nested groups are
shown in directory browsing but never silently flattened into RBAC.

The initial/recovery baseline reconciles existing identities by Entra Object ID;
stored internal UUIDs and published workflow references are retained. Explicit
deletions disable/soft-delete users or groups. An ordinary delta's missing record
is never a deletion. A baseline removing more than 20% of existing users/groups
requires review (`ENTRA_ALLOW_LARGE_BASELINE_REMOVAL=true` only for an explicitly
reviewed recovery). Empty initial user snapshots are rejected. Unreadable status,
partial pages, changed member counts or unresolved user references prevent publication.

Publication uses the directory advisory lock shared with the old importer and
the existing tenant policy transaction lock used by the RBAC UI. It preserves
local groups/memberships, suspensions, direct denials, local roles and assignments,
and an administrator's inactive group/role flags. Default reviewer decisions are
inserted only for newly imported users; later grant removals and explicit reviewer
denials remain. Reviewer deactivation
does not reactivate it or prevent account offboarding. The sync login cannot
modify local memberships/groups, suspensions, roles, administrative grants,
tenant activation or freshness policy. Its only role-assignment helper is the
fixed default-reviewer function.

`sync_state` holds both opaque delta checkpoints, pending/processed work
generations, backoff, subscription metadata and existing publication status.
Changes and checkpoints commit together. Failed attempts are recorded separately
without advancing the last successful publication. A notification arriving during
a run retains its unprocessed generation. Pending work survives process restarts;
replicas serialize through PostgreSQL rather than an in-memory queue. No new RBAC
tables are introduced. Checkpoints/subscription data are excluded from the audit
payload and the Workbench dashboard response.

By default, delta reconciliation runs every **300 seconds**, with a 30-second
worker wakeup and bounded exponential retry (30 seconds to one hour). With a public
HTTPS webhook, configure `ENTRA_WEBHOOK_ENABLED=true`, `ENTRA_WEBHOOK_URL` and an
hourly reconciliation interval (`ENTRA_SYNC_INTERVAL_SECONDS=3600`). Validation
echoes Microsoft's challenge as plain text. Every notification's tenant,
subscription ID and secret clientState are validated, and pending work is
committed before returning 202. Two tenant-wide user/group subscriptions use
`updated,deleted`, covering creation and soft deletion as well. Subscriptions are
checked hourly and renewed before expiration; failure leaves reconciliation active.
Graph/credential errors are sanitized in status/logs. Configure platform alerts on
FAILED state, subscription error, worker unavailability and last-success age.

Directory publication uses the existing PostgreSQL notification triggers to clear
Workbench's five-minute role caches. Existing API/session/current-owner/approval
rules remain enforced by their owning services. It never rewrites published
workflows or approval snapshots. Local `enforce_directory_freshness=false` remains
unchanged. Enabling a production freshness access block is a separate policy action.

## Directory lookup for platform services

`POST /internal/directory/users/lookup` lets pif-service check whether an email
belongs to a synchronized directory user. It reads `rbac.users` for the configured
tenant (`ENTRA_GRAPH_TENANT_ID`) only and never writes.

- **Authorisation:** the gateway-issued platform service JWT in
  `X-Service-Authorization: Bearer <token>`, audience `entra`, scope
  `directory.lookup.service`, subject and `workload` matching
  `serviceAuth.directoryLookup` in `deployment/dev.yaml`. The gateway grant is
  `serviceAuth.clients` → `pif-service` → `entra: [directory.lookup.service]` in
  `workbench_gateway_api`. This exact path is the only `/internal/**` route outside
  the gateway channel key; that key does not authorise it. Missing or invalid
  tokens get 401 `SERVICE_CREDENTIAL_REQUIRED`; unconfigured or incomplete
  settings, or an unreachable gateway JWKS, get 503. Login and sync are unaffected.
- **Request:** `{"email":"jesssia@uobkh.com"}`. The email goes in the body so it stays
  out of access logs. It matches `mail` or `user_principal_name`, ignoring letter
  case. Anything that is not a single `local@domain` of at most 320 characters gets
  400 `INVALID_EMAIL`.
- **Response** (`Cache-Control: no-store`):
  `{"found":false}`, or `{"found":true,"entraObjectId","name","email","userPrincipalName","status"[,"reason"]}`.
  `email` is the directory `mail` value and may differ from the sign-in name.

| `status` | When | `reason` |
|---|---|---|
| `ACTIVE` | enabled, not suspended, not removed | absent |
| `SUSPENDED` | suspended in Workbench Access Rights | the administrator's suspension reason |
| `DISABLED` | Entra reports the account disabled, or has not reported it enabled | `Account is disabled in Entra` / `Account is not reported as enabled in Entra` |
| `DELETED` | removed from the Entra directory | `Account was removed from the Entra directory` |

When several apply, the most serious wins (`DELETED`, then `DISABLED`, then
`SUSPENDED`). A live account is preferred over a removed one with the same email.
Two live accounts matching one email get 409 `AMBIGUOUS_EMAIL` rather than a guess.
The TR/dealer code is not in this database; pif-service gets it from
mastersearch's `/internal/pif/dealers?email=`.

## Local setup and release

1. Run tests against disposable PostgreSQL/Redis fixtures. Retain a private backup
   of `entra_access` before applying owner migrations.
2. Run `scripts/configure-local.ps1 -BackendRepository <existing-backend-checkout>`
   in PowerShell 7. It reuses the configured confidential application's credential
   only when its client ID matches the current backend. It creates ignored local
   service files and an ignored backend sidecar without printing credentials or
   rotating any existing credential. It leaves `ENTRA_AUTH_MODE=bearer`.
3. Provision login `workbench_entra_sync` with the private generated password.
   Apply `database/000_access_cache.sql`, `001_directory_sync.sql`, then
   `002_sync_privileges.sql` as owner. Prerequisites are the seven-table schema and
   freshness migration already used by Workbench. The bundled cache migration
   installs or refreshes cache notifications without changing authorization policy.
   Never reuse the API manager
   credential for directory writes. No runtime DDL is performed.
4. From this folder: `docker compose build` then `docker compose up -d --wait`.
   Only this new service joins the existing external application network; no
   database, Redis, broker, notification, export or domain service is replaced.
5. Add the backend's `compose/compose.entra-service.yml` to **all current API
   overlays**, supplying `ENTRA_SERVICE_KEY_FILE_HOST` with the generated key path.
   Deploy the new API and frontend shell while bearer/MSAL remains selected.
6. Verify `/health`, service `/ready`, the first committed directory refresh,
   preserved local policy and the shell's existing flows. A service login preflight
   can use `/api/auth/entra/login?returnTo=%2Fapi%2Fauth%2Fentra%2Fstatus` while
   MSAL remains selected; success returns `authenticated:true` without exposing tokens.
7. After the backend callback is verified under Web and signed-in acceptance is
   ready, set `ENTRA_AUTH_MODE=service` in the backend sidecar and recreate only
   that API with its exact existing overlays. Reload the frontend. Check login,
   expiry/revocation/logout, roles, groups, directory reads, Cases, approvals and
   streaming. Retain prior images and an exact copy of the old registration.

`/health` is liveness. `/ready` checks Redis plus the sync schema when enabled;
it does not pretend Graph credentials are verified. The service is private on
port 8095. Access the protected sync status through the gateway's superadmin
`GET /api/entra/groups/sync-status` and request work with
`POST /api/entra/groups/sync` after activation. The read-only directory paths and
response shape remain compatible. Local webhook delivery requires a genuinely
public HTTPS endpoint; a localhost/LAN certificate alone is insufficient.

## Deployment

`deployment/chart` supplies a separate service/deployment with shared encrypted
Redis sessions, two replicas, private credential mounts and readiness checks.
The EKS development descriptor is enabled. The pipeline derives the tenant/client
IDs, API scope, HTTPS public origin and session timeouts from the existing
`workbench-api` Deployment, and the RDS endpoint from `rds-admin`. Helm creates
ordinary configuration and the application registry as ConfigMaps, uses secure
browser cookies, and references the existing `workbench-api-redis/REDIS_PASSWORD`
for database 2 of `workbench-redis`. No local hostname or password is baked in.

The pipeline first reuses an existing Entra client Secret referenced by the running
gateway through `secretKeyRef`, `envFrom.secretRef`, or a mounted credential file.
It mounts that same Secret/key directly; no duplicate credential or local seed is
required. Known tenant/client metadata must match the Workbench registration.
For an existing Secret not referenced by the gateway, the optional pipeline
variables `ENTRA_OAUTH_SECRET_NAME` and `ENTRA_OAUTH_SECRET_KEY` supply only its
name/key, never its value. The runner must be allowed to read that Secret.

Only if no server-side Entra credential exists in EKS, use this fallback from the
sharedservices repository root with access to `360-dev-eks`:

```powershell
pwsh -NoProfile -File services/entra_service/scripts/prepare-eks-secrets.ps1 -Apply
```

This reuses the existing ignored local OAuth credential and verifies the app identifiers. Without
`-Apply` it prepares an ignored private upload file only. No secret values enter
Git, build arguments or logs. Existing cloud OAuth credentials are validated and
never overwritten. A different cloud credential requires an explicit rotation.

The pipeline retains the gateway, encryption and webhook keys in `shared-entra-credentials`.
Provision the IAM login and restricted sync role using the [database guide](../../database/README.md).
The `shared-entra-migrate` hook uses the IAM login to apply the cache, directory and privilege scripts
to the existing seven-table RBAC schema. It checks the active tenant and verifies the NOLOGIN role
before applying changes. The runtime pool selects the prefixed `workbench_entra_sync` role.
Back up the database before the first migration.

The Job reads the migration files before making changes. Its read-only
preflight checks the exact seven tables, required column types, conflict indexes,
audit identity sequence, core functions/triggers and owner permissions together.
After migration it verifies all eight function signatures and all 22 required
triggers, including the six cache notification triggers.

| Functions | Deployment responsibility |
| --- | --- |
| `notify_access_change()` | Bundled in `000_access_cache.sql` |
| `audit_change()`, `ensure_default_reviewers(uuid,uuid)`, `protect_local_from_sync()` | Bundled in `001_directory_sync.sql` |
| `protect_directory_identity()`, `touch_updated_at()`, `reject_audit_mutation()`, `resolve_user_access(uuid,uuid)` | Existing seven-table RBAC prerequisites; checked together before changes |

The Job preserves the existing role resolver and freshness policy. It does not
rebuild an incomplete base schema or silently replace existing authorization
rules. Trigger functions need no direct execution grant to the sync login; only
`ensure_default_reviewers` is called directly. The audit sequence grant uses the
column's actual sequence, including after a rename/restore.

Register `<existing-public-origin>/api/auth/entra/callback/workbench` under **Web**
on the existing Entra app; retain its SPA root. That external registration cannot
be inferred or changed by this read-only Graph credential.

Release order: make an existing OAuth Secret available (seed only if absent), deploy sharedservices, deploy the updated appshell if
not already present, then deploy the Workbench backend. The sharedservices pipeline
queues a new sync and verifies successful publication. The backend pipeline checks
the private channel, recent successful sync and a backend-capable shell before
replacement. Its EKS values select backend login and explicitly allow private
HTTP only in namespace `dev`, matching the current development transport. Production
needs a trusted TLS/mesh endpoint; this chart does not provision one automatically.
Five-minute reconciliation is active; webhooks remain disabled.

Workbench's `entraService` values are enabled, with the preflight above enforcing
release order. The frontend
reads authentication mode from the API, so its published URL stays the same and
no client secret is ever built into a frontend image. Do not remove the old SPA
registration until the new flow and rollback plan have been verified.

Rollback authentication by restoring bearer mode/API/frontend images and the
corresponding registration platform. Stopping this service pauses sync; committed
directory data and local policy remain. Do not reverse directory changes by
blindly restoring the entire backup over newer administrative edits. Encryption
and channel keys must persist across restarts; credential rotation is an explicit
operator action and may require a coordinated service restart/new sign-in.

## Tests

`mvn test` runs unit checks. Set `JAVA_TEST_DATABASE_URL` and `JAVA_TEST_REDIS_URL`
for disposable fixture checks; no live directory is used. They cover real OIDC
PKCE/nonce/JWT validation against a synthetic provider, backend refresh and cookie
rotation/logout, encryption/tampering, redirect confinement, webhook validation
and renewal, atomic delta publication/checkpoints, local overrides, soft deletion,
least-privilege rejection and durable failure/backoff. The synthetic RBAC schema
under test resources is a self-contained fixture snapshot, never a sibling build
dependency. Workbench additionally tests CSRF/origin enforcement, server token
injection, canonical sessions and protection against revoked-session recreation.

An optional `DirectoryCloneTest` accepts `JAVA_TEST_CLONED_DATABASE_URL` only for
databases named `entra_local_clone_*`. Use a disposable restored backup, never the
application database. This validates full-volume publication with the restricted
writer; fixture data and credentials are not written to test output.

`deployment/test-eks.sh` validates Helm/configuration discovery, stable-key
bootstrap and publication gates without a cluster. The backend's
`deployment/test/shared-entra.sh` tests its matching cutover/rollback preflight.
`DatabaseBootstrapTest` uses `JAVA_TEST_BOOTSTRAP_DATABASE_URL`.
`PrefixedDatabaseBootstrapTest` uses `JAVA_TEST_PREFIXED_BOOTSTRAP_DATABASE_URL`.
Give these tests distinct, clean disposable PostgreSQL instances and keep them
separate from `JAVA_TEST_DATABASE_URL`. Both create and drop `entra_access`, and
PostgreSQL roles are shared across all databases in an instance. Use password
authentication so the tests can verify that invalid retained passwords are
rejected. The contract and directory lookup tests use the unprefixed bootstrap
instance and create and drop their own databases.
`ServiceTokenVerifierTest` and `DirectoryLookupRouteTest` need no database.

The build pipeline runs `deployment/test-bootstrap-image.sh IMAGE` before pushing
each new Entra image. It uses disposable PostgreSQL, a non-superuser owner and
synthetic credentials to exercise the packaged entry point and migrations, first
install/retry, hardened CONNECT/function permissions, renamed audit sequence and
real directory writes/default reviewer grants. The application image is unchanged;
a temporary, never-pushed fixture layer supplies only public synthetic credential
files. No cloud database, Redis or Entra connection is used by this build gate.
The optional second argument selects a PostgreSQL image (default `postgres:15`);
the same check has also been verified with `postgres:16-alpine`.

## Database Job diagnostics

If Helm reports that `shared-entra-database` failed, read:

```bash
kubectl -n dev logs job/shared-entra-database -c bootstrap
```

The Job reports `step`, a static diagnostic `code`, and PostgreSQL `sqlstate`
where available. Schema checks also report the visible table count. A
`RBAC_CONTRACT_INCOMPLETE` result lists all detected missing/incompatible known
identifiers or owner capabilities in `issues=[...]`, rather than failing on the
first missing function. Passwords,
connection strings, raw SQL, database error messages and file contents are omitted.
For example, `APPLY_DIRECTORY_MIGRATION` with `DATABASE_PERMISSION_DENIED` /
`42501` points to owner privileges; `AUTHENTICATE_EXISTING_SYNC_LOGIN` with
`28P01` points to the retained sync credential. Neither is evidence of a bad
Entra OAuth secret. A failed migration is rolled back before releasing its
lock so cleanup cannot hide the original error with `25P02`.

The older generic bootstrap message contains no root-cause information. Deploy
the updated sharedservices image to obtain these diagnostics before changing
database credentials or permissions.
