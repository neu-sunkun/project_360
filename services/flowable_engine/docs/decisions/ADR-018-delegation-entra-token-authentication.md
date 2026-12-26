# ADR-018: Entra token authentication for delegation

Date: 2026-10-19. Status: accepted for initial testing; supersedes ADR-017's shared-key delegation channel in DEV/EKS.

## Decision

Keep the gateway's normal authenticated session, route roles and token checks. In
DELEGATION_AUTH_MODE=entra, forward the user's existing delegated Entra access
token to Workflow Service. The service independently validates RS256 signatures
using fixed tenant-specific Microsoft public-key endpoints, expiry/not-before,
issuer, tenant, token version, API audience, delegated scope, allowed caller and
UUID user object ID. Accept the deployed registration's v1/v2 token formats.
Derive the tenant-qualified actor from validated claims and look up current roles, replacing forwarded
actor/role/key headers before controllers execute. Cover every delegation read,
mutation/export and task command. No browser header, app-only token, ID token,
legacy key or bypass user substitutes for a delegated user access token.

Workflow Service uses validated claims for the actor and Workbench RBAC for current
roles. Workbench `superadmin` grants supervisor authority.

## Consequences

No new database, migration, Entra client secret or frontend change. The existing
registration values are reused; accepted audiences/callers/scopes must stay in
sync across both backends. Nimbus JOSE validation is BOM-managed, without enabling
a global Spring Security servlet filter chain or changing unrelated APIs.
Public-key retrieval has bounded timeouts and uses the decoder's key cache.
Network policy must allow Workflow Service HTTPS to login.microsoftonline.com.

EKS recovery Secret mounts become optional and their mandatory pipeline preflight
is removed. Missing keys still cause recovery commands to fail closed. Existing
local recovery and publisher files/mounts remain. Migration Jobs and server-only
inbox publisher authentication remain unchanged. Keep Entra token validation and
Workbench RBAC active for user routes during rollback.
