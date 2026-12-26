# PIF handoff

## Local runtime on 2026-12-11

- Docker Desktop container `pif-portals-pif-portals-backend-1` serves `local/pif-portals-backend:1e0ae57` from the reviewed `task/service-task-proof-20261211` tip. The previous `ab45dc9` image was built from `task/local-integration-20261210-pif` and already had ADR-028 and Notification JWT transport. The two commits have identical PIF application and deployment source. The old local seed script could compare and republish changed BPMN. The reviewed script keeps an existing published workflow and documents a separate authoring step. The deploy did not run the seed script.
- Built the reviewed jar with offline Maven and Java 21, then used the local Dockerfile. The PIF schema remains at V22 in `pif_proof_20261208`. The pre-cutover and post-deploy checks both found zero undelivered decisions and zero unresolved outbox entries.
- After Case API and Workflow Service were Ready, `Set-Pif.ps1 -Stage Apply` recreated only `pif-portals-backend`. The existing Compose inputs were reused with an image-only override in `.local/backups/20261211-1611/pif-image.compose.json`. Resolved Compose was identical apart from image, and all six live mounts matched the original source, destination, type and access. Ports, network configuration, JWT truststore, test flags and database selection came from the prior layers.
- The replacement was healthy with zero restarts and startup errors. The isolated Workflow `PifOrderWorkflowAcceptanceTest` passed six tests with this checkout's BPMN. The delegated authorization suite verified proof authorization and delivery. A signed-in TR verify or correction remains unverified because all saved Workbench sessions returned 401. Use the local fixtures and session renewal instructions in `C:/Projects/WorkflowSystem/Source/.local/service-jwt-full/backups/service-task-proof-20261208/README.md` for a fresh live test.

## Rollback

After restoring the frontend and Gateway, run from this worktree. This selects the PIF rollback tag through the same Compose inputs.

```powershell
pwsh -NoProfile -File .local/backups/20261211-1611/Set-Pif.ps1 -Stage Restore
docker inspect pif-portals-pif-portals-backend-1 --format '{{.State.Health.Status}}'
```

## Tried and didn't work

- The runtime Dockerfile expects the packaged jar. Run offline Java 21 Maven packaging first, then build the image.
- Docker may reorder bind mount listings during recreation. Compare sorted bind mounts and verify the live mount set against the original Compose configuration.
