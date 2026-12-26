# Local shared inbox deployment

This records the initial October extraction. The subsequent storage split uses the current
sharedservices database. For the 2026-11-18 enhancement follow the [multi-pod rollout](multi-pod-inbox.md),
which preserves the active source/credentials and applies only V3; older Workbench provisioning below
must not replace the current runtime configuration.

The runtime datasource must remain the original **search-db / workbench / public**. Moving the
RabbitMQ service does not authorize relocating the application's storage. The shared service owns
the five existing inbox/receipt/subscription tables through a restricted login; backend retains its
other Workbench tables and business-side outboxes in that same physical database.

1. Build/test `services/notification_inbox_service` with Java 21/Maven, then build its jar-copying image. Independently build/test
   the backend HTTP/SSE client and producer. Retain the current API image before replacement.
2. Run `deployment/initialize-local.ps1 -LegacyBackendRepository <backend>` from this service. It
   preserves existing broker passwords, creates the shared service credentials and key mounts, and
   snapshots registered source route prefixes. Preserve `.local/service.env` with the configured
   Entra tenant and any source registrations; never put credentials in browser build settings.
3. Apply `deployment/connect-existing-database.ps1` using the existing Workbench database owner.
   This is the additive schema/login gate on the original source. It creates only missing inbox
   tables/indexes and grants `workbench_inbox_service` CRUD on the five owned tables. It does not
   move data, change existing module passwords, or grant schema-creation rights.
4. Start sharedservices `services/shared_services/notifications/local-infra/docker-compose.yml` under project `workbench_sharedservices_infra`.
   During initial broker ownership transfer, stop the backend-owned broker first. The shared broker
   mounts the existing external volume and preserves the node name and console ports. Never run
   two containers against that broker volume; never remove/reset it.
5. Start `services/notification_inbox_service/docker-compose.yml` under `workbench_shared_inbox`, verify `/ready`, then release only
   the backend API. Its base local Compose configuration now retains the private shared-service URL,
   mounted credentials and producer configuration on subsequent releases. The compatibility inbox
   override contains client settings only. No broker/consumer is deployed by the backend.
6. Verify the sole consumer uses `inbox-service`, the gateway is publish-only, the private endpoint
   rejects missing keys, original notification/read/receipt state remains, and browser SSE still works.

The initial extraction briefly used a separate database before the user clarified that storage must
stay unchanged. `deployment/verify-existing-source.ps1` is a one-time correction check: with both
writers paused, it exports current/original selected columns privately and compares hashes before
reconnecting to the original source. A mismatch must be reconciled first. The temporary database is
stopped and retained only as a rollback snapshot; it is not part of the active Compose definition.
Private snapshots contain personal data and stay ignored; no record content is printed by the tools.

Shared service releases are independently built/deployed here. Cloud rollout needs platform-provided
service credentials, access to the same existing datasource and broker, private routing/TLS, migration
gates and a deployment descriptor before opting into the repository's cloud deployment pipeline.
No cloud rollout is implied by local verification.

## Notifications folder reorganization

Email source is now under `services/notification_email_service/`, in-app source under `services/notification_inbox_service/`, and
the inbox broker under `services/shared_services/notifications/local-infra/`. Compose project names are declared explicitly,
preserving existing deployments even when invoked from the new directories without `-p`.
Preserve the entire ignored `services/notification_inbox_service/.local/` directory when relocating an existing installation.
After verification, recreate only the inbox application and broker from their new Compose paths
to update bind mounts and Compose labels. Keep the external broker volume/node identity and all
credentials. Do not rerun database provisioning or start the stopped alternate database for this move.
The existing email stack can remain stopped; its next deployment uses the relocated service folder.
