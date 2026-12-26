# EKS development HTTP service-JWT testing

Updated: 2026-10-28 (Asia/Singapore). Source configuration is prepared; this guide
does not confirm an EKS deployment.

## 1. Use the existing dev.yaml files

The HTTP test configuration now lives directly in the existing three values files.
There is no separate HTTP overlay and no Bitbucket HTTP enablement variable.

| Application | File to update or review |
| --- | --- |
| Gateway | `C:/Projects/WorkflowSystem/DEV/Workbench_API/workbench_gateway_api/deployment/dev.yaml` |
| Workflow Service | `../workflow_service/deployment/dev.yaml` |
| Case API | `../case_api_service/deployment/dev.yaml` |

The snippets below are already applied in these workspaces. When transferring the
change to the release checkout, merge them into the existing YAML mappings.
Do not add a second top-level `serviceAuth` or `api` block, and retain the other
issuer, ServiceAccount, database, broker and credential settings.

### Gateway dev.yaml

In the existing top-level `serviceAuth` block, change `transport` and add
`httpTest.allowedOrigins`:

```yaml
serviceAuth:
  enabled: true
  transport: insecure-http-test
  httpTest:
    allowedOrigins:
      - http://workbench-api:4000
      - http://workflow-service:8080
      - http://case-api:8081
```

In the existing `api.env` block, set the two targets to HTTP:

```yaml
api:
  env:
    MS_WORKFLOW_PLATFORM_BASE_URL: http://workflow-service:8080
    MS_WORKFLOW_PLATFORM_CASES_BASE_URL: http://case-api:8081
```

Keep `serviceAuth.kubernetesApi: https://kubernetes.default.svc`. Application
HTTP testing does not change the TLS connection to the Kubernetes API.

### Workflow Service dev.yaml

In the existing `serviceAuth` block, use these values and retain its other fields:

```yaml
serviceAuth:
  enabled: true
  transport: insecure-http-test
  gatewayUrl: http://workbench-api:4000
  peerUrl: http://case-api:8081
  httpTest:
    allowedOrigins:
      - http://workbench-api:4000
      - http://workflow-service:8080
      - http://case-api:8081
```

Workflow's `peerUrl` points to Case API.

### Case API dev.yaml

In the existing `serviceAuth` block, use these values and retain its other fields:

```yaml
serviceAuth:
  enabled: true
  transport: insecure-http-test
  gatewayUrl: http://workbench-api:4000
  peerUrl: http://workflow-service:8080
  httpTest:
    allowedOrigins:
      - http://workbench-api:4000
      - http://workflow-service:8080
      - http://case-api:8081
```

Case's `peerUrl` points to Workflow Service. The three Service names and ports are
repository settings; verify they match the actual EKS Services and HTTP listeners.
If a target changes, update its URL and the exact allowed origin in each relevant
service's values.

## 2. Remove the obsolete Bitbucket variables

If these were added during the earlier setup, remove them from Repository settings
-> Pipelines -> Repository variables in both Source and Gateway:

- `SERVICE_JWT_HTTP_TEST_ENABLED`
- `SERVICE_JWT_HTTP_TEST_OWNER`
- `SERVICE_JWT_HTTP_TEST_EXPIRES_AT`

The updated pipeline does not read them. No replacement variable is needed.
`serviceAuth.transport: insecure-http-test` in each `dev.yaml` selects the mode.
There is no automatic cutoff; restore TLS by changing those files and redeploying.

The application still receives `SERVICE_JWT_TRANSPORT` in Gateway and
`SERVICE_AUTH_TRANSPORT` in Workflow/Case, plus
`SERVICE_AUTH_HTTP_TEST_NAMESPACE` and `SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS`.
The charts generate these settings from the values and the pod's actual namespace.
Do not add them manually to Bitbucket or duplicate them in `env`.
The old `SERVICE_AUTH_HTTP_TEST_ENABLED` application flag is also removed.

## 3. Include the matching existing application and chart files

The values alone cannot enable this mode on older binaries. Include the application,
test and chart changes below in the corresponding repository releases.
Transport logic and tests have been folded into existing files; the separate
ServiceTransport Java files, HTTP overlays and pipeline helper scripts are removed.

All relative paths in this table are under the named repository root from section 1.

| Repository | Existing file | What the change does |
| --- | --- | --- |
| Gateway | `src/main/java/com/workbench/security/ServiceTokens.java` | Adds namespace/origin checks for HTTP testing while retaining JWT signing/verification |
| Gateway | `src/test/java/com/workbench/security/ServiceTokensTest.java` | Includes transport and authentication regression tests |
| Gateway | `deployment/chart/templates/_helpers.tpl` | Holds HTTP-mode validation and generated environment helpers |
| Gateway | `deployment/chart/templates/api.yaml` | Accepts the explicit test mode and injects the generated settings |
| Source | `../workflow_service/src/main/java/com/uobkh/workflowplatform/access/ServiceJwt.java` | Holds Workflow JWT and transport validation |
| Source | `../workflow_service/src/test/java/com/uobkh/workflowplatform/access/ServiceJwtTest.java` | Includes Workflow transport/authentication tests |
| Source | `../workflow_service/deployment/chart/templates/_helpers.tpl` | Holds Workflow chart validation and environment helpers |
| Source | `../workflow_service/deployment/chart/templates/workflow-service.yaml` | Accepts the test mode and injects Workflow settings |
| Source | `../case_api_service/src/main/java/com/uobkh/caseapi/access/ServiceJwt.java` | Holds Case JWT and transport validation |
| Source | `../case_api_service/src/test/java/com/uobkh/caseapi/access/ServiceJwtTest.java` | Includes Case transport/authentication tests |
| Source | `../case_api_service/deployment/chart/templates/_helpers.tpl` | Holds Case chart validation and environment helpers |
| Source | `../case_api_service/deployment/chart/templates/case-api.yaml` | Accepts the test mode and injects Case settings |
| Both | AWS CodePipeline | Use the corresponding dev values for Helm lint and deployment in the release namespace |

Keep the existing `deployment/dev-deploy.json` values paths. They already select
the corresponding `deployment/dev.yaml`; no additional values-file entry is needed.
The normal pipeline uses that file for both lint and upgrade and retains the
existing migration/preflight hooks. A separate approved deploy tool can use the
same files. Preserve all operator-owned effective overrides; ensure no later
override replaces the intended HTTP transport/URLs.

## 4. Verify the EKS JWT prerequisites

HTTP changes only application transport. The following remain required.

### Gateway deployment/dev.yaml

Check these existing fields under `serviceAuth`:

| YAML path | Required setting or action |
| --- | --- |
| `serviceAuth.issuer` | `workbench-eks-dev`, matching both Source services |
| `serviceAuth.serviceAccountName` | `workbench-api` |
| `serviceAuth.workloadAudience` | `workbench-service-exchange`, matching Source projections |
| `serviceAuth.kubernetesApi` | `https://kubernetes.default.svc`; confirm cluster reachability |
| `serviceAuth.kubernetesAudience` | Actual EKS API audience confirmed by the platform team |
| `serviceAuth.signingSecret` | Existing approved Secret name, currently `workbench-service-jwt` |
| `serviceAuth.createTokenReviewRbac` | Keep `false` when the platform supplies RBAC; select `true` only for an authorised chart-managed role/binding |

The checked-in `kubernetesAudience` value is
`https://kubernetes.default.svc`; it has not been verified against EKS. A string in
YAML is not proof of acceptance. The Kubernetes API audience is separate from the
workload exchange audience.

In namespace `dev`, Secret `workbench-service-jwt` must contain key
`signing.jwk`. Gateway mounts it at `/run/secrets/service-jwt/signing.jwk`.
Preserve an existing signing key. Do not put private JWK contents in YAML or upload
the active local kind signing key.

The namespace ConfigMap `kube-root-ca.crt`, key `ca.crt`, is projected to
`/run/secrets/kubernetes-review/ca.crt`. Gateway continues to use verified
Kubernetes API TLS. The chart renders `workbench-service-jwt-clients`, key
`clients.json`, with built-in exact caller grants. Keep the real 600-second
ServiceAccount projections and restricted TokenReview permission.

### Source service deployment/dev.yaml files

Keep the existing JWT issuer/audience settings and confirm each
`workflowCases.brokerHost`, `brokerPort`, `brokerTls` and
`brokerVirtualHost` against the actual EKS in-app broker.

| Application | YAML credential selector | Secret and data key |
| --- | --- | --- |
| Workflow | `workflowCases.credentialsSecret` / `passwordKey` | `workflow-cases-credentials` / `WORKFLOW_RABBIT_PASSWORD` |
| Case | `workflowCases.credentialsSecret` / `passwordKey` | `workflow-cases-credentials` / `CASE_EVENTS_RABBIT_PASSWORD` |

Keep DB passwords, Graph/Entra settings, exact active sessions, current RBAC and
Case/task authorization. No JWT failure falls back to a shared key.
See [the settings checklist](../eks-service-jwt-settings-checklist.md) for the
remaining identity, Secret and dependency prerequisites; this section supplies
the current HTTP-test origins.

## 5. Release and check using the console

Review the matching Gateway and Source changes before merging/pushing to
`dev`, because the branch automatically deploys. The three existing `dev.yaml`
files now select HTTP testing by default for that dev release. No Bitbucket switch
is involved.

Confirm the intended target: `360-dev-eks`, region `ap-southeast-1`, namespace
`dev`. Release Gateway first, then Source Workflow/Case, retaining migration gates,
approved overlays, rollback images, credentials and storage. Coordinate the window:
calls may fail until all three releases agree.

In EKS Resources -> Workloads -> Deployments, select namespace `dev` and check:

1. The intended new images, available replicas and readiness for all three.
2. Pod Raw view: explicit test transport, exact HTTP origins, and namespace injected
   from `metadata.namespace`.
3. Existing signing Secret reference, projections and Kubernetes API CA mount.
4. Collected logs: the HTTP-test warning and any transport, TokenReview, exchange or
   signature errors. Do not print or share bearer tokens or Secret contents.
5. Signed-in Cases loading, an authorised Workflow action and a denied action with
   test identities. Healthy pods alone are not business acceptance.

A PC browser cannot directly resolve the cluster-only `case-api` hostname.
If `CIRCUIT_OPEN` persists, inspect the first upstream failure.

## 6. Restore HTTPS using the same files

First provision and verify internal HTTPS listeners and each caller's CA trust.
Then edit the same three `dev.yaml` files:

| File | Change |
| --- | --- |
| Gateway | Set `serviceAuth.transport: tls`; set `api.env.MS_WORKFLOW_PLATFORM_BASE_URL: https://workflow-service:8080` and `api.env.MS_WORKFLOW_PLATFORM_CASES_BASE_URL: https://case-api:8081` |
| Workflow | Set `serviceAuth.transport: tls`, `serviceAuth.gatewayUrl: https://workbench-api:4000` and `serviceAuth.peerUrl: https://case-api:8081` |
| Case | Set `serviceAuth.transport: tls`, `serviceAuth.gatewayUrl: https://workbench-api:4000` and `serviceAuth.peerUrl: https://workflow-service:8080` |

Use the actual protected origins if the provisioned endpoints differ. The
`httpTest.allowedOrigins` mapping may then be removed; it is unused in TLS mode.
Update the probes to match the actual HTTPS listeners as part of that TLS release,
and coordinate all three deployments through the existing pipeline gates.

No flag automatically restores TLS. JWTs continue to expire after 60 seconds,
workload projections remain 600 seconds and user-token/session expiry checks remain.
The HTTP test mode itself has no deadline.

## Scope and runtime impact

HTTP exposes workload/service/user tokens and business data and permits malicious
JWKS substitution. Use controlled dev network access and test identities/data;
keep private token/JWKS APIs off public ingress. Exact origins and short token
lifetimes do not replace TLS.

The exception is restricted to actual namespace `dev` and exact HTTP origins.
TLS remains the application's fallback transport when omitted outside the explicit
test configuration; the three dev values now deliberately select HTTP testing.
Kubernetes API TLS, Entra, sessions, RBAC and Case/task guards remain active.

Runtime impact: matching app images and dev configuration replace the three
existing Deployments. No new Secret, schema, dependency, host/port, public endpoint,
worker or resource increase. The active local kind runtime is not changed here.
See [ADR-025](../decisions/ADR-025-workload-service-jwt.md) for the HTTP-test exception.

## Validation of the consolidated files

On 2026-10-28, the exact staged Git-index content was exported and checked separately
from the working tree's independent Spring Boot upgrade. The staged enhancement
uses Gateway's existing Spring Boot 3.5.16 and Source's existing 4.0.2; no dependency
upgrade is required for this enhancement.

Full Java 21 Maven verify and packaging succeeded:

| Application | Tests reported | Skipped | Failures/errors |
| --- | --- | --- | --- |
| Gateway | 105 | 12 | 0 |
| Workflow | 235 | 68 | 0 |
| Case | 88 | 31 | 0 |

The 317 executed tests passed. The 111 skips require external database/broker
fixtures or Docker access that was not supplied to the isolated test containers.
All three actual EKS Dockerfiles built successfully from this staged snapshot.
Non-root/read-only Java runtime checks passed for the built images without
starting the application services.

Thirty-six local Helm render/lint/compatibility/rejection checks passed using only
the existing dev.yaml files, along with both pipeline syntax/reference checks.
Existing migration classes/hooks, service projections and credential references
remain present. No image was pushed, and no cluster or signed-in EKS acceptance
was performed. Confirm the actual EKS API audience, signing Secret, TokenReview
permission and dependency/network connectivity before the coordinated release.
