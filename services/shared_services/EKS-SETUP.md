# EKS dev prerequisites

## Multi-pod inbox prerequisite, 2026-11-18

Before releasing the PostgreSQL-listener inbox image, apply its owner-run
`../notification_inbox_service/src/main/resources/db/V3__inbox_revisions.sql` in one transaction on the
CURRENT inbox database. Preserve existing URLs, database/login, credentials and broker settings.
Then deploy inbox and the gateway revision-recovery release. Readiness requires the new schema and
listener. The inbox chart supports multiple positive replica counts with zero-unavailable rolling
updates; its default remains one. Budget six database connections per inbox pod including surge.
See the [multi-pod runbook](../notification_inbox_service/docs/runbooks/multi-pod-inbox.md) for gates and rollback.

The Entra service now uses automatic configuration/key bootstrap. Its rollout
instructions are in [../entra_service/README.md](../entra_service/README.md#deployment). It reuses the
existing gateway's public Entra settings, an IAM login for entra_access and `workbench-api-redis`. Existing Entra client Secret
references are discovered and reused directly. The local OAuth seed command is
only a fallback when no server-side client credential exists in EKS; no credential
value needs to be typed or committed.
Deploy sharedservices and the compatible shell before enabling the gateway image.
The gateway's preflight blocks an incomplete cutover. Five-minute directory sync
is selected; webhooks are off. No cloud or local runtime was changed by preparing
these deployment files.

The pipeline builds/deploys export, email and now the **in-app inbox**. The existing
`notification:8082` service is email, not the in-app inbox. No database, database
password or RabbitMQ user is created by these new charts.

## EKS/database admin checklist

Ordinary configuration is managed by Helm, from each service's `deployment/dev.yaml`:

| Helm-created ConfigMap | Edit in source |
|---|---|
| `export-service-config` | `../export_service/deployment/dev.yaml` -> `config` for peer URLs/limits; `database` for password-free database connection details |
| `shared-inbox-config` | `../notification_inbox_service/deployment/dev.yaml` -> `config`: database username, broker host/users/port/vhost/TLS, routes and publisher mappings |

The inbox/export password-free database URLs come from their `database` values. The dev pipeline
injects the existing RDS host/port from `rds-admin` metadata; no password is copied.
An explicit password-free `config.INBOX_DB_URL` can override this. The broker host
is filled with the existing dev Service `notification-rabbitmq` (5672, vhost `/`).
Its checked-in email definitions do **not** contain `inbox-service` or
`workbench-inbox-service`, and Workflow's existing email grant does not authorize
inbox publishing. The broker administrator must provision the dedicated accounts
and permissions below before the inbox can become ready. Do not replace the email
broker definitions, existing users or passwords to achieve this.
ConfigMap changes update a pod checksum, triggering a rollout on Helm upgrade.

Provision only these credentials in namespace `dev` through the normal secret-management process:

| Secret | Required data keys |
|---|---|
| `shared-inbox-credentials` | `broker.password`, `gateway.key` |
| `export-service-feature-signing` | `signing.jwk` |

Use [database provisioning](../../database/README.md) for `exports` and `notification_inbox`.
Set each chart’s `database.host` and `serviceAccount.roleArn` (UAT uses EKS Pod Identity: `serviceAccount.name` and `podIdentity: true`). The charts use the RDS CA bundle
and verified TLS. Export signs in as the prefixed `exports_role`. Inbox signs in as the prefixed
`notification_inbox_role` and selects `workbench_inbox_service` for pooled queries and LISTEN.
Keep the public trust registry in `workbench-feature-trust`.

- Preserve export jobs, notifications, receipts, subscriptions and pending outbox
  rows when moving stores. The DBA applies inbox
  `../notification_inbox_service/src/main/resources/db/V1__inbox.sql` **and** `V2__client_outbox.sql`
  and grants the restricted inbox role CRUD on those six tables. Export initializes
  `../export_service/src/main/resources/sql/export-schema.json`; its role needs schema CREATE
  and ownership of existing `export_jobs` for its additive ALTER statements.
  Stop the previous worker before starting a new owner.
- Export peer URLs: `http://mastersearch-service:8080`,
  `http://inhousesystems-service:8080`, `http://workbench-api:4000`, respectively.
- Broker: provide a reachable host/vhost/port and **distinct** consumer, gateway
  publisher and Workflow publisher accounts. `INBOX_RABBITMQ_USERNAME` is the
  consumer; `INBOX_GATEWAY_BROKER_USER` / `INBOX_RABBITMQ_WORKFLOW_USER` must match
  actual producer usernames. Supply producer credentials to their owning services.
  Preserve exchange `workbench-inbox`, routing key/queue `workbench-inbox.notify.v1`
  and its `.dlx`/`.dlq` topology; allow the consumer to declare/bind/consume it.
  Do not assume the email broker already has these users/permissions.
  Optional `INBOX_RABBITMQ_PORT`, `INBOX_RABBITMQ_VHOST`, `INBOX_RABBITMQ_TLS`,
  `INBOX_SOURCE_ROUTES` and `INBOX_MODULE_PRODUCERS` belong in the values file's `config`
  when they differ from the current implementation defaults.
- Allow pod/runner connectivity to RDS, broker and the named private Services.
  The deploy runner needs Secret get permission and create permission for the
  existing feature-channel bootstrap. No public inbox ingress is needed.

## Deploy order

1. Fill ordinary settings in the two values files; provision/migrate databases,
   broker users and credential Secrets. Commit the new descriptor
   and Dockerfile-specific ignore file: discovery intentionally uses tracked files.
2. Release shared services through AWS CodePipeline. Require `shared-inbox:8083/ready` and
   `export-service:8080/ready` to pass; inbox readiness checks PostgreSQL and an active
   broker consumer. Missing inputs now fail preflight by name without key values.
3. Deploy the backend after the inbox. Its regular `deployment/dev.yaml` already
   selects URL `http://shared-inbox:8083`, Secret `shared-inbox-credentials` and
   data key `gateway.key`. Optional `SHARED_INBOX_URL`, `SHARED_INBOX_SECRET_NAME`
   and `SHARED_INBOX_SECRET_KEY` deployment variables override these defaults;
   remove stale overrides if they conflict.
   Both services mount the same `gateway.key`. Retain the backend's existing broker
   producer configuration; these variables configure its private HTTP client.
4. Verify a search/export and its notification. Dev exports use temporary storage;
   no PVC is required unless persistent mode is explicitly selected. Download
   availability remains one hour.

## Local deployment checks

Run in Bash with Helm and jq installed from this repository root:

```bash
bash deployment/test-feature-channel.sh
bash deployment/test-secret-preflight.sh
bash ../export_service/deployment/test-chart.sh
bash ../notification_inbox_service/deployment/test-chart.sh
```

These tests verify the ConfigMap/Secret split, config-change rollout checksums,
missing public settings, rejection of misplaced credentials and unchanged storage.
They use fixture responses, no cluster or real credentials. Cloud readiness
still requires operator verification. Local Compose remains unchanged.
