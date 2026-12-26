# RBAC management API

2026-10-23 private case-session lookup uses the existing Workflow service key to
read an exact canonical Workbench session for its tenant-qualified owner. It
returns validity and absolute expiry only; idle expiry/logout/revocation produce
invalid. It never authenticates, saves or renews activity. Source V10 binds Case
browse projections to that session; current Case scope remains independently
enforced. No browser role/actor trust or new session authority is introduced.

## LOCAL workflow approval-group choices (2026-10-22)

Private action=groups filters configured-tenant active/non-deleted source=LOCAL
groups in SQL before search/order/paging. These groups are created/maintained in
Access Rights; memberships use existing RBAC users and grant no role by themselves.
No group/member is automatically created. General RBAC group management still
shows its Entra and local records. Approval choices require a positive member
count of enabled, non-suspended/non-deleted users, filtered before search/paging;
empty groups stay available in Access Rights for membership setup. Runtime checks eligibility, creator exclusion, maximum
100 voters and voting thresholds before creating tasks.

Direct action=group remains compatible with saved active Entra RBAC IDs. Legacy
local-* operator IDs are retained by Workflow Service; LOCAL RBAC IDs use rbac-UUID.
Never rewrite published workflow references or existing voting snapshots. Both
editor and paused-group replacement use this narrowed catalogue. No response
shape, schema/migration, credential, network or scheduler change: no platform impact.

## Access Rights page deployment (2026-10-22)

The frontend's independent mfe-admin implements /admin/access. The mounted LAN
registry previously marked access as internal, hiding that implementation. Back
up this registry and replace only access with the bundled federated entry and
admin/superadmin roles. Restart through the normal API deployment helper to load
it. Preserve every other registry entry, TLS and all private overlays.

GET /ui/admin/manifest.json and hashed mount JS use UI_ADMIN_BASE_URL with a 15s
timeout. Only If-None-Match is forwarded; user credentials are never sent to the
static service. Other files are rejected before forwarding. Data stays behind
the existing authenticated /api/rbac endpoints; no role grants or DB changes.
Local Compose uses mfe-admin:80. Dev uses the existing frontend:8080/modules/access
and adds access to MFE_KEYS, matching its frontend init-copy deployment. No new
cloud MFE service/pod, external origin, secret or background work is required.
Keep rollback images for API/admin and the exact registry backup. Signed-in UI
acceptance and actual cloud rollout are separate from static/HTTP validation.

Workflow/Cases use private POST `/api/rbac/internal/workflow` with the existing
execution-recovery gateway key. `identity` verifies a user token then reads current
access; `context` accepts only canonical tenant-bound identities from the trusted
service; `groups` supports bounded search/paging and `group` resolves enabled
members (maximum 100). All reads use the existing restricted RBAC pool/function;
no management write or directory synchronization is added. No browser headers can
grant superadmin. The user authorized only these lookup and live proxy changes.

## Local empty-table data import (2026-10-21)

After the empty bootstrap below, the user supplied `360-entra-access.sql` and
`360-workbench-2.sql` and authorized import only into tables without existing
rows. The files were treated as data sources: only validated COPY blocks were
selected; their DDL, ownership, grants and other SQL were not executed.

Imported all seven empty RBAC tables: 4,948 users, 1,911 groups, six roles,
34,551 memberships, 4,949 assignments, one sync-state row and 46,372 audit events.
Imported three Workbench favourites and 40 history rows into empty tables.
Preserved populated notifications (119), case receipts (169) and workflow-review
receipts (three), with count/content fingerprints checked under the same locks.
Skipped the absent client-receipts and inbox-outbox tables; no schema was added.
Empty dump sections for export jobs and workflow watches required no writes.

Both databases were backed up as custom-format dumps in ignored
`.local/empty-table-import-20261021/`. Each database import used one transaction,
writer-excluding locks, a fresh emptiness check, dependency ordering and retained
foreign-key/check constraints. Duplicate-generating `audit_change` triggers were
temporarily suspended only within the RBAC restore transaction and restored
before commit; append-only audit and identity guards remained enabled. Historical
audit was imported exactly, without new import-generated policy events. The audit
sequence now yields 46,436 next, above the imported maximum ID of 46,435.

Both rollback trials passed. Post-commit comparisons using temporary typed COPY
tables and EXCEPT ALL matched every imported column/row; all triggers are enabled
and constraints validated. The imported active tenant retains its supplied
freshness=false policy and original timestamps. No current directory verification
or new role grant is implied. No API, infrastructure or other service was replaced;
the prepared connection sidecar still needs an explicitly scoped API activation.

## Local empty-database bootstrap (2026-10-21)

The current localhost `search-db` now contains `entra_access`, exposed on port 5435.
It was created with owner `workbench`, UTF-8 encoding and template0. The existing
`src/test/resources/rbac-schema.sql` schema-only dump was applied with psql
`ON_ERROR_STOP=1` and a single transaction, followed by the owner-run
`src/main/resources/sql/rbac-optional-remarks.sql` and `rbac-freshness-policy.sql`.
`scripts/initialize-rbac.mjs` then provisioned the restricted manager login and
ignored `.env.rbac.local`; do not rerun the initializer or rotate that login.

At that bootstrap stage all seven tables were empty and no identities, grants or
sync timestamps were inserted. This was followed by the authorized data import
above. The schema default for new tenants remains freshness enforcement enabled;
the imported tenant preserves its supplied policy.

Verified the manager's TCP login, Asia/Singapore session timezone, zero table
counts and fail-closed unknown-identity resolution. It cannot update directory
profiles, successful-sync time or freshness policy and has no superuser,
database-creation or role-creation privilege. The running API was not restarted;
the new connection sidecar takes effect only on a later service recreation.
No existing database, application image or other service was replaced.

The Access Rights MFE uses `/api/rbac` against `entra_access.rbac`. The seven-table schema is unchanged. Role grants are maintained in RBAC; this cutover does not create or change assignments.

## Authorization

- Verified Entra identity is mandatory. Tenant/OID come from the verified token, never request body/header actor fields.
- The local user must be enabled, present and not suspended.
- Effective `superadmin` permits all RBAC maintenance. Effective `admin` maintains ordinary access only.
- Admin cannot edit administrative roles or assignments, maintain groups carrying administrative roles, or maintain users carrying administrative access (directly or through a group).
- Workbench roles come exclusively from `rbac.resolve_user_access` for the verified Entra tenant/OID, through a server-side cache with a fixed five-minute TTL and committed-change invalidation. Token roles, development defaults and stored session roles never grant application permissions. The former supervisor bootstrap is retired.
- All Workbench application access must pass tenant activity and enabled/not-deleted/not-suspended identity checks. Directory freshness is enforced only when `sync_state.enforce_directory_freshness` is true. The imported local tenant retains false from the supplied dump; sync age/status remain visible. Directory refresh remains an operator responsibility. Logout and session revocation remain available when local access is disabled.
- Changes are serialized per tenant, re-authorized in the transaction, attributed to the verified actor and audited with a mandatory Audit Note. Version checks prevent stale overwrites.
- Removal of the last currently enabled effective superadmin is rejected. Self-suspension is rejected.

## Endpoints

| Endpoint | Purpose |
|---|---|
| `GET /rbac/dashboard` | Metrics, sync health, recorded grant distribution, recent events and capabilities |
| `GET /rbac/{users,groups,roles,memberships,assignments,audit}` | Server-side search/pagination, optional group/user filter; groups support source filter |
| `POST /rbac/{groups,roles,memberships,assignments}` | Create local policy/relationships |
| `PATCH /rbac/{groups,roles,users,assignments}/{id}` | Edit local groups/roles, suspension, assignment effect/expiry |
| `DELETE /rbac/{memberships,assignments}/{id}` | Remove a local membership or role decision, preserving audit history |

Routes shown omit the shell client's `/api` prefix. Audit is read-only. Entra group/member edits are rejected server-side. Groups/roles are deactivated instead of hard-deleted. Profile and sync freshness are not editable through these endpoints.

Creation accepts `targetIds` for role assignments and `groupIds`/`userIds` for local memberships; each picker accepts up to 100 unique selections. Memberships create the selected groups × users (up to 500 relationships). Each request is one transaction with per-target authorization and per-row audit records. A duplicate or rejected target rolls back the whole request. Singular IDs remain compatible. Every mutation requires a nonblank `auditNote` of 1–500 characters. Legacy `remarks` and `reason` field names remain accepted with the same required-note validation. Existing database column names are retained; each action requires a newly entered note.

`/api/me`, `/api/auth/session`, `/api/modules` and Workbench-owned API guards use the same resolved RBAC principal. The module response loads its `personas` catalogue from active tenant RBAC roles. Bundled and mounted module registries map legacy `sup`, `ta`, `fin`, `cus`, `tr` and `pwm` restrictions to `superadmin`; wildcard modules remain available to eligible signed-in users. Access Rights retains the agreed `admin`/`superadmin` split. Live Graph browsing requires `superadmin` plus the existing optional OID allowlist.

## Configuration and privileges

Set `ENTRA_ACCESS_DATABASE_URL` for the API. Compose loads optional ignored `.env.rbac.local`. Direct Java launches must supply the environment variable explicitly. Only the entra_access pool uses `Asia/Singapore`; other existing pools retain their current timezone settings. API timestamp strings represent instants; the MFE renders them in Singapore time.

`scripts/initialize-rbac.mjs` provisions a dedicated `workbench_rbac_manager` login and generates its password into the ignored sidecar. Its database scope is restricted to entra_access: SELECT on the seven RBAC tables; local-policy DML; column-specific user suspension and policy-version updates; audit INSERT and sequence access; execution of the RBAC helper functions. It has no database/role creation privilege and cannot modify directory user profiles or successful-sync time. The user explicitly approved this account and scope on 21 October 2026. The initializer refuses an existing login or sidecar; never rotate or reprovision implicitly.

## Validation and rollout

Backend tests run with Java 21. `RbacPostgresTest` requires `JAVA_TEST_DATABASE_URL` for a disposable fixture server; it creates/drops its own synthetic database. No live directory rows are used in tests. It covers tenant isolation, CRUD, direct denials, admin restrictions, last-superadmin protection, optimistic concurrency, read-only Entra memberships, audit and freshness.

List-response regression checks also serialize each resource to JSON, including populated and empty group-type arrays. The database adapter detaches JDBC arrays before releasing connections so group responses contain JSON arrays rather than driver objects.

Run the MFE tests/build/contract checks. Build and deploy API, frontend, and mfe-admin with their existing Compose project/configuration; preserve RabbitMQ, frontend, domain services, networks and volumes. No cloud rollout or directory refresh is included. Daily Entra scheduling is still pending.

The earlier `src/main/resources/sql/rbac-optional-remarks.sql` migration is retained for schema history and fixture parity. The current API requires an Audit Note on every maintenance write, including when that earlier schema permits blank legacy values. Tests verify rejection of missing/blank notes for every mutation resource, with no policy-version or audit changes on rejected requests.

## Local directory freshness policy

The owner-run migration at `src/main/resources/sql/rbac-freshness-policy.sql` is applied. It adds a per-tenant `enforce_directory_freshness` flag, default true, and preserves all existing role/identity checks in the resolver. The local tenant's false value was restored unchanged from the supplied dump. The API account cannot change this flag. Any future policy change requires an explicitly authorized, audited owner update. Do not advance the successful-sync timestamp to bypass expiry.

## Server-side role cache

Apply `src/main/resources/sql/rbac-access-cache.sql` as the database owner before deploying the API. It installs one statement-level trigger on each of users, groups, memberships, roles, role_assignments and sync_state, plus a notification function. The seven tables, existing grants, historical data and service-account privileges are preserved. There is no runtime DDL.

Each API process keeps a bounded in-memory cache (10,000 entries) keyed by verified tenant/OID, plus a tenant role-catalogue cache. The first protected request loads eligibility and effective roles; subsequent requests reuse them for at most 300 seconds. Reads do not extend that lifetime. Identity claims, JWT verification, session ownership, session revocation and the 30-minute idle / 10-hour absolute limits remain live and separate. Redis continues to store sessions.

Committed RBAC API writes clear the local cache before returning. PostgreSQL LISTEN/NOTIFY clears caches in every API process after API writes, direct SQL, imports and TRUNCATE. Statement-level notifications coalesce within a transaction; rollbacks send none. Invalidation clears all cached users and catalogues, so the next request for each principal reads PostgreSQL. Notification delivery between processes is asynchronous; an already executing request may finish with its earlier authorization decision. A generation check prevents an in-flight read from repopulating a cache invalidated during that read. Concurrent misses for a principal share a load.

Role activation, grant/denial expiry and an enforced directory-freshness boundary shorten the cache lifetime automatically, even without a database write. Rejected identities are not cached. RBAC management reads/writes still authorize against PostgreSQL, with writes re-authorizing inside their serialized transaction. Dashboard/list queries and other application data queries are not cached by this feature.

Each process uses one dedicated database listener connection outside the request pool. Cache use starts only after the migration is detected and LISTEN is registered. A failed listener clears the cache; a stalled listener heartbeat disables cache reads after three seconds. During startup, outages or a missing migration, requests read PostgreSQL directly and fail closed if that read fails. Reconnection clears old entries before caching resumes. Restarting the API also starts with an empty cache; no stale-on-error fallback is used.

`RBAC_ROLE_CACHE_TTL_SECONDS` defaults to 300 and is bounded to 1–300 seconds. `RBAC_ROLE_CACHE_ENABLED=false` disables caching and its listener after an API restart. Compose loads these optional overrides from the ignored `.env.rbac.local`; direct Java launches can supply environment variables. No Redis configuration change is needed. The local freshness-enforcement flag remains false.

Validation: `RbacAccessCacheTest` covers fixed TTL, shorter permission deadlines, invalidation/load races, listener stalls/outages and concurrent misses. `RbacCachePostgresTest` uses two independent caches against a disposable synthetic database to verify query reduction, all six trigger sources, cross-process invalidation, rollback, scheduled expiry/activation, freshness boundaries, listener reconnect, tenant isolation and direct authorization of revoked administrators. Deploy only the API after the owner migration. To roll back, restore the retained API image; the unused notification triggers can safely remain installed.
