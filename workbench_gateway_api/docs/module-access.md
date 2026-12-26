# Workbench module access

Administration → Access Rights → Module Access maintains the roles that can open
modules in the Workbench catalogue. The browser uses the Admin MFE's existing
scoped API client; authentication, current RBAC authority and all mutations stay
in the Java backend. Existing feature APIs continue enforcing their own business
and operation permissions.

```mermaid
flowchart LR
  UI[Access Rights MFE] --> API[ModuleAccessController]
  API --> Service[ModuleAccessService]
  Service --> RBAC[Serialized RBAC transaction]
  RBAC --> DB[(entra_access.rbac.sync_state)]
  DB --> Notify[Commit notification / cache invalidation]
  JSON[modules.json or configured registry mount] --> Registry[ModuleRegistry]
  DB --> Registry
  Registry --> Navigation[/api/modules]
  Navigation --> Shell[Sidebar and module routes]
```

## Persistence and authority

- `modules.json`/`MODULES_CONFIG_PATH` remains the catalogue of module keys, labels,
  URLs, groups, order and default roles. The UI cannot alter routing or URLs and
  never rewrites an image, a source file or a mounted LAN registry.
- One additional JSONB column, `rbac.sync_state.module_access_rules`, stores
  tenant-specific overrides. The database still contains seven RBAC tables.
  Entra refreshes update explicitly owned columns and cannot replace this policy.
- Superadmins edit; admins inspect. Authority is resolved directly from the
  database inside the existing tenant policy lock, rather than trusting cached
  session roles. Access Rights always retains admin/superadmin access.
- A rule selects tenant role codes, `['*']` for every authenticated user, or `[]`
  for no module access. Newly selected roles must be active. Existing inactive
  selections remain visible and can be removed. Role assignments determine which
  users actually hold those roles.
- Reset removes the override so future JSON default changes are inherited.
  A per-module revision also incorporates current defaults to reject stale edits.
- Mandatory Audit Notes, verified actor/request attribution, existing audit
  triggers and policy version increments apply to every save.

## Read behaviour

`ModuleRegistry.load(user)` combines the authoritative catalogue with that user's
tenant overrides. Navigation and existing module-aware UAM/workflow-notification
checks use the same view; metadata-only notification link validation uses the base
catalogue. The dedicated RBAC listener invalidates policy caches after committed
changes across API processes. The cache retains its existing five-minute maximum
and direct-read fallback when the listener is unavailable. A missing migration or
database failure never silently discards overrides.

The shell reloads its one shared navigation list after a successful policy PATCH,
when the window gains focus or becomes visible, and on explicit Retry after a
failed read. No new polling timer or MFE-to-host context dependency is introduced.
Other open windows refresh their navigation on focus/reload.

## Deployment

Release the backend first, then `mfe-admin` and the frontend shell. Existing
authentication/Entra/Redis/feature-service configuration remains applicable.

The EKS chart's `moduleAccess.migrate=true` adds the `workbench-module-access`
pre-install/pre-upgrade Job. It runs this same backend image with
`--migrate-module-access`; only that Job mounts the existing `rds-admin` Secret.
It applies the module access, workflow task role and request type access SQL.
The serving API receives its existing restricted manager login, with only the
additional UPDATE grant on the new column. No database/login/password is created
or rotated. The Job requires the existing seven-table schema and enabled audit
and cache notification triggers. Failure stops the release before replacement.

For local or non-Helm deployments, the database owner must first apply
`rbac-module-access.sql`, `rbac-workflow-task-role.sql` and
`rbac-request-type-access.sql` from `src/main/resources/sql/` to `entra_access`, in
that order. They are idempotent and start with empty overrides, preserving every current default. Never run the
serving API with owner credentials. Keep normal backup/release procedures.

Rollback to the previous API/MFE ignores the additive column; retain it for the
next rollout. Do not remove audit history or local policy as part of rollback.

## Checks

### Local release verified on 23 November 2026

Applied the owner migration to `entra_access` on the primary local `search-db`
(port 5435), then replaced only the active Compose API, frontend shell and Admin
MFE. The API retains its existing saved overlays, environment and mounts. Database
backup and rollback image tags are retained under the ignored local release
directory and Docker image store. No module-role override was created during
verification; the seven-table model and existing default access remain intact.

All three selected containers are healthy. API/shell health and existing deep
links pass; the new authenticated endpoint returns 401 without a session. The
served Admin manifest references `mount.BQeXQBaF.js`; its SHA-384 matches, and the
bundle contains the new tab and endpoint. The existing five unavailable upstreams
in `/ready` are unchanged. Other service containers were not replaced.

Authenticated visual verification was not completed: Windows denied access to
the user's existing browser, and the separate browser needed a fresh Microsoft
sign-in. Reload the existing signed-in Workbench page to load the new bundle.

`ModuleAccessPostgresTest` covers permissions, tenant isolation, cache invalidation
across API instances, unchanged registry metadata/source, role validation, no
access/reset, stale edits, migration retries, sync preservation, restricted
manager grants and audit attribution using disposable PostgreSQL.
`ModuleAccessControllerTest` checks static endpoint routing alongside generic RBAC
routes. The Admin package's `npm run test:artifact` mounts the actual built bundle
in its own DOM fixture and exercises role selection, mandatory notes, conflicts
and server capabilities. The shell's `useModules.test.tsx` verifies refresh,
cleanup, read-error recovery and protection against late responses after account
changes.
