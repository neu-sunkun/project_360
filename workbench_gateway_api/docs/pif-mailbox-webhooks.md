# PIF mailbox intake: Graph webhooks and service grants (2026-11-10)

pif-service subscribes to a Microsoft Graph mailbox. Graph posts change and
lifecycle notifications to public URLs, which enter through this gateway the same
way `/api/entra-sync/notifications/{tenant}` reaches shared-entra.

## Webhook routes

| Public route (POST only)          | Forwarded to `PIF_SERVICE_URL` +   |
|-----------------------------------|------------------------------------|
| `/api/pif-mailbox/notifications`  | `/api/v1/mailbox/notifications`    |
| `/api/pif-mailbox/lifecycle`      | `/api/v1/mailbox/lifecycle`        |

- `ApiSecurity` lets **exactly** these two `POST` paths through without a user
  session. Any other method or `/api/pif-mailbox/*` path still needs sign-in
  (401), and has no handler anyway. The legacy `/api/pif` handler and the
  `/api/pif-test`, `/api/pif-batch-test` proxy routes are separate path segments
  and are unaffected.
- `PifMailboxWebhookController` forwards only the body, the `Content-Type` and the
  `validationToken` query parameter (re-encoded; other parameters are dropped, a
  repeated token is refused). It uses the legacy PIF private channel (`PIF_SERVICE_KEY_FILE`)
  (`X-Workbench-Service-Key`) with **no** user identity; browser
  `Authorization`/cookie/identity headers are never forwarded.
- pif-service validates Graph's `clientState` and answers the validation handshake
  with 200 `text/plain` echoing the token. The gateway relays pif-service's status,
  `Content-Type` and body (reply capped at 64 KB; nothing else is relayed).
- Limits: body 256 KB (413), query 2,048 characters (414), upstream timeout 8 s
  (504) so the handshake stays inside Graph's 10-second limit. pif-service down or
  `PIF_SERVICE_URL` unset gives 503 and never falls through to another service.
- Bodies and tokens are never logged; `AccessLog` records only the route and status.

Tests: `PifMailboxWebhookTest` (forward, handshake relay, caps, auth bypass scope,
handler matching) and `ApplicationStartupTest` (unauthenticated reach, 413, other
paths 401 through the full filter chain).

## Service-token grants for pif-service

`deployment/dev.yaml` `serviceAuth.clients` adds:

```yaml
system:serviceaccount:dev:pif-service:
  service: pif-service
  grants:
    case-api: [case.create.service]
    entra: [directory.lookup.service]
    mastersearch: [pif.directory.service]
    workflow-service: [workflow.task.complete.service]
```

`helm template` renders it into the `workbench-service-jwt-clients` ConfigMap next
to the built-in workflow-service and case-api subjects.

### TokenReview prerequisite (hand-applied RBAC)

In EKS dev the TokenReview permission is **not** created by this chart
(`serviceAuth.createTokenReviewRbac: false`): ClusterRole and ClusterRoleBinding
`dev-workbench-api-token-review` were applied by hand and bind `dev/workbench-api`.
Before pif-service exchanges tokens, confirm that RBAC accepts pif-service's
service-account tokens:

- The ClusterRole grants `create` on `tokenreviews` cluster-wide, not per subject,
  so it needs no edit for a new subject; check it still exists and is bound:
  `kubectl auth can-i create tokenreviews --as=system:serviceaccount:dev:workbench-api`.
- pif-service must present a **pod-bound projected** token for its own
  `dev/pif-service` ServiceAccount with audience `workbench-service-exchange`
  (`serviceAuth.workloadAudience`); the gateway rejects tokens without that
  audience or a bound pod.
- If `createTokenReviewRbac` is ever turned on, delete the hand-applied objects
  first, or the Helm deploy fails on the existing resources.
