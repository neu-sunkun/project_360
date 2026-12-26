# Workflow and Cases: functional and technical specification for service JWT authentication

Date: 2026-10-26

Local deployment updated: 2026-10-27, Asia/Singapore.

## Implementation and deployment status

The application and Helm changes implement the discussed design as an explicit
JWT mode in Workflow Service, Case API and the Java Workbench Gateway. This includes
the direct Case/Workflow calls that previously used `case-api.key`, and the
registration/verification contract for additional microservices.

The three EKS dev values now select **`serviceAuth.enabled: true`** at user request
(2026-10-27). EKS has not been changed. Complete the
[settings checklist](eks-service-jwt-settings-checklist.md), including signing
Secret, protected origins, Kubernetes API audience/trust and TokenReview/network
permissions, before deployment. Incomplete settings block Helm rendering; older
overlays without JWT enabled retain shared-key compatibility. The normal local Gateway, Workflow and
Case API are now deployed in JWT mode in `kind-workflow-jwt-local`, using real
ServiceAccounts and verified TLS. Existing localhost URLs are preserved by routing
bridges, and the original Java/Node/PIF containers are retained stopped. Legacy
Compose definitions remain shared-key rollback compatibility. The separate
authentication lab remains an isolated fixture; neither local cluster impersonates EKS.

Implementation, automated tests, local authentication smoke tests and EKS rollout
are distinct evidence. See Validation below. No EKS deployment is claimed.
The [local runtime runbook](runbooks/local-workflow-cases-jwt.md) records the active
topology, validation, migration/backup guards and rollback procedure.

## Functional specification

### Purpose

Authenticate each backend service without distributing a common static API key.
Keep the signed-in user's identity, active session, current access and resource
permissions intact across calls. Support unattended service-owned operations
without pretending that a user has signed in.

### User-visible behavior

Users continue signing in through Microsoft Entra. The browser sends its Entra
access token and Workbench session ID. It never obtains a workload token, Gateway
service token, or signing private key.

Case creation, browsing, synchronization, workflow task actions and recovery keep
their existing business rules. A valid service JWT alone cannot approve a task,
grant superadmin, change another person's availability, bypass current Case scope,
or authorize recovery. Missing or invalid user credentials do not trigger a
background-service fallback.

### Actors and responsibilities

| Actor | Responsibility |
| --- | --- |
| Browser | Entra sign-in and presentation of the user's access token/session |
| Gateway | Validate user/session/current access; verify workload identity; issue short-lived service JWTs; publish public verification keys |
| Case API | Enforce current Case scope and persisted ownership; authenticate its calls to Workflow/Gateway |
| Workflow Service | Enforce workflow/task/resource rules; authenticate its calls to Case API/Gateway |
| Kubernetes control plane | Issue, rotate and validate pod-bound ServiceAccount tokens |
| Additional microservice | Use its own ServiceAccount; validate both the immediate caller and user where applicable |

### User flow: Case API calls Workflow Service

```mermaid
sequenceDiagram
    autonumber
    actor U as User / Browser
    participant G as Workbench Gateway
    participant C as Case API
    participant W as Workflow Service
    participant K as Kubernetes API
    U->>G: Entra access token + session ID + Case request
    G->>G: Validate Entra, active session and current access
    G->>C: Original user token + session ID
    C->>G: Own service JWT + original user token: identity lookup
    G-->>C: Verified actor and current RBAC
    C->>G: Own service JWT: verify exact session
    G-->>C: Session validity
    C->>C: Apply current Case and ownership rules
    C->>G: Projected Case ServiceAccount token; request Workflow permission
    G->>K: TokenReview with expected workload audience
    K-->>G: Verified ServiceAccount subject and pod UID
    G->>G: Check exact caller and audience/scope allowlist
    G-->>C: 60-second JWT: sub=case-api, aud=workflow-service
    C->>W: Own service JWT + original Entra token + session ID
    W->>W: Validate JWT issuer, signature, caller, audience, lifetime and operation
    W->>G: Own Gateway-audience JWT + user token / exact session lookup
    G-->>W: Current user, RBAC and session validity
    W->>W: Enforce native CASE and current resource permission
    W-->>C: Authorized result
    C-->>G: Response
    G-->>U: Response
```

Exchanges are cached briefly in memory. The exchange/TokenReview arrows represent
acquisition or renewal; they are not repeated for every business request while a
usable token is cached. The receiver still validates every presented JWT.

### User flow through any number of APIs

```mermaid
sequenceDiagram
    autonumber
    actor U as Browser
    participant G as Workbench Gateway
    participant A as Microservice / API A
    participant B as Microservice / API B
    participant C as Microservice / API C
    U->>G: User token + session ID
    G->>G: Validate user, session and current access
    G->>A: Original user token + session ID
    A->>A: Validate user and authorize operation
    A->>G: Own workload proof; request audience B and operation permission
    G-->>A: JWT: sub=A, aud=B
    A->>B: A service JWT + user token valid for B + session ID
    B->>B: Validate A JWT and user token
    B->>G: B service JWT: current user access and exact session lookup
    G-->>B: Current RBAC and session validity
    B->>B: Enforce B operation and resource permission
    B->>G: Own workload proof; request audience C and operation permission
    G-->>B: JWT: sub=B, aud=C
    B->>C: B service JWT + user token valid for C + session ID
    C->>C: Validate B JWT and user token
    C->>G: C service JWT: current user access and exact session lookup
    G-->>C: Current RBAC and session validity
    C->>C: Enforce C operation and resource permission
    Note over C: Repeat the same rule for API D and later APIs
    C-->>B: Authorized result
    B-->>A: Result
    A-->>G: Result
    G-->>U: Response
```

C authenticates B, its immediate caller. C does not need A's service JWT or every
earlier API's credentials. User identity continues through the chain, while each
API obtains its **own** token for its next destination. Incoming service tokens
are never reused as the next API's identity.

The implemented Workbench Case/Workflow flow uses the existing approved Entra
API audience. Independently registered Entra resources need an Entra
on-behalf-of token for each receiving audience. This implementation does not add
Entra OBO, consent, or permission to accept arbitrary Entra audiences.

### No signed-in user

The Case recovery/reconciliation/result workers and Workflow owner lookups use
their own ServiceAccounts and narrowly scoped service permissions. The exchange
does not require a user. These permissions expose only the existing service-owned
operations; they confer no approval or operator authority.

The original-creator lookup is intentionally a machine read: Workflow requests
only the persisted Case number and creator to enforce its own business rules.
Case responsibilities queried by a service also remain a projection; returning
an ID does not authorize a subsequent user command. Asynchronous work retains
persisted business intent and audit identity, never a stored user bearer token.

### Failure behavior

| Condition | Result |
| --- | --- |
| Invalid/missing/expired service JWT or wrong caller/audience/scope | Reject before business execution; no key fallback |
| User token invalid or session absent/expired/revoked | Deny the user operation; no switch to service authority |
| Current RBAC or resource access removed | Current checks deny access even if a service token is still valid |
| TokenReview, issuer, public keys or current access unavailable | Fail closed; durable work remains pending for existing bounded retry lanes |
| Open user live feed loses its exact session | Existing heartbeat revalidation closes the stream; no idle-session refresh |
| Caller requests recovery without a user | Reject; no service-owned recovery grant exists |

## Technical specification

### Credentials, keys, tokens and storage

| Item | Issuer/owner | Storage and visibility | Lifetime/use |
| --- | --- | --- | --- |
| Entra signing private keys | Microsoft Entra | Microsoft-managed; never in these services | Sign user tokens |
| Entra access token | Entra | Browser auth handling and request memory; forwarded only to approved APIs | Existing Entra expiry and validation rules |
| Workbench session | Gateway | Existing session store; browser presents ID | Exact owner, idle/absolute expiry and revocation checks |
| Kubernetes signing private keys | Kubernetes/EKS control plane | Control-plane managed; never copied into app Secrets | Sign workload tokens |
| Projected ServiceAccount token | Kubernetes | Read-only pod projection; reread on renewal | Requested 600 seconds; exchange audience only |
| Gateway reviewer token | Kubernetes | Gateway-only read-only projection | Requested 600 seconds; actual Kubernetes API audience |
| Gateway service signing private key | Operator / Gateway | Secret `workbench-service-jwt`, entry `signing.jwk`; Gateway only | Dedicated EC P-256 / ES256; operator-managed rotation |
| Gateway service public keys | Gateway | HTTPS JWKS endpoint and receiver memory cache | Public verification material only; maximum four keys |
| Service JWT | Gateway | Caller memory cache and request header; never browser or durable work storage | 60 seconds, audience and operation specific |
| Kubernetes CA | Cluster | Read-only Gateway mount | Validate the pinned Kubernetes HTTPS API |
| Service HTTPS trust | Platform | Approved trust store / protected mesh | Transport protection, separate from JWT signing keys |
| Broker / DB / Graph / publisher credentials | Existing owners | Existing Secrets and mounts | Unchanged by this authentication migration |

The public key can be held by every receiving API. It verifies signatures but
cannot sign tokens. Receivers fetch only the configured Gateway JWKS origin,
never a URL supplied in a JWT header. The JWKS endpoint contains no private `d`
value. A TLS certificate and the JWT signing key have separate purposes.

In JWT mode the shared Workflow/Cases integration Secret still needs
`WORKFLOW_RABBIT_PASSWORD` and `CASE_EVENTS_RABBIT_PASSWORD`. Neither
`case-api.key` nor `gateway.key` is mounted by the JWT-mode charts. Keep
old Secrets through the coordinated cutover/rollback window; do not delete keys
used by an independent publisher or inbox integration.

### Workload trust and exchange

1. Reuse the existing `workflow-service` and `case-api` ServiceAccounts. The charts
   mount the default token; add an explicit audience-bound token projection.
2. Gateway uses a dedicated ServiceAccount, chart default `workbench-api`.
3. Gateway calls the pinned Kubernetes API over HTTPS with its configured CA and
   rotating reviewer token. Its only additional Kubernetes permission is
   `create` on `authentication.k8s.io/tokenreviews`.
4. TokenReview must authenticate the exchange audience and return the exact
   ServiceAccount username plus one pod UID. Unbound tokens are rejected.
5. Match `system:serviceaccount:<namespace>:<name>` against the configured
   registration, then check the requested audience and every requested scope.
6. Issue a dedicated token with `typ=workbench-service+jwt`, `alg=ES256`, `kid`,
   `iss`, `sub`, one `aud`, `iat`, `nbf`, `exp`, `jti`, `scope`, `workload`, `pod_uid`.

`POST /api/service-auth/token` accepts the workload bearer in `Authorization`
and JSON `{"audience":"workflow-service","scopes":["case.read.service"]}`.
The response carries `access_token`, `token_type`, `expires_in` and `scope`, with
no-store caching. The workload token is not a business API credential.

`GET /api/service-auth/jwks.json` publishes only the dedicated public keys.
It shares the Gateway's existing port. Restrict exchange and private routes to
approved internal callers through the real network policy.

### HTTP headers

```http
Authorization: Bearer <original-user-access-token>
x-session-id: <exact-active-workbench-session-id>
X-Service-Authorization: Bearer <immediate-caller-jwt-for-this-receiver>
```

The first two headers accompany user-authorized peer calls. Machine projections
use only service authentication. A partial user context is rejected. The outgoing
Case client replaces the service header, preserves complete user context, removes
legacy key headers and never follows redirects.

### Implemented direct peer permissions

| Caller → receiver | Endpoint/operation | JWT scope |
| --- | --- | --- |
| Case → Workflow | Private catalog | `case.catalog.user` / `case.catalog.service` |
| Case → Workflow | Start a native CASE workflow | `case.start.user` / `case.start.service` |
| Case → Workflow | Native CASE runtime/tasks / bounded failure projection | `case.read.user` / `case.read.service` |
| Case → Workflow | Current Case responsibilities | `case.responsibilities.user` / `case.responsibilities.service` |
| Case → Workflow | Restart a failed Case start | `case.recover.user` only |
| Workflow → Case | Persisted Case number and original creator | `case.creator.read` |

Workflow user calls revalidate Entra/current RBAC through Gateway's private
identity lookup and verify the exact session. Runtime/task projections recheck
Case visibility. User starts check persisted creator or current superadmin.
Responsibility requests must match the verified user's actor; callers cannot
substitute an arbitrary body actor. The bounded failed-execution inventory is
service-owned or current-superadmin-only. Native CASE origin/reference and
existing recovery correlation, idempotency, transaction and audit guards remain.

Gateway private permissions remain `rbac.identity`, `rbac.context`, `rbac.groups`,
`case-session.verify`, and Case-only `case-results.publish`.

### Operator recovery

Gateway first checks current operator authority. Its dedicated recovery assertion
binds the original user-token hash, actor, exact session ID, HTTP method, target
path and query. Workflow/Case recheck the binding, current superadmin and session.
An ordinary workload exchange cannot create this Gateway operator assertion.

For Case → Workflow recovery, Case first checks the Gateway assertion, then uses
its own `case.recover.user` token and forwards the original user/session. Workflow
independently rechecks current superadmin/session and derives the actor itself.
There is no `case.recover.service` grant and no JWT-to-key fallback.

### Configuration and platform changes

The consumer guide lists every environment variable. The Helm `serviceAuth` map
supplies them; Source additionally requires `serviceAuth.peerUrl` for its protected
Case/Workflow peer origin and `workflowCases.enabled=true`.

Use HTTPS with trusted certificates. `transport: mesh` is valid only where an
actual platform-configured mesh supplies the protection. Setting this word alone
does not install encryption. The local lab uses HTTPS with certificate validation.
Gateway's existing `MS_WORKFLOW_PLATFORM_BASE_URL` and
`MS_WORKFLOW_PLATFORM_CASES_BASE_URL` must also select the protected destinations;
JWT mode checks their transport before forwarding. JWT mode always retains Entra
for delegation/task user authentication, even if an old overlay selected the
legacy delegation key mode.

Platform impact: Gateway signing Secret; read-only projected tokens and CA;
dedicated Gateway ServiceAccount and TokenReview RBAC; Gateway-to-Kubernetes API
egress; protected service-to-service/Gateway routes and DNS; restart/rollout for
configuration or signing-key changes. Kubernetes API audience and actual network
destinations are supplied by the operator, not guessed by the chart. Existing
Entra/Graph/broker egress remains necessary.

No database schema migration, new scheduler, public port, or AWS IAM role is
introduced. This is Kubernetes workload identity for application authentication;
it is separate from EKS Pod Identity/IRSA used to obtain AWS API credentials.
Migration Jobs and existing runtime migration gates remain in place. Case API's
JOSE dependency is managed by its existing Spring Boot BOM.

### Caches, rotation and revocation

Callers cache at most 20 audience/scope tokens and renew when fewer than ten
seconds remain. Workload files are reread at exchange, supporting Kubernetes
rotation. Public-key caches hold at most four keys for 60 seconds, with a
five-second refresh cooldown. There are no persistent service-token caches.

Publish the next public key before using it to sign. Keep the previous public key
through the token/cache/skew overlap, and roll issuer replicas consistently.
Restart to reload signing keys and registration changes. Receivers still own
their caller allowlists; removing a Gateway registration is not immediate
revocation of already issued JWTs. A deleted pod loses valid future exchanges
once TokenReview invalidates its token; previously issued service JWTs can remain
valid until their 60-second expiry. User/session revocation is checked separately.

## Integrating another microservice

1. Give it its own ServiceAccount and an explicit 600-second projection with
   audience `workbench-service-exchange`; the default token cannot replace it.
2. Register its exact namespace/ServiceAccount subject through Gateway
   `serviceAuth.clients`, with a unique service name and minimal audience/scopes.
3. Configure the trusted Gateway issuer/JWKS origin, protected transport and the
   service's projected token path. Never share the Gateway private signing key.
4. Implement exchange/renewal and send its own service JWT in
   `X-Service-Authorization`. Preserve the original Entra token and session for
   user operations; obtain OBO tokens first if Entra audiences differ.
5. At each receiving endpoint validate the immediate permitted caller, operation,
   exact audience/issuer, JWT type/signature/lifetime and current user/session/
   resource policy. Registration alone does not modify a receiver's allowlist.
6. Give the next API its own identity and grants when it calls onward. Never copy
   the incoming service token as its outgoing identity.

See [consumer guide](workflow-cases-service-jwt-consumer-guide.md) for the exact
wire contract and reusable integration examples. The Java verifier in each Source
backend is a working implementation, not an installed cross-language SDK.

## Local Kubernetes authentication test

The full local runtime is deployed and documented in the
[local JWT runbook](runbooks/local-workflow-cases-jwt.md). Its three applications
use the existing local databases, brokers and exact application file volumes.
All 18 live checks passed on 2026-10-27; the user separately confirmed Cases loads
successfully after the signed-in acceptance prompt.

The following smaller lab is still useful as an isolated authentication fixture.

The profile in `deployment/service-jwt-local/` starts the real Gateway application
in a separate kind cluster, with its own signing key, validated HTTPS certificate,
reviewer RBAC and projected client token. It mounts no existing application
databases, RabbitMQ credentials, PIF data or production configuration.

With Docker, kubectl and a verified kind installation available, run from Source:

```powershell
New-Item -ItemType Directory -Force .local/service-jwt-lab | Out-Null
kind create cluster --name workflow-jwt-lab --kubeconfig .local/service-jwt-lab/kubeconfig --wait 120s
docker build -t local/workbench-service-jwt:20261026-final C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api
./deployment/service-jwt-local/start-lab.ps1 `
  -KubeConfig .local/service-jwt-lab/kubeconfig `
  -GatewayImage local/workbench-service-jwt:20261026-final
./deployment/service-jwt-local/test-lab.ps1 -KubeConfig .local/service-jwt-lab/kubeconfig
```

If kind is a private local executable, pass its path with `-KindPath`. The lab
refuses a non-local kubeconfig/context, an existing namespace, or overwriting
its generated runtime directory. Existing keys are retained for retesting.
The reviewer audience in `lab.yaml` matches this kind profile's API issuer;
do not copy it as an EKS API audience. Local credentials remain under ignored
`.local/service-jwt-lab/runtime/`. This 30-day test certificate is local only.

This lab verifies real workload exchange, grant enforcement, audience validation,
invalid-token rejection, public-only JWKS and protection of unsigned-in user
routes. It is an authentication smoke test; it does **not** run the full Case
business stack or establish signed-in Entra acceptance.

The full local deployment retains the existing Entra app settings, sessions,
migration gates and protected peer URLs. Sign in normally at the unchanged
Workbench URL. Do not enable `BYPASS_AUTH`, use fake Entra tokens, or mount copied
EKS tokens. Compose-only compatibility is a coordinated rollback option; do not
start its retained writers alongside the active Kubernetes applications.

The local cluster can be stopped/removed with
`kind delete cluster --name workflow-jwt-lab --kubeconfig .local/service-jwt-lab/kubeconfig`
after testing. It is separate from the existing Compose services.

References: [Kubernetes ServiceAccounts](https://kubernetes.io/docs/reference/access-authn-authz/service-accounts-admin/)
and [kind local clusters](https://kind.sigs.k8s.io/docs/user/quick-start/).

## Validation and rollout acceptance

Local rollout update, 2026-10-27: all three application pods are ready in JWT mode;
overall Workflow/Case health and Gateway readiness return 200; the three routing
bridges are healthy; all 18 live cross-service/denial/routing checks pass. Current
data volumes, database/broker/UI containers and sessions were preserved. Original
application/Node/PIF containers are retained stopped. The user confirmed Cases
loads successfully. Approval/recovery writes and every module were not exercised
by that confirmation. EKS rollout remains separate.

Recorded on 2026-10-26:

| Check | Result |
| --- | --- |
| Workflow full verification | 229 tests, zero failures/errors, 68 skips |
| Workflow final affected security tests, including the last Entra-mode guard | 20 tests, zero failures/errors/skips; overlaps the full suite |
| Case API full verification | 83 tests, zero failures/errors, 31 skips |
| Gateway full verification | 109 tests, zero failures/errors, 18 skips |
| Gateway final Workflow/Case proxy tests | 11 tests, zero failures/errors/skips; overlaps the full suite |
| Helm legacy/shared-key/JWT validation | All three charts pass lint/render and security assertions |
| Real local kind authentication | Eight checks pass on the final Gateway image; lab pods ready |

Automated tests cover JWT signature/type/issuer/audience/caller/scope/time limits,
credential-header isolation, user-context propagation, current superadmin/session
checks, legacy compatibility and native recovery/resource boundaries. Chart checks
cover legacy/shared-key/JWT rendering, explicit audience projections, minimal
TokenReview RBAC, and absence of both key mounts in JWT-mode Source workloads.
The separate real kind smoke test passed; see the local lab coverage above.

PostgreSQL/RabbitMQ integration tests that require opt-in dependencies are not
equivalent to those unit/HTTP tests; execute the applicable opt-in suites and
authenticated business acceptance before release. A readiness probe alone does
not establish correct authentication or business behavior.

Rollout order and maintenance window are coordinated by the operator: provision
trust/network/Secrets, retain rollback images/values, run existing migration gates,
then switch Gateway/Workflow/Case consistently. Mixed shared-key/JWT modes fail
closed. Test user Case creation/browsing/sync, an A→B→C call, denied resource access,
logout/revocation during open feeds, unattended reconciliation/results, operator
recovery and denied service-only recovery, expiry, issuer outage and key rotation.
Retire old shared keys only after all consumers and rollback requirements are
accounted for. UI and independently owned shared services need no replacement.
