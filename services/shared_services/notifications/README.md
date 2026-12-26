# Notifications

Each notification service has its own API, contracts, tests and image. Both use Spring Boot 4.1.2 and Java 21.

The two applications live in [notification_email_service](../../notification_email_service/) and [notification_inbox_service](../../notification_inbox_service/). This directory holds their Maven aggregator and local RabbitMQ configuration.

## Build

From this directory, run `mvn -B -ntp clean verify` to build and test both services. To build one,
run Maven from `../../notification_email_service/` or `../../notification_inbox_service/`, or select it with `mvn -B -ntp -pl ../../notification_inbox_service verify`.
Email integration tests need Docker/Testcontainers. Inbox integration tests require synthetic,
isolated PostgreSQL/RabbitMQ fixtures selected by `INBOX_TEST_DATABASE_URL` and
`INBOX_TEST_RABBITMQ_HOST`/`INBOX_TEST_RABBITMQ_PORT`; never point these at live services.

## Email API service authentication

Email Notification defaults to `off`. To enable the ADR-025 JWT contract, set these application
properties or their environment equivalents on the serving Deployment.

| Property | Environment | JWT mode value |
| --- | --- | --- |
| `notification.service-auth.mode` | `NOTIFICATION_SERVICE_AUTH_MODE` | `jwt` |
| `notification.service-auth.issuer` | `NOTIFICATION_SERVICE_AUTH_ISSUER` | Exact Gateway `SERVICE_JWT_ISSUER` |
| `notification.service-auth.jwks-url` | `NOTIFICATION_SERVICE_AUTH_JWKS_URL` | Gateway URL ending in `/api/service-auth/jwks.json` |
| `notification.service-auth.transport` | `NOTIFICATION_SERVICE_AUTH_TRANSPORT` | `tls` or the EKS dev exception `insecure-http-test` |

For the JWKS fetch in TLS mode, use an HTTPS URL and configure the Notification JVM to trust the
Gateway CA. Import the CA into the default JVM trust store, or mount a trust store and set
`-Djavax.net.ssl.trustStore=/path/to/gateway-trust.p12` and `-Djavax.net.ssl.trustStoreType=PKCS12`
in `JAVA_OPTS` for the Notification image. Keep the roots needed by the JVM's other clients in that
store and supply any required password through the deployment's existing secret configuration.

For local TLS callers, serve Notification itself over HTTPS on port 8082. Mount the local service
CA-issued server certificate chain and its private key read-only. Set `SERVER_SSL_ENABLED=true`,
`SERVER_SSL_CERTIFICATE=file:/path/to/notification-chain.pem` and
`SERVER_SSL_CERTIFICATEPRIVATEKEY=file:/path/to/notification-key.pem`. The certificate must cover the
hostname callers use, such as `notification`. Point callers at `https://notification:8082` and
configure their trust stores with the local service CA. Where the Compose override has a healthcheck,
switch it to `https://notification:8082/actuator/health/liveness` with the same CA and a hostname
covered by the certificate. For example, use
`curl --fail --silent --show-error --cacert /path/to/service-ca.pem https://notification:8082/actuator/health/liveness`
when the probe image provides curl. The health endpoint requires no JWT.

The EKS dev exception allows
HTTP only with `SERVICE_AUTH_HTTP_TEST_NAMESPACE=dev` and an exact match in the comma-separated
`SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS` list of `http://host:port` origins.
The dev chart renders these settings from `notification.env` in `../../notification_email_service/deployment/dev.yaml`.

Deploy the Gateway grants and image first, then deploy Workflow Service and pif-service with their
JWT callers enabled. Switch Notification to `jwt` last, after those callers can present
`X-Service-Authorization: Bearer <jwt>` for the `notification` audience. Existing user authorization
still applies to authoring and recovery. Health probes and RabbitMQ commands require no service JWT.

## Local deployment

Use each environment's current env files and Compose overrides for application releases. The storage
split and 2026-11-18 multi-pod enhancement require the current inbox database, not the historical
Workbench default in the base Compose file. Apply the owner-run V3 revision migration before upgrading.
Follow the [current multi-pod rollout](../../notification_inbox_service/docs/runbooks/multi-pod-inbox.md), preserving all existing
credentials and overrides. Base files can be validated from the directory containing this README:

```powershell
docker compose -f local-infra/docker-compose.yml config --quiet
docker compose -f ../../notification_inbox_service/docker-compose.yml config --quiet
```

The Compose project names remain `workbench_sharedservices_infra`, `workbench_shared_inbox` and
`notification` for the optional email stack. Explicit names preserve container/network/volume
identities after the directory move. Existing explicit `-p` overrides still work. Email is not
started by the inbox commands; follow its [README](../../notification_email_service/README.md) for its separate local stack.

This consolidation does not change broker credentials, queue names, service DNS, endpoints or data.
The active local storage-split inbox uses `search-db:5432/sharedservices`, schema `public`, with the
existing `workbench_inbox_service` login. Preserve that current connection and credentials.
The broker retains its original external volume and node name. Backend retains authenticated browser
SSE and delegates inbox operations to this service. Ignored credentials/snapshots stay in `../../notification_inbox_service/.local/`.
PostgreSQL LISTEN/NOTIFY distributes committed changes across inbox pods; persisted revisions and
bounded gateway checks recover gaps. Incoming RabbitMQ commands and browser interfaces are unchanged.

The root CI pipeline recursively discovers deployment descriptors, so the email descriptor is now
`../../notification_email_service/deployment/dev-deploy.json` and still uses paths relative to `../../notification_email_service/`.
The inbox also has its own deployment descriptor/chart. Its rollout requires the current database's
owner-run migration and existing platform credentials; cloud rollout remains operator-owned.

See [email service](../../notification_email_service/README.md), [in-app service](../../notification_inbox_service/README.md) and the
[in-app local runbook](../../notification_inbox_service/docs/runbooks/local-cutover.md) for channel-specific details.
