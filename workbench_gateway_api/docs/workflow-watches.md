# Personal workflow watch alerts

Authenticated `GET /api/notifications/workflow-watches/{workflowId}` returns `{watching:boolean}`; `PUT` accepts that boolean. Both derive the Workbench user and require current `/workflow/workflows` module permission from the runtime registry. Caller-supplied owner/recipient identities are ignored. No ownership, workflow permission, recovery/publication authority or definition-specific RBAC is introduced.

Source posts safe `eventId`, `workflowId`, `workflowName`, `draftVersion`, `reviewRevision`, `createdAt` to private `POST /api/notifications/internal/workflows` using the existing dedicated case publisher credential. Browser sessions cannot publish. Intake validates metadata, selects watches itself and atomically inserts an event receipt plus inbox rows for subscriptions created by the event timestamp. No XML, variables, emails, caller target paths or recipient arrays are accepted.

Inbox source `admin-workflows`, type `workflow-review`, target existing `/workflow/workflows/{validated UUID}/edit`. Current module permission filters reads, summary and single-item marking. Existing navbar and authenticated SSE remain. Unsubscribe stops future fanout; existing notifications remain historical. Clear all retains workflow receipts. Settled retries cannot notify newly subscribed users.

`scripts/deploy-local.ps1` runs the additive migration from the built image before replacement:

```text
java -Dloader.main=com.workbench.tools.MigrateWorkflowWatches -cp /app/backend.jar org.springframework.boot.loader.launch.PropertiesLauncher
```

Use the existing API Compose environment/overlays for this separate command. It starts no API/export worker, uses the notifications store and creates only watch/receipt tables. Preserve branch, first-cutover backup, single-writer and rollback guards. Never start Node and Java together on shared PIF/export stores. Prior releases remain schema-compatible.

Tests use disposable databases for permission checks, personal isolation, deduplication, unsubscribe, delayed subscription and Clear all. Runtime impact is two tables plus authenticated personal/private intake paths, using existing pool, secret mount and publisher network. No new host, port, dependency, secret, queue or PVC. Cloud deployments need the same migration gate; local checks do not prove cloud/real Entra acceptance.

EKS dev now gates rollout with the chart pre-install/pre-upgrade Job in
`deployment/chart/templates/migrate-workflow-watches.yaml`, using the release
image, existing TLS/database settings and optional NOTIFICATION_STORE_URL override.
Migration pods use a distinct application-name label, /tmp only, no API token
and a ten-minute deadline. Helm waits for success before replacing API pods.
See [gateway trust setup](delegation-eks-trust.md); runtime request paths do not migrate.

## Publication submission alerts (2026-11-24)

Workflow Service posts to `/api/notifications/internal/workflow-submissions`
with the same case publisher credential. The gateway checks the key and 64 KiB
body limit before parsing, validates the event and
resolves the current `workflow-publisher` or `decision-publisher` role in its
configured Entra tenant. The RBAC resolver includes direct and group grants and
applies individual denials and directory eligibility. From a stored authoring
actor `entra-<tenant UUID>-<object UUID>` in that tenant, the gateway lowercases
the object UUID and maps it to the inbox owner key `entra:<object UUID>`.
Other tenant IDs and opaque legacy actor strings cannot identify an owner in
this tenant. Exclusions apply before the deterministic 500-recipient limit.
When the limit is exceeded, the gateway logs the kind and counts only.

The shared inbox receives the validated `workflow-submission` operation. A
missing inbox operation, inbox outage or RBAC lookup failure returns 503 to
Workflow Service. Inbox validation failures keep their original status.
In local storage mode, the existing `MigrateWorkflowWatches` command adds
`workbench_workflow_submission_receipts`. Local intake commits the receipt and
rows together. When recipient resolution is empty, the gateway returns a generic
503 without writing a receipt so Workflow Service can retry. Clear all retains
receipts. Local alert titles use the inbox's existing 120-character limit. List,
summary and marking require the corresponding current publisher role. Local bulk
mark and clear apply the same publication and review visibility. Stream refreshes
resolve the principal again through RBAC and skip an update during an RBAC outage.

The existing Workflow Service proxy carries
`GET /api/v1/authoring/{kind}/awaiting-publication`. Release the shared inbox
first, then Gateway, Workflow Service and the frontend.
