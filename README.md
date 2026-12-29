# project_360
test18
The 360 portal, UOBKH's internal workflow engine, in one repository. The browser loads the Workbench appshell, which
calls the gateway; the gateway calls the back-end services, each of which owns its own database.

Each folder below was a separate repository. Each keeps its own `README.md` and `AGENTS.md`, which apply inside it.

| Folder | What it contains |
| --- | --- |
| `pif_ui` | The public PIF pages that sit outside the Workbench: `pif_client_ui`, the client's order acceptance page opened from an emailed link with no login, and `pif_tr_eam_ui`, the TR and EAM portals with Entra sign-in. |
| `services` | [Backend services and deployment tools](services/README.md). Each Spring Boot application has its own directory. |
| `workbench_appshell` | The Workbench front end (React): the appshell host in `frontend/` and one module-federated front end per feature in `mfe-*`. |
| `database` | Database roles and owner-run SQL: the canonical role names, the tools that apply each environment's role prefix, and the GOLD, RWS, CDB and PDPA daily-processing packages. |
| `workbench_gateway_api` | The gateway (Java): Entra sign-in and sessions, role-based access, the `/api/*` routes the browser calls, and signed calls to the services. |

Base new work on `dev` and open pull requests against `dev`.

## EKS deployment

Neusoft will configure AWS CodePipeline to use this GitHub repository. Each deployable component uses its own
`deployment/dev-deploy.json` for build inputs and image definitions. Resolve those paths from the component
directory that contains `deployment/`. Workflow and Case API have separate descriptors, as do the shared
notification, export, and Entra services. The PIF UIs have their own descriptors under `pif_ui/`. See the
[daily processing worker release](services/shared_services/daily_processing/README.md) for owner service deployment
and manual UAT. The optional `services/database_jobs` release handles scheduling.

Use each component's `deployment/chart/` and the target `dev.yaml`, `uat.yaml`, or `prod.yaml`. The release needs
its published ECR image tags, environment values, and the database, broker, and Secret references declared by
the chart and descriptor. For descriptors with `database.endpointOnly: true`, supply the RDS hostname and port
as `database.host` and `database.port` and provision the declared password Secret keys. For UAT and prod,
pass the gateway values file's `imageBuild.MFE_KEYS` as the gateway image's `MFE_KEYS` build argument.
Keep migration hooks and readiness checks in the release sequence.

The [shared preflight helper](services/shared_services/deployment/preflight.sh) checks required Secret keys and
the six-peer Workbench feature trust registry. CDB uses its own trust ConfigMap. The
[gateway preflight](workbench_gateway_api/deployment/preflight.sh) validates the shared inbox and Entra cutover.
The [Entra deployment helper](services/entra_service/deployment/entra.sh) reuses the existing
OAuth Secret reference, preserves runtime keys, and verifies directory sync after rollout. The Entra checks use GNU `date`.
