# Gateway handoff

## Local runtime on 2026-12-22

- Kind Deployment `workbench-api` (namespace `workflow-jwt-local`) serves `workflow-jwt-local/gateway:792f4f2`. Docker service `workbench_shared_entra-entra-service-1` serves `workbench-shared-entra:f312c5f`. Both come from `task/security-r3-fixes`. Every other service stays on `d4f6289`.
- The change closes round 3 findings N2, N3 and L1. The Gateway answers 400 to any path with an encoded letter, digit, dot, slash or percent sign, a `;`, a backslash, `//` or a dot segment, before any other check. IDs that contain a literal `%` or `;` therefore cannot be sent in a URL path. The legacy `/api/workflow` controller is gone, and unknown service paths return 404 instead of reaching the export service.
- Only the image changed on both services. Entra kept its environment, mounts, network addresses, ports and restart policy. No database migration ran.
- Live checks: disguised URLs returned 400 on the Gateway, port 4000, the shell, both portals and the LAN address. Public routes, sign-in redirects and the module manifests still work. `Start-LocalStack.ps1 -Status` reported 50 PASS and 0 FAIL. A signed-in superadmin loaded the Workbench, TR and EAM screens with no new API errors. Client 360, Master Search, the old PIF and UAM modules still fail as they did on 2026-12-17. A `reviewer`-only account got 403 from 12 admin APIs, could not open 10 admin screens by URL, and opened a case. Exports, portal orders and data changes were not tested.
- Playwright: shared 28 passed, TR 20 passed, client 140 passed with its mock server (105 of 140 against the deployed page, which has no mock fixtures). The shell suite fails all 11 tests, as it did on 2026-12-17: 7 mocks lack `/api/business-date` and 4 authoring tests expect an "Awaiting publication (2)" text. Results are in `C:/Projects/WorkflowSystem/backup/e2e-r3-20261222`.
- After a Docker Desktop restart, `notification-rabbitmq-1` and `pif-portals-postgres-1` can take the fixed addresses of `notification-notification-1` and `pif-portals-pif-portals-backend-1`, which then fail with "Address already in use". Stop the first container, start the second, then start the first again.

## Open work

- Untracked env files: a checkout that merges or pulls `task/security-r3-fixes` loses `.env.local`, `services/cdb_service/.env.local`, `workbench_appshell/frontend/.env` and the tracked `.local` archives. Back them up first and restore them afterwards. A copy from 2026-12-22 is in `C:/Projects/WorkflowSystem/backup/env-files-20261222-1346`.
- The shell Playwright mocks need the `/api/business-date` response and the current authoring text.
- Feature access phase A (finding H3) is analysed and not ported from the split Gateway repository.
- `/api/notifications/stream` returned 406 after several quick page loads. The likely cause is the limit of 6 streams per user: its 429 JSON error cannot be written as `text/event-stream`. This code predates the round 3 changes.

## Rollback

This returns the Gateway and Entra to `d4f6289`. To undo only L1, use the Gateway tag `rollback-20261222-1407` (`f312c5f`) and skip the last command.

```powershell
$node = 'workflow-jwt-local-control-plane'
$k = @('--kubeconfig','/etc/kubernetes/admin.conf','-n','workflow-jwt-local')
docker exec $node kubectl @k set image deploy/workbench-api app=workflow-jwt-local/gateway:rollback-20261222-1335
docker exec $node kubectl @k rollout status deploy/workbench-api --timeout=180s
& 'C:/Projects/WorkflowSystem/backup/v1-cutover-20261217-1656/Set-DockerService.ps1' -Stage Apply -Name workbench_shared_entra-entra-service-1
```

The last command restores Entra to `d4f6289`, the image it ran before this deployment (also tagged `rollback-20261222-1335`).
