# ADR-001: Shared service owns RabbitMQ inbox notifications

Date: 2026-10-21. Status: accepted by the user's explicit architecture requirement.

Moving a consumer folder while leaving inbox persistence in the gateway would keep a reusable
service coupled to Workbench internals. Instead `workbench_sharedservices/notifications/in-app` owns the consumer,
private service endpoint, durable inbox, receipts and subscriptions. The user's explicit datasource
requirement is the original `search-db/workbench/public`, retaining the original five tables. Physical
storage stays in place; a restricted service login provides table-scoped ownership and isolation.
Gateway owns user authentication, application authorization, sessions and browser SSE. Module
business writes retain their own transactional outboxes. Email delivery retains its independent owner.

The service offers registered-source RabbitMQ intake and a protected HTTP API, allowing other modules
to reuse it without importing backend code. Gateway broker permissions become write-only. Existing
transport names are kept as a compatibility exception rather than renaming a populated queue during
the ownership move. Future breaking contract changes get a new queue/version.

The initial source correction pauses writers and verifies current/preserved data hashes before
reconnecting to the original source. IDs, timestamps, read state, receipts, producer outbox and broker
volume remain intact. There is no destructive reset or rotation of existing module credentials.
Backend legacy local-store code remains temporarily for explicit rollback and isolated tests; shared
mode never falls back to direct SQL on remote failures. A temporary separate database used during
extraction is stopped and retained as a rollback snapshot; it is not a runtime dependency.

Private owner-key invalidations wake gateway streams; two-second reconciliation handles reconnects
and other service replicas. No browser credential, domain ownership, session rule, approval recovery
or email behavior changes. Cloud rollout, shared secret provisioning and platform storage remain a
separate environment deployment; the local cutover does not establish cloud availability guarantees.
