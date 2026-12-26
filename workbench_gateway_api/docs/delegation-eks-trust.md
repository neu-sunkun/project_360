# Delegation Entra tokens and independent recovery credentials

DEV/EKS and local integration set DELEGATION_AUTH_MODE=entra. The API retains
Entra token/session, module route and role checks, forwards the existing delegated
user access token, and never attaches X-Delegation-Key for delegation/task commands.
Workflow Service independently validates the token and derives actor/roles. Missing
tokens and bypass/non-Entra users are rejected. It accepts the current registration's
v1/v2 API tokens with configured tenant, audiences, API scope and allowed caller.
See Source docs/decisions/ADR-018-delegation-entra-token-authentication.md.

No recovery Secret or workstation key upload is needed for delegation. Deployment
descriptors no longer preflight workflow-execution-recovery; its read-only 0440
Secret mount is optional. If present it still supplies gateway.key for unchanged
supervisor recovery requests. Missing recovery keys fail recovery commands closed.
Case API's separate credential, SMTP retry and private inbox publisher keys remain.
Existing local publisher/recovery files/mounts are preserved.

Source Workflow Service requires DELEGATION_ENTRA_TENANT_ID, AUDIENCE, V1_AUDIENCE,
SCOPE, ALLOWED_CLIENT_IDS and TOKEN_VERSIONS matching this API's existing Entra
registration settings. Source DEV settings explicitly mirror the gateway's
existing development-only sup default; remove both overrides for UAT/production.
Workflow Service needs HTTPS egress to login.microsoftonline.com for public signing
keys. No additional Entra client secret is needed for token validation. Directory
eligibility still needs its existing Graph application access.

Deploy both backend images/configuration in one change window; until both use
matching authentication modes delegation may reject requests. No automatic fallback
is allowed. No frontend or schema change is needed. Separate watch/application
migration Jobs remain required before serving replacement; preserve distinct labels,
database egress, transient resource capacity and existing restricted security/tmp.
Runtime application Flyway remains disabled. A local test/render does not prove EKS
rollout or signed-in browser acceptance. Check unauthenticated rejection and real
Entra metadata/save/cancel behavior after both rollouts.
