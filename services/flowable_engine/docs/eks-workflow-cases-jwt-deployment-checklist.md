# EKS deployment checklist: Gateway, Workflow and Case service JWTs

Prepared: 2026-10-27, Asia/Singapore.

This checklist deploys the implemented HTTP service-JWT integration. It does not
enable JWT authentication for RabbitMQ reminder/email delivery, replace Entra
user authentication, or deploy the local kind cluster to AWS. No EKS deployment
or cloud acceptance is recorded by this document.

## 1. Current status and release target

- [x] Local Gateway, Workflow and Case run in JWT mode; the local test script's
  18 checks passed after the Windows shell-transport correction.
- [x] Service issuer `workbench-eks-dev` is filled in all three dev values files.
- [x] Exchange audience is `workbench-service-exchange` in all three files.
- [x] All three dev values select `serviceAuth.enabled: true` at user request
  (2026-10-27). This changes repository configuration only. Complete the
  [settings checklist](eks-service-jwt-settings-checklist.md) before deployment.
- [x] A separate EKS preparation signing key exists privately under ignored
  `Source/.local/service-jwt-eks-dev/signing.jwk`; it has not been uploaded.
- [ ] Verify the pipeline target really is the intended environment:
  cluster `360-dev-eks`, region `ap-southeast-1`, namespace `dev`.
- [ ] Record the actual authorised EKS kubeconfig/context. Do not use
  `kind-workflow-jwt-local` or `kind-workflow-jwt-lab` for cloud deployment.
- [ ] Confirm all three releases use namespace `dev`; the built-in subject
  registry uses the Gateway release namespace. Different namespaces require
  reviewing the exact subject registrations and charts before rollout.
- [ ] Record operator, maintenance window, image tags/digests, current Helm
  revisions and rollback values/images for all three applications.

Checked items above are local/repository preparation only. All cloud tasks remain
unchecked until verified against EKS and recorded by the operator.

## 2. Resolve the two activation blockers

### Kubernetes API audience

- [ ] Platform owner confirms the audience accepted by the actual Kubernetes API
  for Gateway's projected reviewer token.
- [ ] Fill Gateway `serviceAuth.kubernetesAudience` with that confirmed value.
- [ ] Verify Gateway can reach the pinned Kubernetes API over HTTPS and trusts its
  CA from the namespace's `kube-root-ca.crt` ConfigMap.

The reviewer audience is not the exchange audience, the Entra API audience or the
EKS OIDC issuer. Do not copy the local kind audience or assume an AWS STS audience
is suitable for Kubernetes API authentication.

### Protected internal connections

- [ ] Choose and provision verified internal HTTPS, or confirm an existing mesh
  enforces the required protection for every relevant hop.
- [ ] Record the protected Gateway, Workflow and Case origins and the corresponding
  listener/target ports. A public Workbench HTTPS URL is insufficient evidence.
- [ ] Verify certificate hostname/chain validation from the calling JVM. Supply
  approved trust material where necessary; do not disable certificate checks.
- [ ] For a mesh, verify workload enrolment, effective policies and port overrides.
  Sidecar presence, a port named `https`, or permissive mTLS is insufficient proof.
- [ ] Keep `transport: tls` for HTTPS. Select `transport: mesh` only after the
  platform confirms protection; that setting does not install or activate a mesh.
- [ ] Verify Gateway-to-Workflow/Case, Workflow-to-Case, Case-to-Workflow and both
  Source services' exchange/JWKS/private Gateway calls use the protected routes.

The checked-in application listeners/URLs are not automatically converted to TLS
by setting `serviceAuth.enabled: true`.

## 3. Provision or verify resources

| Resource | Name / entry | Required action |
| --- | --- | --- |
| Gateway signing Secret | `workbench-service-jwt` / `signing.jwk` | Operator provisions once; Gateway only |
| Gateway ServiceAccount | `workbench-api` | JWT-enabled Gateway chart renders it |
| Workflow ServiceAccount | `workflow-service` | Existing Source chart renders it |
| Case ServiceAccount | `case-api` | Existing Source chart renders it |
| Subject/grant ConfigMap | `workbench-service-jwt-clients` / `clients.json` | JWT-enabled Gateway chart renders built-in policies |
| Cluster CA ConfigMap | `kube-root-ca.crt` / `ca.crt` | Verify it exists and corresponds to the pinned API |
| TokenReview ClusterRole/Binding | Names derived from namespace and release | Platform grants the restricted permission, or authorised chart creation |
| Previous public keys, optional | Operator-selected ConfigMap / `jwks.json` | Rotation only; public keys only |
| TLS/trust resources | Names depend on the confirmed transport design | Platform provisions and mounts through the approved mechanism |

- [ ] Check whether `workbench-service-jwt` already exists. Preserve an existing
  key; using the newly prepared file to replace it would be a separate rotation.
- [ ] If absent, provision the prepared dedicated EKS key through the approved
  Secret process. Never upload the active local kind key or commit private keys.
- [ ] Ensure only Gateway mounts the signing private key at
  `/run/secrets/service-jwt/signing.jwk`; receivers obtain public JWKS automatically.
- [ ] Keep the same signing material, issuer and registry across Gateway replicas.
- [ ] Gateway ServiceAccount can only `create` resources
  `tokenreviews` in API group `authentication.k8s.io` for this integration; do not
  substitute cluster-admin access.
- [ ] Set `serviceAuth.createTokenReviewRbac: true` only when the release operator
  may create that role/binding. Otherwise provision it separately and keep false.
- [ ] Verify explicit rotating workload/reviewer token projections and read
  permissions. Charts request 600 seconds; the charts also mount the default token, which does not replace them.
- [ ] Verify exact registered subjects `system:serviceaccount:dev:workflow-service`
  and `system:serviceaccount:dev:case-api`, with the built-in audiences/scopes.
  No wildcard grants or `case.recover.service` permission are needed.
- [ ] Permit required DNS, Gateway-to-Kubernetes API and application connections
  through the actual NetworkPolicy/mesh rules. Do not expose exchange/private API
  routes through a public ingress.

Do not add `signing.jwk` to random-password generation in deploy descriptors.
Never copy or print projected workload tokens; Kubernetes creates/rotates them.

## 4. Preserve existing dependencies and credentials

- [ ] Keep Gateway/Source Entra tenant, API audiences, delegated scope, allowed
  clients, Graph configuration, exact sessions and current RBAC integration.
  Gateway JWT mode must not use `BYPASS_AUTH`.
- [ ] Keep `workflowCases.enabled: true` in both Source services.
- [ ] Preserve Workflow/Case `DB_PASSWORD`, Gateway database credentials including
  `RBAC_MANAGER_PASSWORD`, Graph, SMTP, inbox/publisher and independent recovery
  credentials. JWT replaces none of these.
- [ ] Verify the actual in-app broker host, port, TLS/trust, vhost and users;
  a hostname already in values is not cloud proof. Preserve
  `workflow-cases-credentials/WORKFLOW_RABBIT_PASSWORD` and
  `workflow-cases-credentials/CASE_EVENTS_RABBIT_PASSWORD`.
- [ ] Preserve the separate email broker/credentials used by reminder delivery.
  RabbitMQ OAuth/JWT migration is not part of this release.
- [ ] Retain `workflow-execution-recovery/gateway.key` and the existing
  `case-api.key` Secret entry for shared-key compatibility and rollback. Migrated
  JWT-mode charts omit their mounts; do not delete their Secrets during cutover.
- [ ] Check the current Gateway image's extracted-feature dependencies before
  replacing it: Client 360, Master Search, PDPA, RWS and shared export, their URLs,
  configuration, `workbench-feature-services/channel.key`, storage and readiness.
  That feature-channel mount is retained in both authentication modes. If these
  releases are not ready, reconcile the release scope before shipping the Gateway
  image; do not assume JWT work makes those dependencies optional. See the
  Gateway repository's `docs/service-extraction.md`.
- [ ] Preserve all effective overlays, certificates, session storage, resource
  limits, replica counts and persistent data. Do not run duplicate PIF/export
  writers or use a new empty volume in place of existing storage.

## 5. Fill the deployment values that the release actually uses

| Component | Values file | JWT settings to verify |
| --- | --- | --- |
| Gateway | Gateway repository `deployment/dev.yaml` | `serviceAuth.enabled`, `issuer`, `transport`, `serviceAccountName`, `workloadAudience`, `kubernetesApi`, `kubernetesAudience`, `signingSecret`, RBAC creation choice |
| Workflow | `../workflow_service/deployment/dev.yaml` | `serviceAuth.enabled`, `issuer`, `transport`, `workloadAudience`, `gatewayUrl`, `peerUrl` pointing to Case |
| Case | `../case_api_service/deployment/dev.yaml` | `serviceAuth.enabled`, `issuer`, `transport`, `workloadAudience`, `gatewayUrl`, `peerUrl` pointing to Workflow |

- [ ] Keep the exact issuer `workbench-eks-dev` and exchange audience
  `workbench-service-exchange` consistent across all three.
- [ ] Set both Source `gatewayUrl` values to the confirmed protected Gateway origin.
- [ ] Set Workflow `peerUrl` to the protected Case origin and Case `peerUrl` to the
  protected Workflow origin.
- [ ] Set Gateway `api.env.MS_WORKFLOW_PLATFORM_BASE_URL` and
  `api.env.MS_WORKFLOW_PLATFORM_CASES_BASE_URL` to their protected origins too.
- [ ] Put approved changes in the effective values used by the release process.
  The Source pipeline reads each descriptor's `values` file and passes it to Helm;
  an extra overlay file has no effect unless the actual invocation includes it.
- [ ] Complete and verify all prerequisites before deploying the checked-in
  `enabled: true` values. Coordinate activation across all three applications.
  JWT failures never fall back to a key.

## 6. Build, review and prepare rollback

- [ ] Include the complete Source and Gateway implementation in the intended
  release revisions, including new JWT classes, tests and Gateway
  `deployment/chart/templates/service-auth.yaml`. Resolve conflicts and verify
  no private material enters Git or a build context.
- [ ] Run each application's Java 21 clean build/tests and review skipped
  integration tests. Use disposable test databases, never live business data.
- [ ] Build/push all three approved release images to the environment's registry
  using existing deployment Dockerfiles and release tooling. Record immutable
  tags/digests; do not use the local kind images as cloud release evidence.
- [ ] Helm lint/render each chart with actual intended non-secret release values.
  Review env entries, feature-channel mount, ServiceAccounts, projections, Secret
  names, scopes, TLS/trust and migration hooks. Synthetic lint success is not EKS
  transport or permission verification.
- [ ] Save current Helm revisions, image digests, effective values and resource
  references privately. Retain shared-key Secrets/images for rollback.
- [ ] Confirm backups and any required storage/writer cutover precautions. This
  authentication change adds no schema, but selected release images can contain
  other unapplied migrations that still require their existing gates.

## 7. Release in a coordinated maintenance window

- [ ] Prevent independent automatic deploys from interleaving the mode switch.
  The pipeline's normal per-service ordering is not a cross-repository JWT
  transaction. This implementation does not promise zero-downtime mixed modes.
- [ ] If not already deployed, release/test the new binaries first in explicit
  shared-key mode with their dependencies and rollback resources intact. This
  requires an explicit `serviceAuth.enabled: false` override for all three;
  the checked-in dev values now select JWT.
- [ ] Confirm required migration/preflight gates from the selected images pass:

  | Component | Existing migration hook |
  | --- | --- |
  | Gateway | `deployment/chart/templates/migrate-workflow-watches.yaml` |
  | Workflow | `../workflow_service/deployment/chart/templates/migrate-application.yaml` |
  | Case | `../case_api_service/deployment/chart/templates/migration.yaml` |

- [ ] Preserve the environment's common, inbox and database permission gates,
  migration validation and TLS checks. Keep the required `WORKBENCH_RBAC_URL`
  configured for both Source services.
- [ ] Drain/control affected user commands and private background work using the
  operator-approved maintenance procedure, preserving durable queued/outbox work.
- [ ] Apply the coordinated JWT values/images for all three releases. Bring up
  Gateway's issuer first, then the matching Source workloads within the window;
  expect affected private calls to be unavailable until all three agree.
- [ ] Wait for all releases and required hooks, then confirm the running
  containers' effective `SERVICE_AUTH_MODE=jwt`. An env entry can come from
  `envFrom`, so a missing inline entry is not proof that the mode is absent.
- [ ] Verify mounts, token renewal, protected connectivity and permissions before
  restoring normal traffic/background operation. Keep issuer/key/registry
  configuration consistent across replicas.

## 8. Cloud acceptance: userless and signed-in paths

Use approved, bounded test fixtures. Never print JWTs, keys or customer records.

- [ ] A real pod-bound Case workload token exchanges successfully for an allowed
  Workflow audience/scope; the permitted private catalogue read succeeds.
- [ ] A Workflow service JWT authenticates to the allowed Case creator projection
  and private Gateway lookup. A deliberately nonexistent Case can return 404
  after authentication; distinguish this from 401/403.
- [ ] Missing/expired/invalid token, wrong caller/audience/scope and unregistered
  ServiceAccount fail before business execution. Legacy-key-only access to
  migrated private JWT endpoints is rejected.
- [ ] Service JWT alone cannot access user-only routes or perform operator recovery.
- [ ] Exchange/JWKS/private calls validate protected transport. JWKS contains public
  keys only. Token rotation/expiry and issuer outages behave as designed; durable
  work retries without persisting access tokens.
- [ ] Sign in through real Entra. Cases list/detail and permitted task reads/actions
  work for approved fixtures; other users' inaccessible Cases remain inaccessible.
- [ ] Logout/revocation/expiry denies the exact old session. Verify current RBAC
  changes and ordinary-versus-superadmin boundaries still apply.
- [ ] Verify operator recovery only in an approved scenario with a real authorised
  operator; do not execute a production retry merely as an authentication probe.
- [ ] Verify personal result alerts/inbox/SSE and ordinary reminder/email delivery
  through their existing channels; confirm unrelated feature APIs still work.
- [ ] Record post-release readiness, logs without credential values, restarts,
  migration outcomes and user acceptance. Health alone is insufficient evidence.

The local `deployment/service-jwt-local/test-full.ps1` refuses non-local clusters
and creates kind-specific probe resources. Do not remove that guard or point it
at EKS. Use separately reviewed cloud probes with real EKS context, CA, origins
and appropriate workload identities. `deployment/inspect-service-jwt-eks.ps1` is
read-only inventory; it is not an end-to-end authentication test.

## 9. Rollback and handover

- [ ] Agree rollback triggers and responsible operator before activation.
- [ ] For a failed JWT cutover, coordinate Gateway, Workflow and Case back to
  their saved compatible modes/values/images. A Helm rollback of only one
  component can leave the others unable to authenticate.
- [ ] Confirm legacy keys are still present/readable for shared-key rollback and
  preserve unrelated TLS, broker, DB, Graph, inbox and storage configuration.
- [ ] Restore application traffic only after compatible private calls and user
  checks pass. Avoid duplicate background/storage writers.
- [ ] Do not reverse applied migrations blindly or delete durable work, queues,
  volumes, Secrets or the namespace as rollback steps.
- [ ] Handover signing-key custody/backup, rotation, caller-grant changes,
  monitoring and the known bounded JWT revocation behaviour. Record cloud
  acceptance and outstanding risks separately from local test results.

## References

- [EKS preparation, UI checks and pending values](runbooks/eks-workflow-cases-jwt.md)
- [JWT consumer/operator contract](workflow-cases-service-jwt-consumer-guide.md)
- [Functional/technical specification](workflow-cases-service-jwt-functional-technical-spec.md)
- [Local runtime and verification](runbooks/local-workflow-cases-jwt.md)
- [Existing shared-key baseline and unrelated credentials](eks-workflow-cases-checklist.md)

This is a documentation-only change with no platform impact. Executing the
checklist later requires the cloud resources, transport, permissions and release
coordination explicitly listed above; no cluster has been changed by creating it.
