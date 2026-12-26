# Calling private APIs with EKS workload identity and Gateway service JWTs

Date: 2026-10-26

This guide describes the implemented opt-in contract in Source Workflow/Case API
and the DEV Workbench Java Gateway. It does not assert that JWT mode is enabled
in EKS. The three EKS dev values now select `serviceAuth.enabled: true` at user
request (2026-10-27). Complete the [settings checklist](eks-service-jwt-settings-checklist.md)
before cloud rollout; pending origins and Kubernetes API audience remain unset.
Older overlays without this opt-in retain explicit shared-key compatibility.
The normal local Java applications now use JWT mode in `kind-workflow-jwt-local`,
with existing Docker dependencies/localhost URLs retained. Legacy Compose remains
shared-key rollback compatibility. No human login is needed for service exchange.

The [functional and technical specification](workflow-cases-service-jwt-functional-technical-spec.md)
explains the complete Case/Workflow behavior, keys/storage, API chains, local
Kubernetes test profile and rollout acceptance.

## Two independent identities

| Request | Credentials and checks |
| --- | --- |
| User request | Original Entra user access token in `Authorization`, exact active Gateway session and current RBAC/resource authorization |
| Private backend request | Service JWT in `X-Service-Authorization: Bearer ...`, plus endpoint-specific audience/caller/permission checks |
| Private identity lookup for a user | Both headers: original user token in `Authorization`, service token in `X-Service-Authorization` |
| Operator recovery | User token plus Gateway's bound operator assertion; receiver rechecks current superadmin and exact session |

Never substitute a service JWT for a user token on user routes. Missing/expired
user authentication does not switch to background authority. A service token is
not a grant to approve a task, edit another owner's availability or act as an
operator. Existing Entra, session, Case/task and recipient policies remain active.

## User-triggered calls from one API to another

There are two distinct purposes for a downstream call. If API B performs an
operation on behalf of the same user, API A must preserve independently validated
user authority as well as authenticate itself. If API B provides a narrowly scoped
service-owned projection or background operation, its machine endpoint uses the
service policy; API A remains responsible for authorizing the initiating user
before exposing any resulting data or accepting their command.

For a user-authorized API B endpoint, the request carries both identities:

```http
Authorization: Bearer <Entra-user-access-token-intended-for-API-B>
X-Service-Authorization: Bearer <API-A-service-JWT-with-audience-API-B>
x-session-id: <verified-current-Gateway-session-ID>
```

API A obtains its own service JWT for B's audience/operation through the existing
workload exchange; it never reuses Gateway's token for a different caller or
audience. API B validates the service JWT, the user token through an approved
identity path, the required session policy and its current resource permissions.
Neither caller-selected `X-Actor` nor roles in an unverified payload replace those
checks. A service JWT alone cannot enter this user-authorized endpoint.

The diagram below follows one user request through API A, API B and API C. This
is an example chain, not a limit of three APIs. The same rule repeats for C to D
and subsequent hops: authenticate the immediate calling service and authorize the
original user at the receiving API.

Each API obtains its own service JWTs through the workload exchange. API A needs
a token for B; API B needs separate tokens for C and Gateway reads; API C needs
its own token for Gateway reads. Token exchange is not shown on every request
because valid tokens are cached and renewed separately. No API forwards another
service's JWT as its own identity.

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
    browser->>gateway: User request with access token and session ID
    gateway->>gateway: Validate Entra token, active session and current RBAC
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

| Hop | Service JWT presented | User authority checked by receiver |
| --- | --- | --- |
| A to B | Subject A, audience B, permission for B's operation | Original user's token valid for B and current resource/session policy |
| B to C | Subject B, audience C, permission for C's operation | Same original user's token valid for C and current resource/session policy |
| C to D and later hops | Immediate caller's own JWT for the next API | Same original user, with a token valid for that next API |

C validates B and the user; C does not need A's service JWT or all earlier service
credentials. Gateway lookups similarly use the immediate API's own JWT for the
Gateway audience, with the actor derived independently from that API's validated
user token. Trace information can record earlier hops without granting authority.

Each downstream user token must already be valid for its receiving API. With
separate Entra resources, A obtains a B token through OBO before calling B, and B
obtains a C token through OBO before calling C. Gateway's service JWT is not an
Entra user token. These Gateway reads do not assume Gateway accepts every other
API's Entra audience for user-token validation.

An Entra token issued for one API audience cannot simply be forwarded to a
different audience. When APIs are separate Entra resources, API A needs the Entra
on-behalf-of (OBO) flow to obtain a delegated token for B, with the required
registration/consent and middle-tier authentication. Gateway's workload exchange
does not implement Entra OBO and cannot mint Entra delegated tokens. If services
intentionally form one API resource with the same accepted Entra audience, original
token forwarding is possible only under that explicit trust/scope configuration.

Case-to-Workflow private CASE operations now use audience `workflow-service` and
endpoint-specific `case.*.user` / `case.*.service` scopes in JWT mode. User calls
forward the original Entra bearer and exact session; Workflow independently checks
both, current access and the CASE resource. Service-owned projections retain their
narrow native-CASE boundaries. Recovery has only `case.recover.user`, requires
current superadmin and an active session, and derives the actor from the validated
user. Workflow's original-creator lookup uses audience `case-api`, scope
`case.creator.read`, and returns only the persisted case number and creator.
Neither direction reads or mounts `case-api.key` in JWT mode.

For asynchronous work, persist the authorized business intent and necessary audit
context, not the user's bearer token. The worker later uses its service identity
and the operation's business rules; it does not acquire the absent user's general
approval or supervisor authority.

## Service token acquisition for the API chain

API A, API B, API C and later APIs each use their own ServiceAccount to acquire the service tokens
needed for their outgoing calls. No background worker is required for this flow.
The steps below describe registration, workload-token projection, exchange and
validation; cached credentials are renewed separately from individual user calls.

## 1. Register the caller and permitted operations

The operator gives each workload its own ServiceAccount and registers its exact
subject. The Gateway chart creates built-in registrations in its release namespace:

| Service | Audience | Permissions |
| --- | --- | --- |
| `workflow-service` | `workbench-api` | `rbac.identity`, `rbac.context`, `rbac.groups`, `case-session.verify` |
| `workflow-service` | `notification` | `notification.templates.read`, `notification.outcomes.read` |
| `case-api` | `workbench-api` | `rbac.identity`, `rbac.context`, `rbac.groups`, `case-session.verify`, `case-results.publish` |

For another microservice, extend Gateway `serviceAuth.clients`. The following is
an illustrative Reporting integration; it does not create a Reporting API or
authorize a new shared Notification intake:

```yaml
serviceAuth:
  clients:
    system:serviceaccount:dev:reporting:
      service: reporting
      grants:
        reports-api:
          - reports.publish
```

The registered `service` becomes the JWT subject. The `grants` map defines exact
audiences and permissions. Subjects, service names and grants are validated;
wildcards, duplicate service names and overriding built-in subjects are refused.
Up to 100 registered subjects, 20 audiences per subject and 20 permissions per
audience are supported. New service names are administrative configuration, not
caller-selected identity claims. Restart Gateway after registration changes.

Receiving APIs enforce permissions and business policy for their routes. Workflow Service task operations use Gateway registration, the required JWT scope and case ownership. See [generic service integration](generic-service-integration.md).
For its user-facing Gateway route, retain `forwardAuthorization: true` and
`m2m: false` so the original Entra token reaches the approved user-validation path.
A registration at the issuer alone never opens the receiving API. A Reporting
token cannot publish Case results unless an operator explicitly grants that
permission and the receiving API's business policy also permits the request.

## 2. Project an exchange-audience workload token

The default token does not have the exchange audience, even where the chart mounts it. Mount an explicit short-lived projection
in the pod using that pod's dedicated account. Example workload fragment:

```yaml
spec:
  serviceAccountName: reporting
  automountServiceAccountToken: false
  containers:
    - name: reporting
      # Retain the existing image, ports, security context and other settings.
      volumeMounts:
        - name: service-workload
          mountPath: /run/secrets/service-workload
          readOnly: true
  volumes:
    - name: service-workload
      projected:
        defaultMode: 0440
        sources:
          - serviceAccountToken:
              path: token
              audience: workbench-service-exchange
              expirationSeconds: 600
```

This is a fragment, not a replacement Deployment. Preserve all existing container,
volume and security settings; the pod's group permissions must allow reading the
projected file. `workbench-service-exchange` must match Gateway's configured
workload audience. Reread the file for each exchange; kubelet rotates the token.

Gateway requires a successful TokenReview, the expected audience and a bound Pod
UID in the verified response. An unbound manually minted ServiceAccount token,
an Entra token, a token from an untrusted cluster or a caller-supplied service
name is not sufficient.

## 3. Exchange it for a service JWT

Use the configured protected Gateway origin and the token read from the projected
file. These endpoints are private service infrastructure; do not add them to a
public Ingress or expose tokens to the browser.

```http
POST /api/service-auth/token
Authorization: Bearer <projected-ServiceAccount-token>
Content-Type: application/json

{"audience":"reports-api","scopes":["reports.publish"]}
```

Successful response, with a placeholder rather than a real token:

```json
{
  "access_token": "<signed-service-JWT>",
  "token_type": "Bearer",
  "expires_in": 60,
  "scope": "reports.publish"
}
```

All requested permissions must be registered for that subject/audience; partial
grants are not issued. Blank, duplicate, oversized or invalid scope requests are
rejected. The exchange authenticates Kubernetes identity before using the registry.

Keep tokens only in bounded application memory, partitioned by audience and scope.
The bundled Java clients cache up to 20 audience/scope combinations and renew
with at least 10 seconds remaining. Validate received tokens against the configured
issuer and JWKS. Do not store tokens in work tables, event payloads or logs.

## 4. Call the intended API

```http
POST /<the-private-endpoint-owned-by-the-target-service>
X-Service-Authorization: Bearer <signed-service-JWT>
Content-Type: application/json

<the-target-service's-own-request-contract>
```

This is the transport pattern, not an existing generic publication endpoint.
Reporting/document result endpoints need separately owned contracts. The existing
Case result route remains Case-specific and retains creator/tenant validation,
durable event receipts, Clear-all deduplication and per-case result ordering.

Existing Gateway private routes and required scopes in JWT mode:

| Route | Operation | Scope |
| --- | --- | --- |
| `POST /api/rbac/internal/workflow` | `action=identity` | `rbac.identity` |
| Same route | `action=context` | `rbac.context` |
| Same route | `action=group` or `groups` | `rbac.groups` |
| Same route | `action=case-session` | `case-session.verify` |
| `POST /api/notifications/internal/case-results` | Existing durable Case result intake | `case-results.publish` |

Identity requests must additionally carry the original Entra user token in
`Authorization`. The `case-session` operation checks exact actor/session ownership,
idle/absolute expiry and revocation without updating idle activity. It remains
mandatory on stable Case snapshot reads. Current data and permissions, not token
claims copied from an earlier login, determine user access.

### Notification Service (`notification`)

The shared Notification service (`notification:8082`) uses the same ADR-025 service
JWT contract (`X-Service-Authorization: Bearer <jwt>`, JOSE type
`workbench-service+jwt`, ES256, public keys at `<gateway>/api/service-auth/jwks.json`)
with audience `notification`:

| Scope | Notification endpoints | Granted to |
| --- | --- | --- |
| `notification.templates.read` | GET template reads (`/api/v1/templates`, `/api/v1/templates/published-page`, `/api/v1/templates/{key}/versions[/{v}]`, other GET template reads) | `workflow-service`, `pif-service` |
| `notification.recipient-groups.read` | `GET /api/v1/recipient-groups[/{key}]` | `pif-service` |
| `notification.outcomes.read` | `POST /api/v1/notifications/outcomes` | `workflow-service` |
| `notification.gateway` | Every `/api/v1/**` path Gateway proxies for signed-in users (template authoring, drafts, `PUT` recipient-groups, deliveries, retry, and the reads above); token subject must be `workbench-api` | `workbench-api` (Gateway) only |
| `notification.send` | `POST /api/v1/notifications` | None currently |
| `notification.read` | `GET /api/v1/notifications/{id}` | None currently |

Notification runs in `off | jwt` mode (default `off`). Callers send
`X-Service-Authorization` only when their own service-auth is in `jwt` mode; in
`shared-key` mode they send no header. Existing in-service user checks (template
authoring access, recovery key on deliveries/retry) remain active, and RabbitMQ
sending (`notification.send.v1`) remains on broker credentials.

## 5. Receiver JWT validation

Fetch keys only from the configured Gateway origin at
`GET /api/service-auth/jwks.json`. Never trust a token's `jku`, embedded `jwk` or
certificate URL. Receivers must check all of the following:

- Signature with a trusted P-256 public key, algorithm exactly `ES256` and known `kid`.
- Header `typ` exactly `workbench-service+jwt`; reject unsupported critical headers.
- Issuer exactly the operator-configured issuer; one exact expected audience.
- Nonempty `sub`, `jti`, `iat`, `nbf` and `exp`; lifetime no longer than 60 seconds.
- Token unexpired, with bounded clock skew for future issued/not-before times.
- Expected caller and endpoint permission in the space-separated `scope` claim.
- Current business/resource policy, request validation and idempotency.

The Gateway additionally checks its current loaded subject/grant registry when
accepting tokens. Other receiving APIs must implement their own caller policy;
signature validity alone is insufficient.

The Source Java `access.ServiceJwt` components implement bounded acquisition,
verification and JWKS caching for Workflow/Case. They can inform another Java
integration but are not an automatically installed cross-language SDK. Their
`verify(header, audience, permission, permittedSubject)` method checks one permitted
caller. Map verification failures to safe 401/403 or availability responses before
executing a command; never fall back to a shared key.

Java clients cache at most four verification keys for 60 seconds and limit refresh
attempts to one per five seconds. Unknown/unavailable keys fail closed. Gateway
can publish the active key plus up to three previous public keys. Neither signing
private material nor user tokens appear in JWKS.

## Gateway and Source configuration

| Component | Setting | Meaning |
| --- | --- | --- |
| All three | `SERVICE_AUTH_MODE` | `shared-key` or `jwt`; invalid mode fails startup |
| Gateway | `SERVICE_JWT_ISSUER` | Stable exact issuer agreed with all receivers |
| Gateway | `SERVICE_JWT_SIGNING_KEY_FILE` | Private P-256 JWK with nonempty `kid` |
| Gateway | `SERVICE_JWT_PREVIOUS_KEYS_FILE` | Optional public-only JWKS for overlap |
| Gateway | `SERVICE_JWT_CLIENTS_FILE` | Subject registry JSON rendered by the chart |
| Gateway | `SERVICE_WORKLOAD_AUDIENCE` | Audience expected in exchanged Kubernetes tokens |
| Gateway | `SERVICE_KUBERNETES_API` | Pinned HTTPS Kubernetes API origin |
| Gateway | `SERVICE_KUBERNETES_CA_FILE` | Trusted cluster CA bundle |
| Gateway | `SERVICE_KUBERNETES_TOKEN_FILE` | Rotating projected token for calling TokenReview |
| Gateway | `SERVICE_JWT_TRANSPORT` | `tls`, or `mesh` only with platform-confirmed equivalent transport protection |
| Source | `SERVICE_AUTH_ISSUER` | Same trusted service-JWT issuer |
| Source | `SERVICE_AUTH_SUBJECT` | This caller's registered service name |
| Source | `SERVICE_AUTH_WORKLOAD_TOKEN_FILE` | Rotating exchange-audience token file |
| Source | `SERVICE_AUTH_GATEWAY_URL` | Configured protected Gateway origin for exchange/JWKS/private calls |
| Source | `SERVICE_AUTH_TRANSPORT` | `tls` by default; explicit `mesh` permits HTTP only where the platform supplies protection |

Both Source services require `WORKBENCH_RBAC_URL` at startup in every authentication mode.
Source Helm `serviceAuth.peerUrl` supplies the protected opposite-service origin:
`CASE_API_URL` for Workflow and `WORKFLOW_SERVICE_URL` for Case. In JWT mode the
chart replaces the legacy peer URL and omits both static key projections.
Gateway JWT mode refuses `BYPASS_AUTH`. User tokens remain independently validated.
Source refuses to send service credentials to a different origin from its
configured Gateway origin. In JWT mode, Workflow Service also validates
`NOTIFICATION_SERVICE_URL` against `SERVICE_AUTH_TRANSPORT` (requiring HTTPS in
`tls` mode, or explicit inclusion in `serviceAuth.httpTest.allowedOrigins` in dev
`insecure-http-test` mode). No redirects are followed for exchange/JWKS/TokenReview.

Helm values expose the corresponding `serviceAuth` map in each dev values file.
Enable only after provisioning the actual issuer, Gateway transport/URL, signing
Secret and Kubernetes API audience. The exchange audience and reviewer API
audience are different purposes: do not assume the actual cluster API audience
equals the example exchange audience.

## Operator provisioning and rollout

1. Confirm namespace, exact subjects, issuer, protected service transport, actual
   Kubernetes API origin/CA/audience and clocks. Do not disable certificate checks.
2. Provision Gateway's dedicated ServiceAccount (chart default `workbench-api`).
   It needs only `create` on `authentication.k8s.io/tokenreviews`, not broad admin.
   The chart can render this ClusterRole/Binding with
   `serviceAuth.createTokenReviewRbac=true`; otherwise the platform owner supplies
   equivalent restricted authorization. The charts also mount the default token.
3. Permit Gateway-to-Kubernetes API egress, service-to-Gateway exchange/JWKS/private
   API traffic and required DNS through actual NetworkPolicy/mesh rules. The
   chart does not invent the cluster API CIDR or change existing platform policy.
4. Provision an approved private signing JWK in Secret `workbench-service-jwt`,
   entry `signing.jwk`, readable only by Gateway through the existing security
   context. An optional previous-public-keys ConfigMap contains `jwks.json`.
5. Release/test the new binaries in explicit shared-key mode first. All existing
   migration gates, overlays, Entra/Graph/LAN/TLS/inbox settings and rollback images
   remain required. This change adds no schema migration.
6. Schedule a coordinated JWT-mode cutover of Gateway, Workflow and Case. Mode
   mismatches fail closed; this implementation does not promise an uninterrupted
   staggered mixed-mode rollout. Retain old Secrets/images/values for rollback.
7. Verify service exchange, private scopes, normal user access and denied users,
   exact session/logout/revocation, operator recovery, background alerts, issuer
   outage, expiry and key rotation. A readiness probe alone proves none of these.

The Gateway includes an operator-only key-generation utility. With an approved
release jar and an existing protected output directory, invoke:

```text
java -Dloader.main=com.workbench.tools.GenerateServiceSigningKey -cp /app/backend.jar org.springframework.boot.loader.launch.PropertiesLauncher /protected-output/signing.jwk
```

This is an example container invocation: supply an approved writable protected
output mount, not the read-only application filesystem. The utility creates a new
file, refuses overwrite, uses owner-only permissions on POSIX and never prints
the key. Apply appropriate Windows ACLs if invoked on Windows. Transfer the file
through the approved Secret process; do not generate a new key on every startup.

Neither `gateway.key` nor `case-api.key` is needed by the migrated JWT call paths
after all three components switch. JWT-mode Source manifests omit both key
mounts. Broker/database/Graph and independent publisher credentials remain
required. Shared-key compatibility still reads the old keys; retain old Secrets
during the rollback window.

## Failure handling and rotation

TokenReview/issuer outage: retain durable pending work and retry with existing
bounded backoff. No service JWT is persisted with the work. Missing workload
proof, unregistered subject, invalid audience/scope, invalid signature or wrong
token type is never an opportunity to use user credentials or shared-key fallback.

Pod deletion prevents further valid exchange once TokenReview reports invalidity.
Already issued service JWTs can remain usable until their 60-second expiry. This
is bounded bearer-token validity, not immediate token revocation at every API.

For rotation, publish the new public key alongside the old before using it for
signing; the optional previous-key file can hold the new public key during this
prepublication phase. After cache refresh, switch the private key and configure
the previous public key for overlap. Retain overlap longer than token/cache
lifetimes and bounded clock skew. Restart all issuer replicas consistently; never
publish private keys. Removing a registration takes effect after Gateway reload
by restart; receiving-service caller revocation is separately owned.

The [full local runtime](runbooks/local-workflow-cases-jwt.md) runs all three Java
applications with real projected ServiceAccount tokens and verified TLS. The
separate `workflow-jwt-lab` remains an isolated fixture. Legacy Compose is retained
for coordinated rollback; do not start old writers beside the active pods. Local
checks do not constitute EKS provisioning. The user confirmed local Cases loads
successfully; that is separate from the machine-level JWT checks.
