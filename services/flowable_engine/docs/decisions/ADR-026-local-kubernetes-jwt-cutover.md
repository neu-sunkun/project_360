# ADR-026: Full local Kubernetes deployment for service JWT authentication

Date: 2026-10-27

Status: Implemented and locally deployed on 2026-10-27. All 18 live checks passed;
the user separately confirmed Cases loads successfully. EKS provisioning and
production deployment are unchanged.

## Context

The implementation and isolated authentication lab are complete, but normal local
Compose still runs shared-key applications. The user requested completion of the
local deployment. Real pod-bound ServiceAccount tokens require the applications
to run in Kubernetes. Workbench's existing UI, databases, Redis, two distinct
brokers, credentials, sessions, PIF/export volumes and localhost URLs must survive.

## Decision

Run only Gateway, Workflow Service and Case API in a dedicated local kind cluster,
`workflow-jwt-local`, using their real ServiceAccounts, explicit 600-second token
projections, Gateway TokenReview permission and the existing ES256 JWT contract.
The separate `workflow-jwt-lab` remains an authentication fixture.

Keep the existing Docker infrastructure and UI. Mount the exact existing Docker
PIF/export volume directories into the kind node and then only the Gateway pod;
do not copy application data into a second active store. Discover mountpoints and
non-root file ownership from Docker. Gateway retains that owner. Other app pods
remain non-root with read-only root filesystems, dropped capabilities and `/tmp`.
All deployments use one local replica and Recreate, preventing concurrent Gateway
writers during replacement.

Use local TLS on each application's existing port. Retain the JRE public trust
roots and add the generated local certificate. Gateway alone receives the service
JWT signing private key. Preserve independent publisher/inbox/notification keys;
omit the obsolete execution-recovery/case keys. Local TLS material is separate
from JWT signing material and never belongs in Git.

Thin, non-root Nginx containers keep ports 4000/8080/8081 and existing Docker DNS
aliases, forwarding over certificate-verified TLS to the kind NodePorts. The
frontend/LAN registry and certificates stay in place. Additional host mappings
14000/18080/18081 bind loopback only. These are local integration paths, not EKS
public listeners or production ingress configuration.

Docker Desktop does not publish Compose DNS aliases through Kubernetes DNS.
Generate pod host aliases from the actual existing dependency containers, excluding
the retiring applications. Do not hard-code their addresses in tracked files.
Regenerate this local profile after changing infrastructure containers. This is a
single-machine development integration, not a production network-policy template.
The kind default CNI does not establish production NetworkPolicy enforcement.

Before cutover, build images, validate dependency reachability, run the existing
Source/Gateway migration and common/inbox gates, and save rollback images plus
private pre-stop/final archives of both file volumes. Retain the approved
WorkflowCasesOnly PDPA deferral; keep Gateway's dev-branch guard. Stop the verified
Node/PIF writers and old Java applications before starting new pods. Retain old
containers stopped. Rollback stops all new pods/proxies before restoring the old
Java/Source containers; never restart Node/PIF alongside Java on shared files.

## Alternatives

Compose alone cannot project Kubernetes workload identity. Copying long-lived
tokens or inventing EKS identities would violate the design. Moving the databases,
brokers, UI or PIF files into a fresh stack would introduce unnecessary data and
ownership changes. A token-copying bridge would no longer bind the application to
its actual pod and is not used.

## Consequences and validation

The local cluster becomes an application runtime dependency. Preserve its volumes,
kubeconfig and recorded rollback procedure; deleting it is not a normal shutdown.
Credentials and generated deployment manifests stay under ignored `.local/`.
The email broker's moved configuration paths are an existing dependency failure;
restore only those two expected mounts and start its existing container, preserving
its volume and separation from the in-app broker.

Verify all app readiness/overall health, localhost/UI routing, current service
JWT exchange and peer reads, wrong caller/audience/scope rejection, missing-user
denial and signed-in user/session/resource behavior. Synthetic fixture tokens do
not establish signed-in acceptance. No schema change, new scheduler, credential
fallback, AWS role, EKS rollout or independent service replacement is introduced.
