# Broker access for Workflow, PIF and Notification

Source configuration checked on 2026-11-16. This is the DevOps handoff for the PIF
integration broker. Update it whenever its topology, producer identities or access
rules change. Application source owns topology; DevOps owns broker provisioning,
users, passwords and grants. No infrastructure is provisioned by this document.

## Environments and responsibility

| Environment | Broker | Provisioning |
|---|---|---|
| Local/dev | Existing in-cluster or local RabbitMQ | Preserve the existing broker; dev loads generated definitions. |
| UAT/production | DevOps-provisioned Amazon MQ for RabbitMQ cluster | Infrastructure as code provisions the broker, vhost and per-service users/grants through the management API. |

Use vhost `/` on a separate broker for each environment. The application default is
`RABBITMQ_VHOST=/`; another vhost requires coordinated configuration and grants for
every producer and consumer. Production containers retain the workspace's ROSA
requirements: random non-root UID, read-only root filesystem and replica-safe work.

Amazon MQ supports secure AMQP on TCP 5671 and cluster quorum queues. Select a
supported broker engine version and validate the queue arguments below before
cutover. See [AWS listener ports](https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/working-with-rabbitmq.html)
and [AWS quorum queues](https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/quorum-queues.html).
The approved endpoint, Region, UAT/production namespaces, Secret names and external
secret-store identifiers are deployment inputs still to be supplied by DevOps.

## Primary broker permissions

These are the complete resource-permission triples for this integration on vhost
`/`. JSON backslashes are escaped; an IaC consumer must decode them once.

```json
[
  {
    "user": "notification-service",
    "vhost": "/",
    "configure": "^notification(\\..*)?$",
    "write": "^notification(\\..*)?$",
    "read": "^notification(\\..*)?$"
  },
  {
    "user": "pif-service",
    "vhost": "/",
    "configure": "^pif\\..*",
    "write": "^(notification|workflow\\.task-results|pif\\..*)$",
    "read": "^(pif\\..*|workflow\\.tasks)$"
  },
  {
    "user": "workflow-service",
    "vhost": "/",
    "configure": "^workflow\\..*",
    "write": "^(notification|workflow\\..*)$",
    "read": "^workflow\\..*"
  }
]
```

Keep the dev permission entries in
`services/notification_email_service/rabbitmq/definitions.json` in step with these
triples. Existing dev administrator entries and local password hashes are not a
production provisioning template. AMQP application users need no management tag;
IaC uses a separate administrative identity. Never copy dev credentials to another
environment or embed passwords in this document, chart values or broker URLs.

The `read` grant on `workflow.tasks` permits PIF to bind its own queue to that
exchange. It does not let PIF consume the Workflow result queue. Binding requires
write access to the target queue and read access to the source exchange; declaring
a dead-lettered queue also requires access to its dead-letter exchange. See
[RabbitMQ resource permissions](https://www.rabbitmq.com/docs/access-control).
No topic-permission restrictions are currently configured by the dev definitions;
adding them requires a separate routing-key review alongside these resource grants.

Broker-validated `user_id` is part of the message boundary: PIF publishes as
`pif-service`, Workflow as `workflow-service`. Notification maps these users to
producer keys `pif` and `workflow`; Workflow accepts PIF results only through its
configured `EXTERNAL_TASK_PRODUCERS=pif-service=pif.` mapping. Keep those application
allowlists aligned when adding a service; grants alone do not authorize a payload.

## Service-owned topology

| Owner | Exchanges | Queues and bindings |
|---|---|---|
| Workflow Service | `workflow.tasks` (topic), `workflow.task-results` (direct), `workflow.task-results.dlx` (direct) | `workflow.task-results.v1` bound to results with `workflow.task-result.v1`; `workflow.task-results.v1.dlq` bound to its DLX with its queue name. |
| PIF | `pif.tasks.dlx` (direct) | `pif.tasks` bound to `workflow.tasks` with `pif.#`; `pif.tasks.dlq` bound to its DLX with its queue name. |
| Notification | `notification` (direct), `notification.dlx` (direct) | `notification.send.v1` bound with `notification.send.v1`; `notification.send.v1.dlq` bound to its DLX with its queue name. |

All exchanges are durable. These six primary/DLQ queues are durable quorum queues.
Primary queues dead-letter to their owner's DLX/DLQ. `pif.tasks` additionally
declares `x-delivery-limit=5`; PIF requeues transient failures and lets the broker
enforce that bound. Request/result and notification messages use persistent
delivery; producers retain their transactional outbox and publisher confirms.
Workflow's topology declaration requires both `MESSAGING_ENABLED` and
`EXTERNAL_TASKS_ENABLED`; provision its topology before workers need their bindings.
An accepted notification command means queued handoff, not recipient delivery.

No PIF extraction queue is defined by this integration. Add any future `pif.*`
resource and its contract here before rollout; do not assume that a name prefix
means such a queue already exists.

## TLS and credential configuration

The primary clients use the same interface in all three services:

| Setting | Use |
|---|---|
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | Broker DNS name and port; UAT/production use the supplied Amazon MQ endpoint and 5671. |
| `RABBITMQ_TLS` | `true` enables TLS for host/port addresses. Existing local/dev defaults remain `false` on 5672. |
| `SPRING_RABBITMQ_ADDRESSES` | Optional native Spring address list, e.g. `amqps://broker.example.invalid:5671`; overrides separate host/port settings. |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `RABBITMQ_VHOST` | Separate per-service credentials and vhost; password comes from a Kubernetes Secret. |

URI schemes take precedence over the TLS flag in Spring Boot: `amqps://` enables
TLS, while `amqp://` selects plaintext even with `RABBITMQ_TLS=true`. For UAT and
production use either host/port with the flag set to `true`, or exclusively
`amqps://` URIs. Never mix secure and plaintext schemes or put credentials/vhost
paths in the address list. Keep credentials and vhost in their separate settings.
The example hostname is deliberately non-routable and is not a deployment value.

Certificate-chain and hostname verification remain enabled. The JVM trust store
is used by default; Amazon MQ's publicly trusted server certificate needs no
application-specific CA bundle when that JVM trusts its issuer. Use the broker DNS
name matching its certificate, not an IP or an unapproved alias. Do not disable
verification to make a failed handshake pass. These settings do not require a
writable home directory or files in the container image.

Dev charts expose primary broker `tls`, `addresses` and `virtualHost` values;
PIF/Workflow use `rabbitmq`, and Notification uses `notification.broker` because
its top-level `rabbitmq` config describes the bundled dev broker. The dev chart is
not an Amazon MQ provisioner. UAT/production must use their approved deployment
chart and must not install the ephemeral dev dependencies.

In UAT/production, DevOps syncs Secrets Manager credentials into the referenced
Kubernetes Secret through External Secrets Operator. Dev keeps its existing
hand-managed Secret. Applications read ordinary Secret environment variables;
they do not call Secrets Manager or need its permissions. Password rotation needs
a coordinated Secret update and workload restart. This slice does not install an
operator, create an ExternalSecret or select secret-store identifiers.

Allow outbound DNS and TCP 5671 to the approved broker through the workload's
NetworkPolicy, security groups and any service-mesh egress policy before enabling
TLS. Only DevOps/IaC needs broker management API access; an application's AMQP path
does not require broad management or AWS `mq:*` privileges.

## Existing Workflow/Case live-event channel

Workflow and Case API also use a separately configured connection:
`WORKFLOW_LIVE_RABBIT_HOST`, `PORT`, `TLS`, `VHOST`, `USERNAME` and `PASSWORD_FILE`.
Its TLS flag and hostname verification already exist. Changing primary
`RABBITMQ_*` settings does not move or secure this second connection. Preserve its
mounted per-user password files and `workflowCases` chart values.

That channel owns `workflow-changes`, durable `workflow-changes.cases`, per-replica
exclusive `workflow-changes.live.*` / `workflow-changes.case-live.*` queues and the
existing `workbench-inbox` handoff. Its durable queue is currently declared classic;
the exclusive queues are intentionally transient and cannot be quorum queues.
The primary permission triples above do not cover the hyphenated live resources.
See [the live-channel deployment checklist](../../docs/eks-workflow-cases-checklist.md)
and `deployment/initialize-workflow-cases.local.ps1` for its distinct grants.

Do not point both channels at one broker and replace the Workflow user's grants
with only the primary triple. Consolidation requires an explicit union of both
permission sets, its inbox consumer's grants and a reviewed live-queue migration.
This slice changes neither that topology nor the currently separate broker state.

## Cutover and acceptance

1. DevOps supplies the managed endpoint, vhost, per-service credentials, network
   access and a supported engine version. Apply the reviewed grants through IaC.
2. Inject each service's Secret and TLS configuration. Check both Workflow broker
   connections independently if live events are enabled.
3. Compare existing queue types and arguments with service declarations. A queue
   type or immutable argument cannot be changed by redeclaring it. Pause its
   producers/consumers and drain or preserve queued work before an approved
   migration/recreation. Never purge or delete pending work as an automated deploy
   step. See [AWS quorum migration](https://docs.aws.amazon.com/amazon-mq/latest/developer-guide/quorum-queues-migration.html).
4. Deploy compatible Workflow result handling before PIF emits FAILED. Ship PIF's
   version-based deduplication before activating the new BPMN timeouts. Preserve
   existing process-version and database migration rollout gates.
5. In UAT, prove valid TLS connectivity, reject an untrusted certificate and wrong
   hostname, and check each restricted user's allowed/denied operations. Exercise
   Submit, Return/correct/Submit, FAILED/retry, timeout/ops and broker reconnect.
   Verify publisher confirms, outbox drainage and bounded DLQ routing.

Local configuration/client tests do not certify a real Amazon MQ connection,
certificate chain, installed grants, secret synchronization or ROSA egress. Record
those environment checks separately; retain queued/outbox work during rollback.
