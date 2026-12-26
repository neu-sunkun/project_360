# EKS shared-key Workflow/Cases integration

Opt-in ServiceAccount/JWT authentication is implemented separately. See Source
`docs/workflow-cases-service-jwt-consumer-guide.md` for its exact contract,
provisioning and coordinated cutover. The steps below remain shared-key mode.

The Gateway retains Entra user validation, active sessions, current RBAC and its
existing private service key. No new Entra application permission, federation or
service-token configuration is required. No application source changes are part
of this release.

- [ ] Create or verify `workflow-execution-recovery` / `gateway.key` in the
  Gateway's namespace. Its value must match the key mounted in both Source services.
  `executionRecovery.required: true` in `deployment/dev.yaml` makes this mount
  mandatory. The read-only path is `/run/secrets/execution-recovery/gateway.key`.
- [ ] Preserve `workbench-db-credentials`, including `RBAC_MANAGER_PASSWORD` and
  its existing restricted role/grants, Entra tenant/audience/scope/client settings,
  `bypassAuth: null`, and the current one-replica session configuration.
- [ ] Verify private `workbench-api:4000` is reachable from Workflow Service and
  Case API. Keep internal RBAC/intake routes private. Retain gateway user/session
  validation and same-origin request/session-header forwarding.
- [ ] In Source's namespace, create or verify one `workflow-cases-credentials`
  Secret with `WORKFLOW_RABBIT_PASSWORD` for Workflow Service,
  `CASE_EVENTS_RABBIT_PASSWORD` for Case API and their shared `case-api.key`.
  Each broker entry must match its actual EKS broker user. Both Source services
  reference this Secret through `workflowCases.credentialsSecret` and
  `workflowCases.caseSecretName`, selecting their own `passwordKey`. Preserve
  `DB_PASSWORD` in the separate existing `workflow-service-dev-credentials` and
  `case-api-dev-credentials` Secrets; no integration entries need adding there.
  Set both Source `workflowCases.brokerHost` values to the actual EKS endpoint,
  with matching port/TLS/vhost, broker users and permissions. Empty hosts block
  deployment. Keep existing Graph/email credentials separately.
- [ ] Release Gateway first, then gated Source Workflow Service, then gated Source
  Case API (V10 for stable browsing). Preserve rollback images and migration hooks.
- [ ] Sign in, verify Cases paging and ordinary-user case scope, then verify
  logout/revocation denies snapshot reads. Readiness alone is insufficient.

The full Secret table, mount map, broker ACL/topology requirements and acceptance
steps are in the Source repository at `docs/eks-workflow-cases-checklist.md`.
The deploy descriptor still generates only its documented database credentials;
do not add shared keys to independent random-password generation or overwrite
existing Secrets. Source's `deployment/provision-execution-recovery-secret.ps1`
can provision the gateway key from an existing file with an explicit context and
refuses to rotate different existing content. Keep credential values out of Git.

Platform impact: required existing Secret mount and existing private HTTP/broker
integration. No new port, schema, app role, IAM policy or background timer here.
Cluster provisioning and actual signed-in EKS acceptance remain operator steps.
