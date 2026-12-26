# Local Workflow/Cases JWT runtime

Updated: 2026-10-27, Asia/Singapore.

## Current deployment

Gateway, Workflow Service and Case API now run in local kind cluster
`workflow-jwt-local`, namespace `workflow-jwt-local`, with
`SERVICE_AUTH_MODE=jwt`. Each application uses its real dedicated ServiceAccount.
Gateway validates pod-bound tokens using TokenReview and signs 60-second ES256
service JWTs. Neither old execution-recovery key is mounted in the new workloads.

The existing Workbench remains at `http://localhost:5173`; LAN HTTPS configuration
is unchanged. Ports 4000, 8080 and 8081 and Docker aliases `backend`/`api`,
`workflow-service` and `case-api` are retained by non-root Nginx routing bridges.
They verify TLS when forwarding to the application pods. The applications also
use verified TLS for their internal calls.

| Application | Local release image | ServiceAccount |
| --- | --- | --- |
| Gateway | `workflow-jwt-local/gateway:dev-20261027-1` | `workbench-api` |
| Workflow | `workflow-jwt-local/workflow-service:dev-20261027-1` | `workflow-service` |
| Case API | `workflow-jwt-local/case-api:dev-20261027-1` | `case-api` |

The original three Java containers and legacy Workbench Node/PIF containers are
retained stopped for rollback. Do not start them while the Kubernetes applications
are active. Gateway's legacy Compose helper now refuses this active configuration
before builds, migrations or replacement.

```mermaid
flowchart LR
    U[Browser] --> UI[Existing Workbench UI and LAN TLS]
    UI --> B[Existing localhost ports and Docker aliases]
    B -->|Verified TLS| G[Gateway pod]
    G -->|User token and session| C[Case API pod]
    G -->|User token and session| W[Workflow pod]
    C <-->|Scoped service JWT| W
    C -->|Own service JWT| G
    W -->|Own service JWT| G
    G -->|TokenReview| K[Local Kubernetes API]
    G --> D[Existing Redis and Workbench databases]
    C --> P[Existing Source PostgreSQL]
    W --> P
    G --> V[Same existing PIF and export volumes]
    W --> E[Existing email broker]
    C --> I[Existing in-app broker]
    W --> I
```

```mermaid
flowchart LR
    U[Browser] --> UI[Existing Workbench UI and LAN TLS]
    UI --> B[Existing localhost ports and Docker aliases]
    B -->|Verified TLS| G[Gateway pod]
    G -->|User token and session| C[Case API pod]
    G -->|User token and session| W[Workflow pod]
    C <-->|Scoped service JWT| W
    C -->|Own service JWT| G
    W -->|Own service JWT| G
    G -->|TokenReview| K[Local Kubernetes API]
    G --> D[Existing Redis and Workbench databases]
    C --> P[Existing Source PostgreSQL]
    W --> P
    G --> V[Same existing PIF and export volumes]
    W --> E[Existing email broker]
    C --> I[Existing in-app broker]
    W --> I
```

## Preserved dependencies and data

Existing PostgreSQL databases, Redis/session data, in-app RabbitMQ, email RabbitMQ,
shared inbox, Notification Service, Mailpit, UI containers, registries and LAN
certificates were retained. No database or business data was imported or reset.
The exact existing Docker volumes `workbench_appshell_pifdata` and
`workbench_appshell_exportdata` are mounted through the kind node into Gateway;
there is no second active copy. Their existing non-root owner is preserved.
All application deployments use one replica and Recreate locally.

Workflow's prior health failure was caused by the existing stopped email broker:
its two configuration file mounts pointed to the old `shared-services/notification`
folder. Those empty file-mount placeholder directories were retained privately,
and the two files were restored byte-for-byte from `services/notification_email_service/rabbitmq`.
The original broker container and persisted volume were started intact. The email
and in-app brokers remain separate; no users, permissions, queues or credentials
were deliberately changed as part of the JWT rollout.

Local dependency host aliases are generated from actual Docker network addresses.
If infrastructure containers are recreated with new addresses, refresh the local
deployment configuration in a coordinated maintenance window. This development
bridge is not the EKS networking or NetworkPolicy configuration.

## Read-only status and verification

Run from `C:/Projects/WorkflowSystem/Source`:

```powershell
kubectl --kubeconfig .local/service-jwt-full/kubeconfig `
  --context kind-workflow-jwt-local -n workflow-jwt-local get deployments,pods
docker compose -p workflow_jwt_local_proxy -f .local/service-jwt-full/proxies.json ps
Invoke-WebRequest http://localhost:4000/ready
Invoke-WebRequest http://localhost:8080/actuator/health
Invoke-WebRequest http://localhost:8081/actuator/health
```

The live authentication checks create temporary probe pods, make bounded read-only
requests/denied authorization checks, then remove those pods. They do not create
cases, approve tasks or execute recovery:

```powershell
./deployment/service-jwt-local/test-full.ps1
```

Windows checkouts may use CRLF line endings. The test helper normalises its
embedded shell source to LF and transfers it as base64 before execution inside
the Linux probe pod. This avoids both `sh: set: illegal option` from a trailing
carriage return and native argument-quoting differences. The transport contains
only the test source, never expanded workload/service token values; tokens stay
inside the probe pod and are not printed. If this error appears with an older
copy, use the updated script and rerun the same command.

On 2026-10-27 all 18 checks passed, including actual Case API → Workflow API catalog
reads using the Case pod's own projected identity, Workflow → Case/Gateway trust,
scoped reconciliation reads, wrong scope/caller/audience rejection, denial of
service-only operator/user authority, public-only JWKS, and preserved localhost
health/asset routes. All three application pods and routing bridges were healthy,
with no pod restarts. The user separately confirmed that Cases loads successfully
after the signed-in acceptance prompt. Approval/recovery commands and every other
module were not exercised as part of that user confirmation.

## Preparing and cutting over a fresh local runtime

`prepare-full.ps1` is for an initial, coordinated preparation. It copies the current
three containers' effective settings and unrelated file credentials privately,
generates separate local TLS/JWT material, reuses the exact data volumes, and
creates new deployments at **zero replicas**. It refuses preparation over active
application replicas. It is not an update command for the current running stack.

`cutover-full.ps1` requires an existing private backup directory and explicit
`-CutoverFromNode -WorkflowCasesOnly`. It retains the Gateway dev-branch guard,
Source migration gates, Gateway common/inbox gates and only the previously
approved PDPA deferral. It archives PIF/export volumes before stopping writers and
again after shutdown. It then starts the pods/bridges and checks APIs plus frontend
assets, refreshing the unchanged frontend's DNS cache. Failed checks stop the new
runtime before restoring the old Java/Source containers; Node/PIF remain stopped.

For normal application updates, keep the current pod templates, ServiceAccounts,
Secrets, projection audiences, TLS, dependency mappings and data mounts. Test/build
only the affected service with a new image tag. Run that service's existing
migration/preflight entrypoint with its current runtime credentials **before**
changing its Deployment image. Update the affected Deployment using Recreate,
verify health and the changed contract, and run `test-full.ps1` where authentication
is affected. Do not use legacy Compose `up` or rerun preparation to downgrade trust.

## Rollback

Private evidence and rollback records live under ignored
`.local/service-jwt-full/`: `before-private.json`, `rollback-images.json`,
`containers-before-cutover.json`, `cutover-complete.json`, `verification.log`, and
the recorded `backups/` directory with archive hashes. Never commit these files;
they include effective credentials or may contain application data.

Rollback images are tagged
`workflow-rollback/{gateway,workflow-service,case-api}:before-full-local-jwt-20261027`.
The current file data remains in the same existing volumes, so do not overwrite it
with an older archive during an ordinary rollback.

Stop the new writers before restoring the retained containers:

```powershell
kubectl --kubeconfig .local/service-jwt-full/kubeconfig `
  --context kind-workflow-jwt-local -n workflow-jwt-local `
  scale deployment workbench-api workflow-service case-api --replicas=0
kubectl --kubeconfig .local/service-jwt-full/kubeconfig `
  --context kind-workflow-jwt-local -n workflow-jwt-local `
  wait pod -l 'app in (workbench-api,workflow-service,case-api)' --for=delete --timeout=120s
docker compose -p workflow_jwt_local_proxy -f .local/service-jwt-full/proxies.json stop
docker start workflow-platform-services-workflow-service-1 workflow-platform-services-case-api-1 workbench_gateway_api-api-1
```

Verify overall health/readiness and frontend routes after rollback. Never restart
the retained Node/PIF writers alongside Java on the shared files. A return to JWT
mode requires the coordinated gates/cutover again. Automatic rollback was exercised
during routing validation; final rollout and all live checks subsequently passed.

Keep Docker Desktop and the application kind cluster available for normal use.
Deleting `workflow-jwt-local` is not a shutdown procedure. The separate
`workflow-jwt-lab` can still be managed as the isolated authentication fixture.

## Platform scope

The local changes add a kind application runtime, private loopback NodePort paths,
local TLS/JWT Secrets, explicit ServiceAccount projections/TokenReview RBAC and
routing bridges. Existing database/broker/UI services were not replaced. EKS,
cloud ingress, AWS roles and cloud rollout remain untouched. See
[ADR-026](../decisions/ADR-026-local-kubernetes-jwt-cutover.md) and the
[functional/technical specification](../workflow-cases-service-jwt-functional-technical-spec.md).
