# Local Development

2026-10-23: Case API serving Flyway is also disabled. Build and run
`com.uobkh.caseapi.tools.MigrateApplication` from its jar before serving startup
or replacement. For existing stacks retain every saved Compose overlay on all
commands; the base-only examples below describe fresh base setups.

2026-10-15: Workflow Service application Flyway no longer runs on serving startup. Follow the gated migration/release commands in [dependency review](workflow-dependency-review.md) before starting/replacing it. The active UI/API checkouts are DEV/Workbench/workbench_appshell and DEV/Workbench_API/workbench_gateway_api; older Node checkout commands below are historical. Preserve the existing Compose publisher/recovery overrides and use the guarded DEV helpers for local replacements.

## Docker Compose (recommended)

Prerequisites: Docker Desktop and Docker Compose.
Both services require Workbench RBAC. The base Compose file supplies
`WORKBENCH_RBAC_URL`, defaulting to `http://host.docker.internal:4000`.
Run the Workbench Gateway with Entra configured and provide
`.local/execution-recovery/{gateway,case-api}.key` for the shared-key setup.
Keep the `Source` and `UI\workbench_appshell_360_client_shell` checkouts under the same
`C:\Projects\WorkflowSystem` parent. Start the API stack first; it creates
the shared Docker network. Then start Workbench:

```powershell
Set-Location C:\Projects\project_360\services\flowable_engine
docker volume create workflow-platform_workflow-postgres-data
docker compose up -d workflow-postgres
docker compose build workflow-service case-api
docker compose run --rm --no-deps --entrypoint java workflow-service '-Dloader.main=com.uobkh.workflowplatform.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose run --rm --no-deps --entrypoint java case-api '-Dloader.main=com.uobkh.caseapi.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose up -d workflow-service case-api

Set-Location C:\Projects\WorkflowSystem\UI\workbench_appshell_360_client_shell
docker compose up --build -d
docker compose ps
```

Default endpoints:

- Workflow Editor: `http://localhost:5173/workflow/workflows`
- Workflow Swagger: `http://localhost:8080/swagger-ui.html`
- Case Swagger: `http://localhost:8081/swagger-ui.html`
- Workflow Service: `http://localhost:8080`
- Case API: `http://localhost:8081`
- Health: `http://localhost:8080/actuator/health` and `http://localhost:8081/actuator/health`
- PostgreSQL: `localhost:5433`, database `workflow_platform`

Local Workbench settings are in `backend/.env` and `frontend/.env` in its
checkout. Source Compose runs `workflow-postgres` alongside the two Java APIs
and reuses the external volume `workflow-platform_workflow-postgres-data`.
Only Workbench's gateway joins the Source stack's
`workflow-platform-integration` network.

```powershell
Set-Location C:\Projects\project_360\services\flowable_engine
docker compose logs -f workflow-service
docker compose logs -f case-api
Set-Location C:\Projects\WorkflowSystem\UI\workbench_appshell_360_client_shell
docker compose down
Set-Location C:\Projects\project_360\services\flowable_engine
docker compose down
```

The Source PostgreSQL volume is external to Compose and remains after `down`.
Do not manually remove it unless deleting definitions and history is intended.

## Backend development

Java 21 and Maven 3.9+ are required for native backend commands. Start PostgreSQL
through Compose and export matching database variables if needed. For native
startup in shared-key mode, run the Workbench Gateway and point
`EXECUTION_RECOVERY_GATEWAY_KEY_FILE` and `EXECUTION_RECOVERY_CASE_KEY_FILE` to
the matching local key files before starting either service.

```powershell
Set-Location C:\Projects\project_360\services\flowable_engine
mvn -f ../workflow_service/pom.xml -B -ntp clean verify
mvn -f ../case_api_service/pom.xml -B -ntp clean verify
```

In the Workflow Service terminal, export the Entra settings used to verify user
tokens on task, delegation and approval-group routes.

- `DELEGATION_ENTRA_TENANT_ID`
- `DELEGATION_ENTRA_AUDIENCE`
- `DELEGATION_ENTRA_SCOPE`
- `DELEGATION_ENTRA_ALLOWED_CLIENT_IDS`
- `DELEGATION_ENTRA_TOKEN_VERSIONS`
- `DELEGATION_ENTRA_V1_AUDIENCE`

For delegation routes, also set `DELEGATION_ENABLED=true` and
`DELEGATION_AUTH_MODE=entra`.

```powershell
Set-Location C:\Projects\project_360\services\flowable_engine
$env:WORKBENCH_RBAC_URL = "http://localhost:4000"
$env:EXECUTION_RECOVERY_GATEWAY_KEY_FILE = (Resolve-Path .local/execution-recovery/gateway.key).Path
$env:EXECUTION_RECOVERY_CASE_KEY_FILE = (Resolve-Path .local/execution-recovery/case-api.key).Path
Set-Location ../workflow_service
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

Open a separate terminal for Case API.

```powershell
Set-Location C:\Projects\project_360\services\flowable_engine
$env:WORKBENCH_RBAC_URL = "http://localhost:4000"
$env:EXECUTION_RECOVERY_GATEWAY_KEY_FILE = (Resolve-Path .local/execution-recovery/gateway.key).Path
$env:EXECUTION_RECOVERY_CASE_KEY_FILE = (Resolve-Path .local/execution-recovery/case-api.key).Path
Set-Location ../case_api_service
java '-Dloader.main=com.uobkh.caseapi.tools.MigrateApplication' -cp target/case-api-0.1.0-SNAPSHOT.jar org.springframework.boot.loader.launch.PropertiesLauncher
mvn spring-boot:run
```

Both backend POMs are standalone. They can be built/tested without parsing or compiling the other service:

```powershell
Set-Location ../case_api_service
mvn clean verify
Set-Location ../workflow_service
mvn clean verify
```

Each service also has an isolated Docker build context:

```powershell
Set-Location C:\Projects\project_360\services\flowable_engine
docker compose build case-api
docker compose run --rm --no-deps --entrypoint java case-api '-Dloader.main=com.uobkh.caseapi.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose up -d --no-deps case-api
docker compose build workflow-service
docker compose up -d workflow-service
```

Case API reads `WORKFLOW_SERVICE_URL`; Workflow Service reads `CASE_API_URL` for the controlled status activity. Both read their own database/Flyway configuration. Sharing one local PostgreSQL server does not change schema ownership.

Workflow Service accepts a comma-separated `CORS_ORIGIN` list for browser access. The Compose service activates the `local` profile, which allows `http://localhost:5173` when `CORS_ORIGIN` is unset. To override it, set `CORS_ORIGIN` in the `workflow-service` container environment through a Compose override. Set it to an empty string to disable cross-origin requests. Each nonempty entry must be `http://host[:port]` or `https://host[:port]`. Use the value sent in the browser's `Origin` header, which omits default ports. Wildcards, `null`, user info, paths, queries and fragments fail startup. The UAT and production chart values require actual browser origins in place of their host placeholders before deployment.

The full verification suite uses Docker for a PostgreSQL Testcontainers test. H2 is used only for focused in-process workflow acceptance tests; it is not the production datastore.

## Frontend development

The Workbench checkout's Workflow UI apps build on Node.js 26.9 with npm 11.

```powershell
Set-Location C:\Projects\WorkflowSystem\UI\workbench_appshell_360_client_shell\frontend\workflow-platform
npm ci
npm test
$env:UI_MODULE = 'workflows'
npm run build:module
```

Repeat `build:module` with `cases`, `executions`, `decisions`,
`case-configuration` or `business-calendars` to build one UI at a time.
Email Templates has its own `frontend/email-template-editor` build. Workbench
mounts the seven images under `/workflow/...` using each image's
`manifest.json` on ports 5178–5184 and the existing Client 360/PIF loader.
The UI apps receive Workbench's authenticated API client and router callback;
opening an asset-server port directly is not a supported standalone UI.
See Workbench ADR-003 and run `node scripts/smoke-deployed.mjs` from the
Workflow UI package to verify deployed bundle contracts.

## Useful checks

```powershell
docker compose config
Invoke-RestMethod http://localhost:8080/actuator/health
Invoke-RestMethod http://localhost:8081/actuator/health
Invoke-WebRequest http://localhost:8080/swagger-ui.html
Invoke-WebRequest http://localhost:8081/swagger-ui.html
```

If port 5433, 8080 or 8081 is occupied, adjust the Source Compose host-port
mapping. Workbench owns the frontend port 5173.

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.
