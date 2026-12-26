# EKS service JWT: settings to complete

The existing three dev.yaml files now select development-only insecure-http-test
directly, with no separate overlay or Bitbucket switch. This is documented in
[the HTTP test runbook](runbooks/eks-workflow-cases-http-test.md). It retains the
signing, identity, audience, TokenReview and authorization prerequisites here;
it does not establish protected-transport acceptance. The HTTPS steps below describe
the work needed to restore protected transport after testing.

Updated: 2026-10-28, Asia/Singapore.

Gateway, Workflow Service and Case API dev values now set
`serviceAuth.enabled: true`. This selects JWT for the next deployment; **EKS has
not been changed**. The values can render the HTTP test profile, but actual EKS
audience, signing Secret, TokenReview and network prerequisites still need operator
verification before deployment.

## 1. Fill the pending YAML settings

Paths below are relative to the named repository. Supply actual confirmed EKS
origins, including the correct listener ports. Do not copy local kind URLs.

| Repository / file | YAML field | What to set |
| --- | --- | --- |
| Gateway: `deployment/dev.yaml` | `serviceAuth.kubernetesAudience` | Confirm the actual EKS API audience; the configured `https://kubernetes.default.svc` string is not live verification |
| Gateway: `deployment/dev.yaml` | `api.env.MS_WORKFLOW_PLATFORM_BASE_URL` | Protected HTTPS Workflow Service origin; currently `http://workflow-service:8080` |
| Gateway: `deployment/dev.yaml` | `api.env.MS_WORKFLOW_PLATFORM_CASES_BASE_URL` | Protected HTTPS Case API origin; currently `http://case-api:8081` |
| Source: `../workflow_service/deployment/dev.yaml` | `serviceAuth.gatewayUrl` | Protected HTTPS Gateway origin after testing; currently `http://workbench-api:4000` |
| Source: `../workflow_service/deployment/dev.yaml` | `serviceAuth.peerUrl` | Protected Case API origin after testing; currently `http://case-api:8081` |
| Source: `../case_api_service/deployment/dev.yaml` | `serviceAuth.gatewayUrl` | Protected Gateway origin after testing; currently `http://workbench-api:4000` |
| Source: `../case_api_service/deployment/dev.yaml` | `serviceAuth.peerUrl` | Protected Workflow origin after testing; currently `http://workflow-service:8080` |

- [ ] Obtain the Kubernetes API audience from the platform owner and verify it
  against the target cluster. It is separate from `workbench-service-exchange`,
  the Entra API audience and the EKS OIDC issuer. Do not assume an AWS STS audience.
- [ ] Provision the HTTPS listeners/routes and certificate trust, then fill all
  six application origin fields above. Verify hostname and chain validation from
  each calling JVM. A browser-facing HTTPS endpoint alone does not protect these hops.
- [ ] Keep `serviceAuth.transport: tls` in all three files for HTTPS. If the
  platform instead confirms an enforced service mesh, use `mesh` consistently
  with its approved protected routes. This setting does not install TLS or a mesh.
- [ ] Verify the effective release values include these settings. A separate
  overlay only takes effect when the pipeline's actual Helm invocation uses it.

## 2. Keep these selected values consistent

| Setting | Selected value |
| --- | --- |
| `serviceAuth.enabled` | `true` in all three dev values |
| `serviceAuth.issuer` | `workbench-eks-dev` in all three |
| `serviceAuth.workloadAudience` | `workbench-service-exchange` in all three |
| Gateway `serviceAuth.kubernetesApi` | `https://kubernetes.default.svc`; verify API reachability and CA |
| Gateway `serviceAuth.serviceAccountName` | `workbench-api` |
| Workflow / Case ServiceAccounts | `workflow-service` / `case-api` |
| Gateway `serviceAuth.signingSecret` | `workbench-service-jwt` |
| Source `workflowCases.enabled` | `true` in both services |

The pipeline target is `360-dev-eks`, region `ap-southeast-1`, namespace `dev`.
This is repository configuration; confirm it is the intended live environment.
The service issuer is an application identifier, separate from Entra and Kubernetes issuers.

## 3. Provision or verify EKS resources

- [ ] **Signing Secret:** namespace `dev`, Secret `workbench-service-jwt`, entry
  `signing.jwk`. It contains the dedicated ES256/P-256 private JWK and is mounted
  only in Gateway at `/run/secrets/service-jwt/signing.jwk`.
- [ ] Check whether that Secret already exists before creating anything. A
  separate EKS key is prepared privately at
  `C:/Projects/WorkflowSystem/Source/.local/service-jwt-eks-dev/signing.jwk`.
  Use the approved Secret provisioning process if the Secret is absent. Preserve
  an existing key unless performing an explicit coordinated rotation. Never upload
  the active local kind key or add private keys to Git.
- [ ] **ServiceAccounts:** deploy the chart resources for `workbench-api`,
  `workflow-service` and `case-api`. The charts mount the default token as well as
  the explicit rotating token projections; keep the projections. Charts request 600-second projections;
  Kubernetes supplies the token values. No manually created token Secret is needed.
- [ ] **TokenReview permission:** grant Gateway's ServiceAccount `create` on
  `tokenreviews` in API group `authentication.k8s.io`, using a restricted
  ClusterRole and binding. Gateway currently has
  `serviceAuth.createTokenReviewRbac: false`, so the platform must provision this.
  Alternatively, set it to `true` only when the release operator is authorised
  to let the chart create the role and binding. Workflow and Case need no
  TokenReview permission.
- [ ] **Cluster CA:** verify namespace ConfigMap `kube-root-ca.crt`, entry
  `ca.crt`, matches the configured Kubernetes API and is readable by Gateway.
- [ ] **Caller registry:** the Gateway chart creates ConfigMap
  `workbench-service-jwt-clients`, entry `clients.json`, with the exact built-in
  `system:serviceaccount:dev:workflow-service` and
  `system:serviceaccount:dev:case-api` grants. No manual registry is needed for
  these two. Additional microservices require explicit registrations under
  Gateway `serviceAuth.clients` and receiver permission checks; avoid wildcards.
- [ ] **Network and TLS:** allow required DNS, Gateway-to-Kubernetes API and
  protected Gateway/Workflow/Case connections. Provide the approved certificates,
  trust material, listener configuration and policies through platform deployment
  configuration. The application charts do not create the internal TLS infrastructure.
  Keep exchange/private API routes off public ingress.

Only Gateway stores the signing private key. Receiving services retrieve public
verification keys from Gateway's JWKS endpoint over the protected connection.
Leave `previousKeysConfigMap` empty for an initial setup; it is for public-key
rotation overlap when needed.

## 4. Preserve existing dependencies and coordinate deployment

- [ ] Preserve Entra tenant/audiences/scopes/allowed clients, Graph credentials,
  exact active sessions, current RBAC and Case/task checks. Keep Gateway
  `bypassAuth` disabled. A service JWT grants only the registered service permissions.
- [ ] Preserve database passwords, inbox/publisher credentials and independent
  feature-service `workbench-feature-services/channel.key`. Keep the
  `workflow-cases-credentials` broker entries `WORKFLOW_RABBIT_PASSWORD` and
  `CASE_EVENTS_RABBIT_PASSWORD`, and verify the actual broker endpoints/users/TLS.
  Keep old `gateway.key` / `case-api.key` Secrets for coordinated rollback;
  JWT mode omits their Workflow/Cases trust mounts.
- [ ] Build and test all three matching application images. Complete existing
  database migration/preflight gates and retain all effective deployment overlays.
- [ ] Render the completed Helm values and inspect service identities, mounts,
  grants and URLs. Synthetic validation values are not EKS settings or acceptance.
- [ ] Agree a coordinated cutover and rollback across all three services; mixed
  authentication modes can break calls. If prestaging binaries in shared-key mode,
  explicitly override `serviceAuth.enabled: false` for all three releases.
- [ ] After cloud deployment, verify exchange/JWKS, allowed and denied private
  calls, session revocation, signed-in Cases/Workflow and required business flows.
  Record actual EKS evidence separately from local checks.

This change uses JWT for the implemented HTTP service authentication. Reminder
delivery through RabbitMQ still uses broker credentials; it has not been migrated to JWT.

See the [full deployment checklist](eks-workflow-cases-jwt-deployment-checklist.md)
for migration hooks, acceptance and rollback, the
[EKS runbook](runbooks/eks-workflow-cases-jwt.md) for UI inspection, and the
[consumer guide](workflow-cases-service-jwt-consumer-guide.md) for additional services.
