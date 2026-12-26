# Local shared services handoff

## Email Notification runtime (2026-12-10)

- Docker `notification-notification-1` serves `notification-notification:ac0b285` from `task/notification-service-jwt` (code-review fixes: shared JWKS loads, refresh after hard expiry, Gateway tokens bound to `X-Actor` and the user token hash). Notification requires a Gateway-issued service JWT for its HTTPS API. Live suite 255/255 on 2026-12-10.
- Roll back only the review fix (back to 9cba548, same Compose settings): `& 'C:/Projects/WorkflowSystem/shared-services/.local/notification-sharedservices-20261103/service-jwt-20261210/Set-NotificationReviewImage.ps1' -Image 'notification-notification:rollback-20261210-review'`. Its final config comparison is over-strict and reported a difference after the ac0b285 cutover although Compose rendered only an image change; check health and the live suite rather than that message.
- The local certificate is pinned by Gateway, Workflow Service and PIF. It covers `notification` and `localhost`. Notification retains its existing pinned Gateway truststore and the `workbench-api:172.18.0.2` mapping. Both the existing authoring access endpoint `https://workbench-api:30400/api/rbac/authoring-access` and the service JWKS endpoint `https://workbench-api:30400/api/service-auth/jwks.json` use that pin and validate the hostname. The service JWT issuer is an exact match for the Gateway issuer.
- Playwright passed all three signed-in checks in both modes. Email Templates and authoring access, Workflow templates, and PIF Products Desk preview each returned HTTP 200. Notification mode off skips JWT validation and has no successful subject or scope log. Successful protected reads with enforcement on verified all three caller paths.
- All eleven Flyway SQL entries matched the prior serving JAR. V10 remains applied. Its pre-migration backup and the earlier deployment record are in the adjacent `gap-a-20261209` folder.
- Tried and didn't work. The kind node rejected connections on port 4000. Keep the approved NodePort 30400 for JWKS and authoring. Refresh expired Workbench sessions through normal SSO and renew PIF's workload credential using its existing renewal helper.

Phase 2 rollback uses the shared local helper. It puts Notification in mode off, restores the previous Notification image and Compose configuration, restores the Gateway client registry and original kind truststore, rolls back Gateway and Workflow, and remounts PIF's original truststore through its saved Compose inputs.

```powershell
& 'C:/Projects/WorkflowSystem/shared-services/.local/notification-sharedservices-20261103/service-jwt-20261210/Set-Phase2.ps1' -Stage Rollback
```


## Shared inbox runtime

- Docker Desktop project `workbench_shared_inbox` is healthy. Container `workbench_shared_inbox-inbox-1` runs `workbench-shared-inbox:local`, with the same image ID tagged `workbench-shared-inbox:3aa8959`.
- The image records source `3aa8959` and was already serving at preflight. Health and readiness returned HTTP 200. Recent logs had zero startup errors.
- The publication-alert change needs no inbox migration. The active shared inbox uses its existing receipt store to deduplicate events. Gateway-only fallback DDL is dormant in this mode.
- Notifications backup before Gateway cutover: `C:/Projects/WorkflowSystem/Source/.local/service-jwt-full/backups/publication-alerts-20261124-1657/sharedservices-notifications-before-b718ee2.dump`. The archive listing verified successfully.

## Shared inbox rollback

The pre-publication inbox image is `workbench-shared-inbox:rollback-20261124-1657`. This reuses the current pinned-IP Compose override and database.

```powershell
$root = 'C:/Projects/WorkflowSystem/shared-services/.local/notification-sharedservices-20261103'
$pin = 'C:/Projects/WorkflowSystem/Source/.local/publication-alerts-rollout-20261124/inbox-pinned-ip.compose.yaml'
docker tag workbench-shared-inbox:rollback-20261124-1657 workbench-shared-inbox:local
docker compose -p workbench_shared_inbox --project-directory $root -f "$root/compose.inbox.json" -f $pin up -d --no-deps --no-build --pull never --force-recreate --wait --wait-timeout 90 inbox
```
