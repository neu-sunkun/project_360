# Proposed Workflow/Cases user and service authentication

Date: 2026-10-26

## Definition

Human requests use a validated Microsoft Entra user access token, an active
Workbench gateway session and current application/resource authorization.
Private backend requests use the calling workload's EKS Kubernetes ServiceAccount
identity to obtain a short-lived, restricted JWT issued by Gateway.

This matches the discussed approach, with one important qualification: choose
authentication by the request's purpose and caller, not by whether someone is
currently signed in. Private service calls can occur during a user request too.
An internal RBAC/session lookup still authenticates its calling service.

No missing or invalid user token may automatically switch a user endpoint to
service authentication. Service identity never grants a person's approval,
delegation-owner or supervisor authority.

## User request flow

The browser continues using its Entra access token. It does not receive internal
service JWTs or signing keys. Gateway derives identity/session information itself
and discards caller-supplied internal authentication headers.

```mermaid
sequenceDiagram
    participant browser as Browser
    participant entra as Microsoft Entra
    participant gateway as Gateway
    participant backend as Workflow Service or Case API

    browser->>entra: Sign in and acquire user access token
    entra-->>browser: Entra user access token
    browser->>gateway: Request with user token and session ID
    gateway->>gateway: Validate Entra token, active session and current RBAC
    gateway->>backend: Forward original user token and verified session context
    backend->>backend: Resolve verified identity and enforce route authorization
    opt Current RBAC or session lookup is required
        backend->>gateway: Private lookup with service JWT and required user context
        gateway->>gateway: Check service identity and lookup permission
        gateway-->>backend: Current RBAC or exact session validity
    end
    backend->>backend: Enforce Case, task, owner and command permissions
    backend-->>gateway: Result
    gateway-->>browser: Response
```

The backend obtains its service JWT through the exchange described below; it can
reuse a valid token for the same audience and permission set until renewal is
needed. For identity lookup, the original Entra bearer token remains available
for independent validation. For recovery, Gateway additionally supplies a
restricted service assertion bound to the validated actor/session and command.
That assertion does not replace current operator authorization.

Do not replace the user `Authorization` header with an application token. The
current generic Gateway `m2m` proxy option does that and is not a drop-in switch
for these user routes. Define a separate internal credential header/profile for
service authentication when both credentials are required. Its exact spelling is
an implementation decision.

## Background authentication and work flow

An EKS workload here means a pod running under a particular Kubernetes
ServiceAccount. It is not a human Entra account. For example, the existing Case
API account in namespace `dev` has subject
`system:serviceaccount:dev:case-api`.

Kubernetes supplies a signed, expiring identity token through an explicit
projected volume. The kubelet rotates it; the application must reread the file
when exchanging/renewing credentials rather than retaining a stale startup copy.

```mermaid
sequenceDiagram
    participant eks as EKS Kubernetes
    participant worker as Case API background worker
    participant gateway as Gateway token issuer and private API
    participant inbox as Existing personal inbox

    eks-->>worker: Project rotating ServiceAccount token for Gateway exchange
    worker->>gateway: Present workload token and request permitted service access
    gateway->>eks: TokenReview with the expected audience
    eks-->>gateway: Authenticated workload identity or rejection
    gateway->>gateway: Match trusted cluster, namespace, account and allowed permission
    gateway-->>worker: Short-lived JWT identifying Case API
    worker->>gateway: Publish durable Case result event with service JWT
    gateway->>gateway: Validate JWT and Case result publishing permission
    gateway->>inbox: Persist through existing deduplicated intake
    gateway-->>worker: Acknowledge accepted event
```

Token exchange and route names in this proposal are conceptual. No exchange
endpoint exists as a result of writing this document. Gateway must never issue
tokens solely because a request names a service or comes from an internal IP.

The service JWT identifies the workload; it need not contain a human identity.
Existing Case result logic determines the original creator and recipient. The
worker must not invent an acting user or obtain tokens from a user's saved login.

## Keys, tokens and storage

```mermaid
flowchart LR
    kubeSigner["Kubernetes control-plane signer"] --> workloadToken["Expiring ServiceAccount JWT"]
    workloadToken --> exchange["Gateway validates workload and authorizes exchange"]
    privateKey["Gateway private signing key in protected Secret"] --> exchange
    exchange --> serviceToken["Short-lived service JWT"]
    publicKeys["Gateway public JWKS"] --> validator["Receiving service validates token"]
    serviceToken --> validator
    validator --> permission["Enforce caller and endpoint permission"]
```

| Material | Owner and location | Handling |
| --- | --- | --- |
| Kubernetes signing private key | Managed control plane | Never distributed to applications |
| Projected ServiceAccount token | Read-only projected volume in the intended workload | Use the configured audience and reread on renewal; never store in Git or work records |
| Gateway service-JWT private key | Protected Secret mounted only into Gateway | Persist across restarts; all issuer replicas use the intended signing configuration |
| Gateway public verification keys | Dedicated JWKS endpoint at a configured trusted address | Consumers cache bounded key sets; never follow a token-supplied key URL |
| Issued service JWT | Short-lived application memory | Partition by caller/audience/permissions; renew on demand; never return to browser or log |

Public keys are not secret, but their source and distribution must be protected
from replacement. Publish only public key material. Use a separate service-token
profile/signing configuration from the existing UAM host tokens; do not accept
tokens issued for UAM as Workflow/Cases credentials.

JWT validation must pin the permitted algorithm and check the configured issuer,
token type, intended audience, expiry/not-before, maximum lifetime, recognized
caller and endpoint-specific permissions. Proposed permission labels such as
`rbac.lookup`, `case-session.verify` and `case-results.publish` are illustrative;
the implementation must define the final allowlist and request schemas.

A JWT signature does not encrypt its contents. Protect service traffic using
TLS or equivalent authenticated transport; verify the actual EKS transport before
deployment rather than assuming private HTTP is encrypted.

## Service authorization boundaries

| Caller | Target operation | Required boundary |
| --- | --- | --- |
| Workflow Service | Gateway RBAC/group lookup | Only approved read operations; current actor/RBAC policy remains enforced |
| Case API | Gateway identity/RBAC/session lookup | Only approved reads; exact tenant, actor and session ownership remain enforced |
| Case API worker | Gateway Case result intake | Result-publishing permission only; preserve durable event receipts, recipient validation and ordering |
| Gateway acting for an operator | Workflow/Case recovery | Gateway service identity plus validated user, current operator authority and existing recovery constraints |
| Workflow or Case background worker | Human approval or owner-only availability write | Not permitted by service identity alone |

Each authenticated workload receives only its configured permissions. A caller
cannot choose a different service subject, broader audience or arbitrary actor
authority during token exchange. Endpoints reject the wrong token type or
permission even when the signature is valid.

## Extending the approach to other microservices

The same authentication pattern can support other microservices. This section
focuses on a user request that passes through API A, API B, API C and potentially
more APIs. Three APIs illustrate the repeating pattern, not a fixed chain limit.

Gateway's workload validation, JWT issuance and public JWKS can be reused. Each
service still needs its own ServiceAccount, explicit caller/audience/permission
registration and receiving-endpoint validation. Adding a service to the gateway
route list does not automatically provide or authorize this authentication.

User flow when one microservice calls another on behalf of the same user:
Microservice / API A, API B and API C represent distinct services, each
with its own identity, audience and operation/resource authorization. This is a
generic integration pattern. The Case-to-Workflow private projection now follows
the audience-specific JWT pattern when JWT mode is enabled; the explicit legacy
shared-key mode remains for compatibility and rollback.

Gateway's Entra validation, active-session validation and current-access checks
are mandatory for every authenticated user request. Invalid credentials stop
forwarding and never switch a user endpoint to background service authentication.

```mermaid
sequenceDiagram
    participant browser as Browser
    participant entra as Microsoft Entra
    participant gateway as Gateway
    participant apiA as Microservice / API A
    participant apiB as Microservice / API B
    participant apiC as Microservice / API C

    browser->>entra: Sign in and acquire user access token
    entra-->>browser: Entra user access token
    browser->>gateway: Request with user token and session ID
    gateway->>gateway: Validate Entra user token
    gateway->>gateway: Validate active user session
    gateway->>gateway: Enforce current RBAC and module access
    gateway->>apiA: Forward user access token and verified session context
    apiA->>apiA: Validate user through approved identity path and authorize operation
    apiA->>apiB: Call with user token intended for B, A's service JWT for B and session ID
    apiB->>apiB: Validate A's service JWT, audience, caller and operation permission
    apiB->>apiB: Validate Entra user token intended for B
    apiB->>gateway: Read current user RBAC and verify exact actor/session using B's service JWT
    gateway->>gateway: Authenticate B and check current user access and session validity
    gateway-->>apiB: Current RBAC and exact session validity
    apiB->>apiB: Enforce user and resource permissions before calling C
    apiB->>apiC: Call with user token intended for C, B's service JWT for C and session ID
    apiC->>apiC: Validate B's service JWT, audience, caller and operation permission
    apiC->>apiC: Validate Entra user token intended for C
    apiC->>gateway: Read current user RBAC and verify exact actor/session using C's service JWT
    gateway->>gateway: Authenticate C and check current user access and session validity
    gateway-->>apiC: Current RBAC and exact session validity
    apiC->>apiC: Enforce user and resource permissions before executing
    apiC-->>apiB: Authorized result
    apiB-->>apiA: Result
    apiA-->>gateway: Result
    gateway-->>browser: Response
```

API A uses its own ServiceAccount to obtain a JWT for B's audience/permissions.
API B obtains separate JWTs for C and Gateway reads. API C obtains its own JWT
for Gateway reads and, if needed, for a subsequent API. Their cached-token acquisition and
renewal use the Gateway workload exchange. No background worker is needed for
this user-triggered service call. Exchange is not repeated for every request
while the cached token remains usable.

| Hop | Service identity verified by the receiver | Original user authority |
| --- | --- | --- |
| A to B | A's service JWT intended for B | User token valid for B, active session and B's resource permissions |
| B to C | B's service JWT intended for C | Same user with a token valid for C, active session and C's resource permissions |
| C to D and later hops | Immediate caller's own JWT intended for the next API | Same user, authorized for the next API's operation/resource |

The pattern can repeat for any further API. Each receiver checks its immediate
caller and the original user; it does not need all earlier callers' credentials.
In particular, B does not forward A's service JWT to C. Gateway authorization
lookups use each API's own separately scoped JWT for Gateway.

Each user token must be intended for the receiving API's accepted Entra resource.
If APIs intentionally share one Entra API resource, original token forwarding may
be used under that explicit audience/scope policy. Separate Entra API resources
require A to obtain a delegated B token through Entra On-Behalf-Of (OBO), and B
to obtain a delegated C token before calling C.
The implemented Gateway workload exchange does not implement Entra OBO and never
mints Entra user tokens. Each receiving API derives the actor from its validated
user token before asking Gateway for current RBAC and exact session validity.

In the user path, preserve validated user authority and verified gateway session
context at every hop, respecting each receiver's token audience. The receiving
service must independently validate or resolve the user and enforce current
resource permissions. Internal lookups authenticate their own calling service.

The generic diagram shows protected API B and API C endpoints that recheck current
Gateway-owned RBAC and exact session validity. Other endpoint contracts must
state where those authoritative checks occur; a session ID or service JWT alone
does not prove current user access. Stable Case browsing retains its existing
mandatory exact backend-to-Gateway session recheck.

Each integration must define its endpoint contract, permitted callers, user and
resource authorization, and command idempotency. Sharing Gateway's issuer does
not grant blanket access across microservices.

## Failure, expiry and rotation

- No user signed in: service exchange and background work continue normally.
- Workload validation or signing unavailable: fail closed; retain pending work
  through existing durable retries rather than falling back to a human token.
- Service JWT expires: acquire a fresh token; store work/event IDs, not tokens.
  Preserve existing command idempotency and notification deduplication. A `jti`
  claim alone does not prevent replay.
- User logout, revocation, idle expiry or RBAC change: retain current online
  checks. Service JWT validity cannot keep a human session or permission alive.
- Pod deletion: TokenReview rejects its bound workload token. Already issued
  Gateway JWTs can remain usable until their expiry unless the receiver performs
  additional revocation checks. Choose a documented short lifetime, for example
  60 seconds, and define an emergency caller-disable procedure.
- Signing-key rotation: publish the new public key before issuing with it; retain
  the previous public key for the bounded token/cache overlap. Unknown keys must
  not cause unlimited refresh requests or acceptance without validation.
