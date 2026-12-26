# ADR-001: Local Workbench Java gateway cutover

Status: accepted for the requested local cutover, 2026-10-14.

2026-10-22 scoped rollout amendment, explicitly approved by the user: the local
helper's -WorkflowCasesOnly -InboxRabbit mode retains common inbox/export gates
but defers the unavailable PDPA permission check. Default deployments still run
that check. PIF backup/cutover guards remain; backup also covers refreshes where
only the legacy PIF writer remains alongside Java. The legacy container is now
retained stopped, with PIF data and current application rollback images preserved.
No PDPA database or cloud deployment is included. No new platform requirement is
introduced by this deployment-only mode.

## Context

Frontend source has separated from the Node API, but local Docker still hosted
Node and a second PIF writer. Pending frontend changes and saved SMTP-recovery
behavior must survive, while data, auth, LAN and external service ownership remain.

## Decision

Run Java from its independent repository/project on the same port4000 and backend
Docker alias. Preserve existing Workbench/Source networks, restricted database and
Redis configuration, application volumes and server-only credential mounts. Stop
only the verified old Node/PIF writers after build and test checks; retain their
containers and exact rollback image. Save the Workbench database and final PIF
volume privately. Startup/probe failure restores old writers. UI containers and
LAN registry/TLS files are not regenerated or recreated by API deployment.

Port the saved SMTP-recovery guard to native Java: supervisor identity, only the
current delivery retry endpoint, new server header/key name and legacy key-file
fallback. Browser spoofed keys and retired replay paths receive no authority.
Flowable recovery, case ownership, inbox receipts, sessions and Source Phase1/2
stay independent. Default Java registry already preserves Workbench/Cases.

## Consequences and limits

Frontend can be committed independently and continues relative /api calls. API
releases do not rebuild it. Never run both old and new PIF writers simultaneously.
Existing client data databases are absent on this host; cutover must retain the
unavailable baseline without silently provisioning/importing data. Disposable
PostgreSQL and signed fixtures verify available API parity, not real interactive
Entra or EKS behavior. Cloud delivery service header compatibility needs its own
verification before a cloud release. No new port/secret/schema/dependency is added.
