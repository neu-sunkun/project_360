# PDPA outbox ownership

The subsequent [Master Search/sharedservices split](mastersearch-sharedservices-storage.md)
moves the gateway's notification intake outbox into sharedservices too. Gateway
now forwards intake to the shared inbox API; the PDPA domain still owns its own
source outbox and private gateway callback described below.

The PDPA domain in `inhousesystems_service` captures, leases, retries and marks
`cars.pdpa_notification_outbox` delivered. Consent, audit and intent still commit
in one domain transaction. Existing rows/IDs/leases are reused; no schema or data
migration, reimport, or grant change is required.

The dispatcher posts the stored envelope to the gateway's private
`POST /internal/features/pdpa-notification`, authenticated with the existing
server-only feature channel key. The gateway checks the channel before handling
the event and accepts only PDPA consent event types on this endpoint. Existing
notification validation, RabbitMQ outbox acceptance and downstream inbox receipt
deduplication remain unchanged. A positive acknowledgement means durable intake,
not that the bell has already displayed the notification. Lost acknowledgements
replay the same event ID and cannot recreate a cleared inbox notification.

Requests time out after 10 seconds, within the two-minute database lease. Failed
or missing acknowledgements release the lease with bounded backoff. Other workers
respect unexpired leases and recover expired ones. Controller wake-up now triggers
the local worker; the existing periodic tick also recovers rows after restarts.

The gateway's PDPA dispatcher is removed. Its database pool rejects `pdpa` and
`rws` even if stale credentials are supplied; Helm no longer injects PDPA URLs or
passwords. Compose no longer loads `.env.rws.local`. Feature credential setup no
longer derives PDPA/RWS credentials from the gateway. Keep the domain's existing
restricted URLs privately in the domain service, preserving DB paths/TLS options.

## Release order

1. Back up the pending outbox and the current workload definitions privately.
   Do not delete/reset existing rows or receipts.
2. Deploy the gateway first: it must expose the new callback and stop running the
   old DB dispatcher. Leave existing domain credentials/rows intact while stopped.
   Old producers may receive 404 for the retired `pdpa-wake` callback during the
   short handover; their consent/outbox commits are durable and will be drained by
   the new domain worker.
3. Deploy inhousesystems-service with its existing database credentials and key.
   It owns dispatch and retries, including entries captured before the release.
4. Verify both services ready, unauthenticated callback rejection, source lease
   recovery/retries in disposable tests and normal consent/read/report behaviour.
   Monitor pending outbox age; do not fabricate real consent changes for testing.
5. Remove stale PDPA/RWS URLs and passwords from the gateway workload configuration.
   Preserve the domain service's independent Secret. Do not delete a shared Secret
   or rotate roles/passwords as part of this change. EKS remains admin-owned.

Before rollback, stop the new domain dispatcher before re-enabling the old gateway
dispatcher; preserve rows and receipts. Expired leases recover naturally. Avoid
running old/new dispatchers intentionally together despite lease safety.

Gateway integration tests retain inbox receipt/clear-all coverage; domain
PostgreSQL tests now cover transactional capture rollback, unavailable receiver,
unexpired/expired leases, retry and stable event identity across lost source ACKs.

Local deployment verified 29 October 2026: both replacement images healthy; all
21 private read-only service checks passed. Gateway has no PDPA/RWS credential
variables or connections to inhousesystems. The domain service holds the observed
PDPA/RWS sessions. All five pre-existing outbox entries remain delivered with none
pending. Actual callback guards return 401 without the channel key and 400 for an
authenticated unsupported event, without creating notifications. EKS was untouched.
Private snapshots, the source-outbox backup and exact-runtime overrides are in
`.local/pdpa-outbox-owner`; keep them private for local rollback/restart.
