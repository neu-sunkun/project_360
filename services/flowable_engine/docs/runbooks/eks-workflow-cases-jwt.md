# EKS Workflow/Cases JWT preparation

For the separately authorised dev HTTP exception with manual disablement, use
[HTTP test deployment](eks-workflow-cases-http-test.md) and ADR-025. Normal TLS and
enforced-mesh requirements below remain the protected deployment contract.

Updated: 2026-10-27. Preparation only; no EKS resource has been provisioned or verified.

For the tick-box release procedure, use the
[EKS JWT deployment checklist](../eks-workflow-cases-jwt-deployment-checklist.md).
The [settings checklist](../eks-service-jwt-settings-checklist.md) lists the exact
YAML fields and resources still needed with JWT now selected in the dev values.

## Selected values

The target below records the EKS dev environment for the AWS CodePipeline configuration.

| Item | Selected value | Status |
| --- | --- | --- |
| Cluster / region | `360-dev-eks` / `ap-southeast-1` | Pipeline target |
| Namespace | `dev` | Pipeline target; built-in caller registrations assume the same namespace |
| Service JWT issuer | `workbench-eks-dev` | Filled consistently in the three dev values files |
| Exchange audience | `workbench-service-exchange` | Already configured consistently |
| Gateway ServiceAccount | `workbench-api` | Gateway chart creates it when JWT is enabled |
| Workflow ServiceAccount | `workflow-service` | Existing Source chart resource |
| Case API ServiceAccount | `case-api` | Existing Source chart resource |
| Gateway signing Secret / entry | `workbench-service-jwt` / `signing.jwk` | Dedicated key prepared locally; EKS Secret not created |
| Gateway signing-key mount | `/run/secrets/service-jwt/signing.jwk` | Gateway only |
| Caller registry ConfigMap | `workbench-service-jwt-clients` / `clients.json` | Gateway chart renders the built-in grants |
| Kubernetes API / CA | `https://kubernetes.default.svc` / namespace `kube-root-ca.crt` | Chart configuration; verify against the target cluster |
| Kubernetes API audience | Pending | Not the exchange audience; do not copy the kind value |
| Internal HTTPS origins and certificate trust | Pending | Gateway, Workflow and Case; or separately confirmed enforced mesh protection |
| JWT activation | `enabled: true` in all three dev values | Selected at user request on 2026-10-27; EKS unchanged, deployment blocked by pending settings |

Service JWT issuer is an application identifier. It is separate from both the
Entra issuer and the EKS OIDC issuer. These three issuers need not be equal.
No local kind signing key, TLS certificate or CA should be reused in EKS.

A dedicated P-256 signing key has been generated under the ignored, access-
restricted `Source/.local/service-jwt-eks-dev/signing.jwk`. Its adjacent private
metadata records the intended environment; neither file belongs in Git. This is
not the active local kind key and has not been uploaded to EKS. If EKS already has
a signing Secret, do not replace it with this file without a deliberate rotation.

## Check using the AWS console

1. Select Singapore (`ap-southeast-1`), then Amazon EKS, Clusters, `360-dev-eks`.
2. Open Resources, Workloads, Deployments and select namespace `dev`.
3. Open `workbench-api`, `workflow-service` and `case-api`. Follow their Pods
   links and inspect the running containers; injected sidecars can exist only
   on Pods and need not be in the Deployment template.
4. In Raw view, inspect container names, `serviceAccountName`, ports and only
   relevant transport configuration. `istio-proxy` / `linkerd-proxy` are mesh
   indicators; a TLS reverse proxy may use another name. No sidecar alone proves
   that traffic is unprotected: ambient mesh modes can protect pods without one.
5. In Resources, Networking, Services, inspect each service's port and targetPort.
   A port named `https` or numbered `443` is a clue, not proof of encryption.
6. If Istio is present, inspect available custom resources such as
   `PeerAuthentication` and `DestinationRule`. Evaluate effective mesh-wide,
   namespace and workload rules, including port overrides. `STRICT` requires
   mTLS for its applicable incoming traffic; `PERMISSIVE` also accepts plaintext.
   Verify all three workloads are actually enrolled in the mesh.
7. If custom resources or cluster-wide policies are not visible, ask the platform
   owner to inspect them. Missing read permissions are not proof of absence.

The external browser/load-balancer HTTPS connection does not establish that
Gateway-to-Workflow, Gateway-to-Case, peer calls or exchange/JWKS calls use TLS.

If checking the load-balancer UI, open EC2, Load Balancers, the applicable load
balancer, then its listener and forwarding target group. An ALB HTTPS target
group or NLB TLS target group configures TLS on that particular backend hop.
A front-end TLS listener alone does not establish backend encryption. An NLB TCP
target group is inconclusive: it can carry TLS through to a target, so do not
classify it as plaintext solely from the TCP label. Direct in-cluster calls may
bypass the load balancer entirely and need separate verification.

For an application HTTPS endpoint, confirm the actual TLS listener and server
certificate configuration. A successful request to that exact internal origin
with certificate validation enabled establishes that the endpoint offers TLS;
even an HTTP 401/403 can follow a successful TLS handshake. Verify that the
calling JVM also trusts the certificate and that the real application route uses
that origin. Do not bypass certificate errors or treat a public browser padlock
as evidence for a different private service connection.

The AWS console resource view cannot by itself prove successful TLS handshakes,
trusted certificate chains or the actual Kubernetes API audience. The platform
owner must confirm these before activation. Do not share raw Secret data, tokens
or whole workload manifests that might contain inline credentials.

AWS console reference:
<https://docs.aws.amazon.com/eks/latest/userguide/view-kubernetes-resources.html>.
Istio policy reference:
<https://istio.io/latest/docs/reference/config/security/peer_authentication/>.
Load-balancer references:
<https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-target-groups.html>
and <https://docs.aws.amazon.com/elasticloadbalancing/latest/network/load-balancer-target-groups.html>.

## Optional read-only inventory

From an environment already authorised to reach the cluster API:

```powershell
./deployment/inspect-service-jwt-eks.ps1 -Context '<existing EKS context>' -Namespace dev
```

An explicit context is mandatory; the helper never changes the current context.
Use `-Kubeconfig '<path>'` if the context lives in a separate kubeconfig.
It reads selected workload/service/namespace metadata and mesh policies. It never
requests Secrets, executes inside pods, reads token files, creates resources or
prints complete pod/environment manifests. Unavailable optional reads are listed.
The output is evidence for review, not an automatic assertion of TLS enforcement.

## Complete the pending deployment configuration

Gateway values are in the sibling Gateway repository's `deployment/dev.yaml`.
Source values are `../workflow_service/deployment/dev.yaml` and
`../case_api_service/deployment/dev.yaml`.

1. Confirm the Kubernetes API audience; set Gateway
   `serviceAuth.kubernetesAudience` accordingly.
2. For HTTPS, provision actual internal endpoints and certificate trust. Set both
   Source `serviceAuth.gatewayUrl` values to the protected Gateway origin.
   Workflow `serviceAuth.peerUrl` is the Case origin; Case `serviceAuth.peerUrl`
   is the Workflow origin. Set Gateway's
   `api.env.MS_WORKFLOW_PLATFORM_BASE_URL` and
   `api.env.MS_WORKFLOW_PLATFORM_CASES_BASE_URL` to the matching protected origins.
   The current plain HTTP listeners do not become HTTPS by changing URLs.
3. If an already-enforced mesh is selected instead, confirm coverage of every
   application hop and suitable access policy before setting `transport: mesh`.
   This value permits the deployment model; it does not install a mesh or enable
   encryption. Retain `transport: tls` while the choice remains unresolved.
4. Provision the dedicated signing Secret through the approved process. The
   existing key-generation utility and safe invocation are documented in
   `../workflow-cases-service-jwt-consumer-guide.md`. Keep the key outside Git.
   Do not rotate an existing EKS Secret merely to match a newly generated file.
   When the Secret is confirmed absent, an authorised operator can create it
   from the prepared file, from the Source root:

   ```powershell
   kubectl --context '<verified EKS context>' --namespace dev create secret generic workbench-service-jwt --from-file=signing.jwk=.local/service-jwt-eks-dev/signing.jwk
   ```

   This command is intentionally not an overwrite/apply operation. Run it only
   against the verified target; no command in this guide has been run in EKS.
5. Grant only `create` on `authentication.k8s.io/tokenreviews` to Gateway's
   ServiceAccount. An authorised operator may set
   `serviceAuth.createTokenReviewRbac: true` to render the chart's role/binding;
   otherwise the platform team supplies the equivalent permission separately.
6. Permit the actual Gateway-to-Kubernetes API and service-to-service/DNS paths
   in NetworkPolicy and mesh egress/access rules. This guide does not invent API
   CIDRs or bypass existing platform policies.
7. Keep issuer and exchange audience equal across all three values files, retain
   `workflowCases.enabled: true`, and switch all three authentication modes in
   a coordinated release. Preserve every existing migration gate, Secret, overlay
   and rollback image. Mode mismatches fail closed; no JWT-to-key fallback exists.

Do not add `signing.jwk` to the deploy descriptors' random-password generation.
Do not change Entra, broker, DB, Graph, publisher, feature-channel or inbox
credentials as part of this preparation. Retain old recovery/Case Secrets during
the rollback window; the migrated JWT paths do not mount them after activation.

## Acceptance and runtime impact

Before accepting the cloud cutover, verify real projected workload exchanges,
allowed/denied callers and scopes, all protected hops, issuer/key validation,
normal Entra users, exact session revocation, current Case/task scope and
operator-only recovery. Probe success alone does not establish these properties.

Preparation changes only non-secret values and documentation; it does not change
running containers, ports, data, schema, credentials or the current local runtime.
Activation requires the signing Secret, restricted TokenReview role/binding,
existing ServiceAccounts/projections, protected origins/trust and network rules
listed above. The charts already implement the JWT-specific application wiring.

The charts also reject an invalid transport mode and reject configured plaintext
application URLs in JWT/TLS mode at render time. Gateway rejects the JWT plus
`bypassAuth` combination. Explicit mesh mode permits HTTP application URLs only
because the operator must separately establish mesh protection. These checks
validate configuration syntax; they do not provision or prove TLS in EKS.
