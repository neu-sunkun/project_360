# Workbench UI handoff

## Shell CSP (2026-12-23)
- Local `frontend/nginx.conf` enforces `$csp` (with `blob:`, `'unsafe-inline'` styles, local UAM `connect-src`); EKS `frontend/nginx.eks.conf.template` keeps `Content-Security-Policy-Report-Only` with updated `$csp` until EKS dev is checked; `tests/deployment/shell-security-headers.test.mjs` covers both.

## Local runtime on 2026-12-17

- Docker Desktop and kind serve 18 Project 360 application images tagged `d4f6289`, built from the V1 `task/trivy-npm-fixes` worktree. The kind namespace `workflow-jwt-local` serves Case API, Workflow Service and Gateway. Docker serves Entra, Inbox, Notification Email, PIF Portals backend, the shell, seven MFEs and the PIF TR, EAM and Client previews.
- Backups and deployment helpers are in `C:/Projects/WorkflowSystem/backup/v1-cutover-20261217-1656`. `images.csv` lists the prior images and exact `rollback-20261217-1656` tags for all 18 replacement targets. The out-of-scope reporting backend kept its original container and pinned address. Its rollback artifact is a snapshot of the running container because Docker could not resolve the original image record.
- Deployment order was backups, migration gates, kind Case API and Workflow Service, Docker backends, kind Gateway, then frontends. The Case API, Workflow and Notification Email migration gates verified schemas at V21, V38 and V10, respectively. The versioned migrations were already current. Eleven local PostgreSQL archives were checked with `pg_restore`.
- The Docker apply helper projects the prior runtime configuration onto the V1 images using the V1 source mapping. The 15 recreated containers kept their published ports, bind mounts, restart policies, environment and pinned IPs. Existing networks, volumes, standalone infrastructure and the second kind cluster stayed in place. The mounted gateway registry kept the legacy PIF and UAM entries. It omits PIF Review, so no PIF Review container was started.
- `Start-LocalStack.ps1 -Status` returned exit 0 with 50 PASS results. Gateway `/ready` returned 200 and all three Deployments were Ready. The LAN shell returned 200 with the pinned root CA. A fresh Chromium context rejected that CA. Anonymous Workbench and PIF portal session requests returned 401. Signed-in journeys require a current authorized test session.
- Playwright passed 293 of 339 test instances across deployed and fixture targets. The current shell returns HTML from the legacy PIF manifest route. The direct legacy MFE still serves its JSON manifest. The stack remains deployed with this routing issue.
- Cutover evidence and test results are in `C:/Projects/WorkflowSystem/GitHub/Project_360_V1/project_360/reports/local-cutover-v1-20261217/README.md`.

## Check and roll back

Run these commands in PowerShell 7. The backup helpers decrypt runtime profiles for the same Windows user. The restore helper walks the deployment journal in reverse and restores the original image on each kind Deployment and the saved Compose configuration on each replaced Docker service.

```powershell
$backup = 'C:/Projects/WorkflowSystem/backup/v1-cutover-20261217-1656'
& "$backup/Restore-Cutover.ps1" -InspectOnly
& "$backup/Restore-Cutover.ps1"
& 'C:/Projects/WorkflowSystem/local-runtime/Start-LocalStack.ps1' -Status
```

For a single Docker service, use `Set-DockerService.ps1 -Stage Restore -Name <container>` from the backup directory. The encrypted `.deploy.yaml.dpapi` files preserve the prior kind specs. An image rollback leaves existing database data and volumes in place. The dump files are available for separate recovery if needed.

## Tried and didn't work

- Docker `image tag` returned `No such image` for the original legacy Reporting image ID. The coordinator approved retaining its running container and taking a non-pausing snapshot as a fallback.
- Use a browser that trusts the existing LAN root CA when verifying `https://10.160.102.6:5443`. A fresh browser context required separate certificate verification.
- The PIF Client fixture cases that rely on `MOCK_API=1` require the suite's development server. Use the deployed origin for the cases that intercept their own APIs. Keep mock mode off on the deployed preview.
