# Backend services

Each Java service has its own directory. Build from that directory so Docker and Maven resolve paths from the service root. For EKS, use the service's `deployment/dev-deploy.json` and `deployment/chart/`. The directory names are independent of image repositories, release names and DNS names.

| Directory | Responsibility |
| --- | --- |
| [case_api_service](case_api_service/) | Business cases and request types |
| [cdb_service](cdb_service/) | Centralised Database API |
| [client360_service](client360_service/) | Client accounts and contact information |
| [entra_service](entra_service/) | Entra sign-in, sessions and directory synchronization |
| [export_service](export_service/) | On-demand CSV exports |
| [inhousesystems_service](inhousesystems_service/) | Inhouse Systems, including PDPA and RWS |
| [mailbox_intake_service](mailbox_intake_service/) | Local-only Graph webhook validation. PIF has its own mailbox intake. |
| [mastersearch_service](mastersearch_service/) | Master Search |
| [notification_email_service](notification_email_service/) | Email templates, delivery and retries |
| [notification_inbox_service](notification_inbox_service/) | In-app inbox and subscriptions |
| [pif_service](pif_service/) | PIF order intake and processing |
| [workflow_service](workflow_service/) | Flowable workflows and decision models |

## Jobs and shared tooling

- [database_jobs](database_jobs/) packages scheduled Gold, RWS, CDB and PDPA jobs.
- [flowable_engine](flowable_engine/) holds the Workflow and Case API Compose stack, contracts, infrastructure and runbooks. Run their joint Compose commands from that directory.
- [shared_services](shared_services/) holds deployment checks, the batch CSV formatter, and the optional notification build and local broker configuration.

The [gateway](../workbench_gateway_api/) remains at the project root. The [AppShell and MFEs](../workbench_appshell/) and [PIF portals](../pif_ui/) have separate frontend builds.
