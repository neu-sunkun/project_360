# ADR-025: EKS workload identity and dedicated service JWTs

Date: 2026-10-26

Status: Implemented as an opt-in application/chart capability. EKS provisioning
and authenticated cloud acceptance remain operator work. The full local runtime
now uses JWT mode in kind (2026-10-27, ADR-026); legacy Compose definitions remain
explicit shared-key rollback compatibility.

2026-10-27 configuration amendment: at user request, the three EKS dev values now
select `serviceAuth.enabled: true`. EKS remains unchanged. Missing protected
origins and Kubernetes API audience must be resolved before deployment; chart
validation remains active. See the [settings checklist](../eks-service-jwt-settings-checklist.md).

## Context

The same gateway.key previously authenticated several private caller directions.
We need service-specific identities and permissions, including unattended work,
without changing Entra user, gateway session or Case/task authorization. Other
microservices must be able to use the same exchange without sharing credentials.

## Decision

Gateway validates bound Kubernetes ServiceAccount tokens through TokenReview at
one configured HTTPS Kubernetes API/CA and expected workload audience. An exact
subject registry maps each caller to one service name and allowed audience/scopes.
The private exchange issues 60-second ES256 tokens with a dedicated JWT type and
signing key. Receivers validate issuer, audience, caller, lifetime and endpoint
permission using dedicated public JWKS; user Authorization remains separate.

Private Workflow/Case identity, RBAC, session and Case-result calls use these
tokens in jwt mode. Operator recovery uses a Gateway assertion bound to the user
token hash, actor, exact session and HTTP method/path/query; the receiver also
rechecks the current user's superadmin privilege and active session. Workload
tokens cannot request operator assertions. Direct Case-to-Workflow calls also
use audience/operation-specific JWTs. User and service-owned permissions are
separate; peer recovery requires independently verified current superadmin and
the exact active session. Workflow's service-owned creator projection uses its
own Case API audience and read-only permission. Neither old key is mounted or
read in JWT mode; explicit shared-key compatibility remains for rollback.

Authentication mode is explicit, with no invalid-JWT key fallback. JWT deployment
requires operator-provided issuer, transport, signing key, cluster audience and
TokenReview/network permissions. Preserve runtime migration gates and all
unrelated credentials/overlays. Only Case API adds the BOM-managed JOSE dependency;
Gateway and Workflow already have their required JWT libraries.

## Alternatives

Shared keys remain the explicit compatibility mode. Direct Kubernetes validation
at every receiving API avoids a second issuer but distributes Kubernetes trust and
policy code. Entra workload federation is a managed-issuer alternative requiring
separate Entra trust/API grants; it is not implemented by this change. Existing
UAM host tokens have different audiences and cannot be repurposed.

## EKS development HTTP test exception

On 2026-10-28 the user authorised `insecure-http-test` for EKS development and
requested that the existing three `dev.yaml` files select it directly. It requires
actual namespace `dev` and exact HTTP origins; there is no separate operator
variable or automatic test deadline. It remains active until the values are changed
back and redeployed. Default transport remains TLS for other configurations.
The exception exposes workload/service/user tokens and permits JWKS substitution;
restrict dev network access and use test data. Preserve HTTPS and pinned CA for
Kubernetes TokenReview, JWT expiry/signature/scope checks, Entra, active sessions
and existing authorization. See the HTTP test runbook for release and rollback.

## Consequences

Gateway owns private signing-key custody, caller policy and rotation. Projected
tokens are reread; bounded caches hold only expiring credentials/public keys.
New dependencies are Gateway-to-Kubernetes HTTPS, protected token/JWKS delivery,
a dedicated Gateway account and narrowly scoped TokenReview authorization.
No database schema, new scheduler or public port is introduced. A deleted Pod
cannot exchange its invalid workload token, but already issued service tokens
can remain valid until expiry; immediate application-token revocation is not
promised. Cross-service business authorization and durable idempotency remain
independent of token validity. The isolated kind authentication lab tests real
pod-bound exchange over verified TLS without touching application data. See the
consumer guide and functional/technical specification for wire details and rollout.

Specification: [Workflow/Cases service JWT functional and technical specification](../workflow-cases-service-jwt-functional-technical-spec.md).
