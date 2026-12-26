# EKS Workflow/Cases deployment checklist

For the implemented opt-in ServiceAccount/JWT replacement, use the separate
[service JWT consumer and operator guide](workflow-cases-service-jwt-consumer-guide.md).
The instructions below describe the existing shared-key mode; do not mix modes
during an unplanned staggered cutover.

This release retains Entra user-token validation, active Workbench sessions,
current RBAC/case visibility and both existing backend shared keys. It does not
require new Entra service app roles, federation or client credentials. The earlier
unfinished service-token replacement is not included.

## Files and required values

| Repository | File | Change |
| --- | --- | --- |
| Source | `../workflow_service/deployment/dev.yaml` | Enable `workflowCases`; configure private gateway URL, broker and Secret references. |
| Source | `../case_api_service/deployment/dev.yaml` | Same integration; Case API uses its own broker user/password. |
| Source | `../workflow_service/deployment/chart/templates/workflow-service.yaml` | Require the gateway key mount for shared-key RBAC lookups. |
| Workbench Java API | `deployment/dev.yaml` and `deployment/chart/templates/api.yaml` | Require the existing gateway key Secret in EKS dev. |

- [ ] Verify `workflowCases.brokerHost` in **both** Source values files identifies
  the actual EKS in-app RabbitMQ endpoint. A configured hostname alone does not
  prove broker users/topology/listener settings; Helm rejects an empty value.
  Local `inbox-rabbitmq` is not evidence of an EKS Service.
- [ ] Confirm `brokerPort`, `brokerTls` and `brokerVirtualHost` on both services.
  The files request TLS on port 5671 and vhost `/`; these are deployment choices,
  not verified cluster settings. Use the real listener and a JVM-trusted server
  certificate with matching hostname; retain certificate verification.
- [ ] Confirm all three services are in the same namespace: the private gateway
  URL is `http://workbench-api:4000`, Workflow is `http://workflow-service:8080`
  and Case API is `http://case-api:8081`. If namespaces differ, use their actual
  service DNS names. Browser requests still use the existing same-origin gateway.
- [ ] Set the Gateway URL in both Source charts using `workflowCases.rbacUrl`
  in shared-key mode or `serviceAuth.gatewayUrl` in JWT mode. The charts supply
  `WORKBENCH_RBAC_URL`, which both services require at startup. Keep
  `workflowCases.enabled: true` for live events, broker settings and read-only
  key/password mounts.
- [ ] Keep gateway `executionRecovery.required: true`, `bypassAuth: null` and
  existing Entra tenant/audience/scope/allowed-client settings. No `SERVICE_AUTH_*`
  settings or new Entra application permission grants are needed.

## Secrets to create or extend

Create these in the **same namespace as their consuming pods**. Reuse existing
Secrets by adding only missing entries; preserve `DB_PASSWORD` and other existing
data. Nothing in this release generates or rotates cloud credentials.

| Secret | Entries | Value/source |
| --- | --- | --- |
| `workflow-execution-recovery` | `gateway.key` | One identical existing backend key shared by Gateway, Workflow Service and Case API. At least 32 characters. This is not an Entra secret or RabbitMQ password. |
| `workflow-cases-credentials` (one shared Secret) | `case-api.key`, `WORKFLOW_RABBIT_PASSWORD`, `CASE_EVENTS_RABBIT_PASSWORD` | Shared Case service key and the separate **in-app broker** passwords for users `workflow-service` and `case-events`. Both services set `workflowCases.credentialsSecret` and `workflowCases.caseSecretName` to this Secret; each selects its own `passwordKey`. |
| `workflow-service-dev-credentials` (existing) | Keep `DB_PASSWORD` | Existing Workflow database password; no integration entries need adding. |
| `case-api-dev-credentials` (existing) | Keep `DB_PASSWORD` | Existing Case database password; no integration entries need adding. |
| `workflow-service-entra` (existing directory integration) | `USER_DIRECTORY_ENTRA_CLIENT_SECRET` | Existing confidential application secret for Graph directory lookup, with its existing approved directory permissions. Retain it; interactive Entra login does not replace this separate credential. |
| `notification-dev-credentials` (existing email integration) | `RABBITMQ_WORKFLOW_PASSWORD` | Existing `workflow-service` password on the **email broker** configured under `rabbitmq`. Do not assume it equals the in-app broker password. |
| `workbench-db-credentials` (existing gateway integration) | `RBAC_MANAGER_PASSWORD` | Existing matching database role passwords. The restricted RBAC manager connection is needed for current case permissions. Preserve its existing provisioning and grants. |

`case-api.key` is a separate, high-entropy backend key, at least 32 characters,
shared only by Workflow Service and Case API. Do not use a broker password or
database password as either service key. Do not include quotes or trailing
newlines as part of the intended credential value. Existing UAM, personal inbox,
publisher and Notification recovery credentials remain separately owned and are
not replaced by these two keys.

Existing local file locations, if an operator explicitly chooses to reuse the
same service keys, are `Source/.local/execution-recovery/gateway.key` and
`Source/.local/execution-recovery/case-api.key`. Never paste their contents into
Git, browser requests, screenshots or terminal output. Local broker password files
under `Source/.local/workflow-cases/` work in EKS only if those exact users/passwords
were provisioned on the selected EKS broker. Do not copy local broker definitions
over an existing cloud broker or rotate existing users implicitly.

The existing gateway provisioning helper accepts an explicit cluster context and
an existing file, and refuses to overwrite a different existing Secret:

```powershell
pwsh -File deployment/provision-execution-recovery-secret.ps1 `
  -Context <actual-context> -Namespace dev `
  -SecretName workflow-execution-recovery `
  -KeyFile .local/execution-recovery/gateway.key
```

Create the shared integration Secret once from protected files containing the
existing intended Case key and the broker users' actual passwords. Run from
`C:\Projects\WorkflowSystem\Source`, selecting
the actual cluster context and namespace (the dev files use `360-dev` / `dev`):

| Entry in `workflow-cases-credentials` | Local source file, relative to Source |
| --- | --- |
| `case-api.key` | `.local/execution-recovery/case-api.key` |
| `WORKFLOW_RABBIT_PASSWORD` | `.local/workflow-cases/workflow.password` |
| `CASE_EVENTS_RABBIT_PASSWORD` | `.local/workflow-cases/case-events.password` |

```powershell
kubectl --context 360-dev -n dev create secret generic workflow-cases-credentials `
  --from-file=case-api.key=.local/execution-recovery/case-api.key `
  --from-file=WORKFLOW_RABBIT_PASSWORD=.local/workflow-cases/workflow.password `
  --from-file=CASE_EVENTS_RABBIT_PASSWORD=.local/workflow-cases/case-events.password
```

This command does not print credential values and refuses to replace an existing
Secret. The files must already contain the intended EKS values; the local broker
passwords work only if those exact user/password pairs were provisioned on the
selected EKS broker. If the key is already deployed in the old Secrets,
use that same value in its file rather than generating a new one. If the shared
Secret already exists, verify it through the approved Secret-management process
instead of overwriting it. Create it before rolling out either service.

Preserve `DB_PASSWORD` and all other data in each existing DB Secret. They remain
separate and need no integration entries with these dev values. Old integration
entries and the earlier `workflow-cases-service-key` Secret can remain during the
rollout/rollback window; do not delete credentials still used by an older release.
Older overlays without `workflowCases.caseSecretName` still read their key from
their configured `workflowCases.credentialsSecret`.
Do not add the shared key to the deploy descriptor's generated `passwords` list:
separate generated values would break matching credentials across services.

## Mounts the charts now supply

| Pod | Read-only file | Secret/key |
| --- | --- | --- |
| Gateway, Workflow Service, Case API | `/run/secrets/execution-recovery/gateway.key` | `workflow-execution-recovery` / `gateway.key` |
| Workflow Service | `/run/secrets/workflow-cases/broker-password` | `workflow-cases-credentials` / `WORKFLOW_RABBIT_PASSWORD` |
| Case API | `/run/secrets/workflow-cases/broker-password` | `workflow-cases-credentials` / `CASE_EVENTS_RABBIT_PASSWORD` |
| Workflow Service, Case API | `/run/secrets/workflow-cases/case-api.key` | `workflow-cases-credentials` / `case-api.key` |

The existing workflow-cases volume projects each service's own broker password
and the shared Case key from one Secret. Mount paths and permissions
remain `0440` under each chart's existing pod security context.
Missing required Secret entries block pod startup; do not make them optional to
work around a failed rollout. Restart through the normal release after changing
credentials; clients can retain startup connections. Coordinate a key rotation
across all consumers separately.

## Broker, network and RBAC prerequisites

- [ ] Provision the in-app broker users `workflow-service` and `case-events` in the
  selected vhost and store their actual passwords in the distinct entries above.
- [ ] Provision durable topic exchange `workflow-changes`, durable queue
  `workflow-changes.cases` and a binding for routing key `workflow.changed`.
  Existing code also creates per-replica exclusive live queues.
- [ ] Apply the existing least-privilege broker permissions from
  `deployment/initialize-workflow-cases.local.ps1` to the intended cloud vhost:
  Workflow configures `workflow-changes`, `workflow-changes.cases` and
  `workflow-changes.live.*`, publishes changes and the existing `workbench-inbox`
  envelope, and reads its live queues. Case API consumes `workflow-changes.cases`
  and configures/reads `workflow-changes.case-live.*`; it cannot publish Workflow
  change events. Preserve unrelated users, queues, messages and email permissions.
- [ ] Permit private Workflow/Case HTTP to Gateway port 4000, mutual Workflow/Case
  HTTP on ports 8080/8081, DNS and the selected broker port. Keep the private
  lookup/internal routes off public ingress; retain network policy/mesh boundaries.
- [ ] Retain HTTPS access to Microsoft signing-key/Graph endpoints and existing
  database connectivity. If broker TLS uses a private CA, provision approved JVM
  trust without disabling TLS/hostname checks.
- [ ] Confirm Gateway's restricted `entra_access` database connection works,
  current tenant/directory/access policy is valid and the test user has enabled
  Workbench/module access. Do not grant blanket roles or bypass freshness checks.
- [ ] Keep one Gateway replica under the existing in-memory session configuration.
  Preserve same-origin session headers, SSE buffering settings and idle/revocation
  checks; no new session store or authentication bypass is introduced.

## Release and acceptance

1. Preserve the previous image tags, Helm values and all runtime overlays. Verify
   Secrets, broker topology, network access and the configured broker hostname before release.
2. Release Gateway first with its required key mount. Preserve existing gateway
   RBAC/session/private lookup behavior and migration gate.
3. Run the existing Workflow migration hook from the release image before replacing
   Workflow Service, then the Case API migration hook before replacing Case API.
   Case stable browsing requires V10; runtime Flyway stays disabled. Migration pod
   labels must not match application Service selectors. Do not replace UI or shared
   Notification/inbox infrastructure as part of these configuration changes.
4. Verify rollout readiness and actual deployed image IDs; check logs for missing
   files, `RBAC_UNAVAILABLE`, authentication failures and broker permission errors
   without printing tokens or credentials.
5. Sign in normally, open Cases, and confirm the stable `/cases/page?...stable=true`
   request succeeds. Test an ordinary creator/approver and an unauthorized user;
   unauthorized case detail/actions must remain denied. Exercise page/Refresh and
   confirm logout/session revocation prevents further snapshot reads. Background
   reconciliation must continue independently of a browser login.
6. On failure, retain the error and rollback through the saved images/values.
   Do not disable Entra, session, case scope or key checks. A healthy readiness probe
   alone is not proof of signed-in case access or live notification delivery.

Platform impact: existing private HTTP and broker traffic, required Secret entries
and read-only mounts, enabled existing bounded outbox/live consumers. No new public
port, Entra registration, IAM permission, timer, database migration or application
dependency is added by this configuration change. The EKS broker endpoint, listener,
certificate trust and cluster policy still need platform-owner confirmation; this
repository update does not prove a live EKS rollout.
