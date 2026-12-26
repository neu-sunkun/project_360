# Delegation Entra authentication and recovery credentials

DEV/EKS and the local delegation overlay set DELEGATION_AUTH_MODE=entra in the
Java gateway and Workflow Service. Users sign in through Entra and use the same
access token. Workflow Service independently validates it; no workstation key file
or workflow-execution-recovery Secret is required for delegation. See ADR-018.

## Settings and authorization

Workflow Service uses DELEGATION_ENTRA_TENANT_ID, DELEGATION_ENTRA_AUDIENCE,
DELEGATION_ENTRA_V1_AUDIENCE, DELEGATION_ENTRA_SCOPE,
DELEGATION_ENTRA_ALLOWED_CLIENT_IDS and DELEGATION_ENTRA_TOKEN_VERSIONS. Values in
dev.yaml/compose.delegation.local.yml mirror the gateway's existing registration.
Both token versions 1.0 and 2.0 are supported, with the correct issuer, audience
and appid/azp caller checks. The token must represent a user with the API scope.
A token for Microsoft Graph or an ID token cannot substitute for the API token.

Personal reads and audit use the validated oid/tid identity. Workflow Service
resolves current roles through Workbench RBAC and derives supervisor privileges
from the verified `superadmin` role.
Spoofed actor/role/key headers and invalid tokens fail closed. Task decisions
retain effective-delegate, scope, date and eligibility revalidation.

Workflow Service needs HTTPS egress to login.microsoftonline.com for tenant-specific
public signing keys (3-second connect, 5-second read timeouts; decoder cache).
No client credential is used for token validation. Existing Graph app credentials
are still needed for directory eligibility; the private personal-alert publisher
channel/key remains separate. No new schema or shared Notification change.

## Recovery remains separate

The optional Secret workflow-execution-recovery, key gateway.key, still mounts
read-only at /run/secrets/execution-recovery/gateway.key when provisioned. Mode0440
and existing fsGroup are retained. Both pipeline descriptors no longer require
this Secret to install delegation. Recovery commands retain verified supervisor
and credential checks and return configuration errors if their key is missing.
Case API's separate recovery credential and publisher keys are unchanged.

To provision recovery later, Source's deployment/provision-execution-recovery-secret.ps1
still accepts an explicit -Context and defaults to the existing private local
file. It never generates/replaces a key and rejects conflicting Secret contents.
Never place keys or tokens in Git or browser configuration.

## Rollout

Build/test both backends, deploy the gateway and Workflow Service in the same
change window with matching entra mode and registration settings. Until both
are updated delegation may reject requests; there is no automatic downgrade.
Separate pre-install/pre-upgrade migration Jobs still gate serving replacement
using release images and existing database settings. Their labels must not match
Services, and need database egress and transient service-sized resource capacity.
Runtime application Flyway remains disabled. Existing migrations are unchanged.

Verify both rollout states, unauthenticated rejection and signed-in delegation
metadata/save/cancel with representative Singapore staff. Local tests/rendering
are not evidence of EKS rollout or real Entra browser acceptance.
