# Proposed Workflow/Cases user and service authentication

Date: 2026-10-26

Status: The opt-in application/chart capability is implemented. EKS provisioning
and JWT-mode activation remain operator work. See the
[consumer and operator guide](workflow-cases-service-jwt-consumer-guide.md) for the
implemented wire contract, user-triggered API chains and rollout requirements.
The diagrams below retain the discussed design; shared-key mode remains described
in [the EKS deployment checklist](eks-workflow-cases-checklist.md).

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

## Current implementation and proposed changes

The following facts were verified in the local dev charts and Java source, not
against the live EKS cluster.

| Component | Current implementation | Proposed change |
| --- | --- | --- |
| Gateway user requests | Entra validation, active session and current RBAC | Retain these checks |
| Workflow user operations | Independent Entra validation and current RBAC/task/resource checks on the protected routes | Retain these checks |
| Case user operations | Gateway private identity lookup validates the Entra token; Case API applies creator/current-action scope | Retain these checks |
| Stable Case browsing | Exact gateway session is rechecked through a private read-only lookup | Retain logout, revocation and idle-expiry checks without touching idle activity |
| Gateway to Workflow/Case recovery | Gateway adds `X-Execution-Recovery-Key` from `gateway.key` after checking current operator authority | Replace service trust with a restricted Gateway JWT; preserve user/operator authorization |
| Workflow/Case to Gateway RBAC and session lookups | `X-Workflow-Service-Key` from `gateway.key` | Authenticate each caller with a service-specific JWT |
| Case result alert intake | Case API worker sends `X-Workflow-Service-Key` | Use a Case API JWT restricted to result publishing |
| Workflow ServiceAccount | Chart defines and selects `workflow-service`; automatic token mount disabled | Reuse it and explicitly project an audience-specific token |
| Case API ServiceAccount | Chart defines and selects `case-api`; automatic token mount disabled | Reuse it and explicitly project an audience-specific token |
| Gateway ServiceAccount | Chart selects no dedicated account and disables automatic token mounting | Add a dedicated account; its final name requires confirmation |

The expanded implementation also migrates direct Case/Workflow calls to dedicated
service JWTs. In JWT mode neither `case-api.key` nor `gateway.key` is mounted.
Explicit shared-key compatibility retains the old credentials for existing local
Compose and rollback. RabbitMQ, database, Graph, UAM and independently owned
publisher credentials remain separately owned. See the functional/technical spec
for the implemented peer permissions and local Kubernetes test profile.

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

## Implementation and platform work required

1. Inventory every `gateway.key` consumer and define explicit caller/operation
   permissions before changing authentication. Include reverse RBAC/session calls,
   Case result intake and operator recovery.
2. Reuse the two existing backend ServiceAccounts and add a dedicated Gateway
   account. Keep general automatic token mounting disabled. Add explicit token
   projections with separate intended audiences where needed.
3. Provision Gateway's least-privilege Kubernetes API access for TokenReview,
   including the credential/audience needed to call that API. Permit only the
   required network paths. Do not grant broad cluster administrator permissions.
4. Implement Gateway workload exchange, protected signing-key configuration and
   dedicated public JWKS delivery. Pin the trusted cluster and exact subjects;
   final issuer, audiences, endpoint paths and Secret names require confirmation.
5. Add service token acquisition/renewal and validation to the affected Java
   services. Existing user Entra, session, RBAC and Case/task guards remain active.
6. Design an explicit rollout/rollback compatibility window. Authentication modes
   must be configured; a failed JWT must not silently fall back to the old key.
   Keep old Secrets until every consumer has migrated and rollback is addressed.
7. Validate normal-user access, negative scope tests, operator recovery, unattended
   result delivery, renewal, key rotation, issuer outage and Pod deletion behavior.
   Preserve migration gates, existing retries/receipts, overlays and rollback images.

Platform impact if implemented: projected workload tokens, a dedicated Gateway
ServiceAccount and TokenReview authorization/network access, protected signing
key storage, JWKS distribution and application authentication changes. No live
EKS provisioning or application replacement is included in this document.
Local Docker development requires a separately designed explicit authentication
mode; it must not silently simulate an EKS identity or weaken deployed guards.

## Comparison and recommendation

| Option | Assessment |
| --- | --- |
| Existing shared keys | Smallest immediate operational change; retain for the prepared release until a replacement is implemented and verified |
| EKS ServiceAccount plus Gateway-issued JWT | Matches the discussed design and avoids shared workload passwords for exchange; Gateway becomes responsible for issuance policy, private-key operation and rotation |
| EKS ServiceAccount federated to Entra application identities | Preferred managed-issuer option when platform/Entra administrators support it; requires federated trust and API application permissions |
| Direct Kubernetes ServiceAccount validation at each private API | Avoids a second JWT issuer, but distributes Kubernetes token validation and caller policy across receivers; evaluate if all callers remain in EKS |

For the Gateway-issued option described here, a second JWT is useful when Gateway
must translate workload identity into restricted application permissions. If that
translation is unnecessary, compare direct workload-token validation before
building an issuer. User authentication remains Entra in all options.

This proposal does not supersede the repository's current shared-key requirements.
Implementation and platform provisioning need a separate authorized change.

## Source references and external guidance

- [Gateway API: user/session filter](../../DEV/Workbench_API/workbench_gateway_api/src/main/java/com/workbench/security/ApiSecurity.java)
- [Gateway API: proxy identity and recovery](../../DEV/Workbench_API/workbench_gateway_api/src/main/java/com/workbench/gateway/GatewayController.java)
- [Gateway API: private RBAC/session lookup](../../DEV/Workbench_API/workbench_gateway_api/src/main/java/com/workbench/rbac/WorkflowRbacController.java)
- [Gateway API: Case result intake](../../DEV/Workbench_API/workbench_gateway_api/src/main/java/com/workbench/notification/CaseResultController.java)
- [Gateway API: existing UAM-specific signing](../../DEV/Workbench_API/workbench_gateway_api/src/main/java/com/workbench/uam/UamController.java)
- [Workflow Service: ServiceAccount and deployment](../../workflow_service/deployment/chart/templates/workflow-service.yaml)
- [Case API: ServiceAccount and deployment](../../case_api_service/deployment/chart/templates/case-api.yaml)
- [Case API: current service trust](../../case_api_service/src/main/java/com/uobkh/caseapi/access/WorkbenchRbac.java)
- [Case API: exact session verification](../../case_api_service/src/main/java/com/uobkh/caseapi/casehandling/CaseSnapshotSessions.java)
- [Kubernetes ServiceAccount tokens and TokenReview](https://kubernetes.io/docs/concepts/security/service-accounts/)
- [JWT best current practices: RFC 8725](https://www.rfc-editor.org/rfc/rfc8725.html)
- [Bearer token transport and handling: RFC 6750](https://www.rfc-editor.org/rfc/rfc6750.html)
- [Entra workload identity federation, including EKS](https://learn.microsoft.com/en-us/entra/workload-id/workload-identity-federation)

AWS EKS Pod Identity is a separate AWS IAM credential mechanism for AWS API
access; it does not automatically authenticate requests to these Java APIs.
See [AWS EKS Pod Identity](https://docs.aws.amazon.com/eks/latest/userguide/pod-identities.html).
