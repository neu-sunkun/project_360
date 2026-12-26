# ADR-002: Group notification channels and upgrade in-app to Spring Boot 4

Date: 2026-10-21. Status: accepted by explicit user request.

Email and in-app notifications belong under `workbench_sharedservices/notifications/` for discoverability
and maintenance. `email/` and `in-app/` retain their own source, tests, POMs, contracts, APIs and images.
The aggregation-only `notifications/pom.xml` provides one build entry point without coupling service
lifecycles. Existing email deployment descriptors and chart paths remain service-relative; the root
pipeline already discovers nested descriptors recursively.

In-app moves from Spring Boot 3.5.16 to 4.0.2, matching the existing email version, while retaining Java 21.
It uses the MVC starter and AMQP auto-configuration package for Boot 4 and native Jackson 3 APIs.
Duplicate-key/trailing-token rejection and the existing JSON envelopes remain enforced. Spring AMQP 4
counts retries after the initial attempt, so `maxRetries(2)` preserves three total attempts before
dead-letter routing. The integration fixture asserts the attempt count as well as transactional rollback.

Compose project names are explicit to prevent the directory move from provisioning replacement stacks.
The active inbox broker, application, private mounts and documentation move together. Broker volume,
node name, credentials, queue/message identities, endpoints and service DNS remain unchanged.
The datasource stays search-db/workbench/public with the same restricted runtime login; no DDL or
data migration is needed for this reorganization. Backend retains its producer outboxes and authenticated SSE.

Email's existing local broker remains separate; this folder consolidation is not a broker migration.
Inbox cloud onboarding is unchanged and still needs its own deployment descriptor and platform configuration.

Migration references: [Spring Boot 4 guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide),
[Spring AMQP 4 changes](https://docs.spring.io/spring-amqp/reference/4.0/whats-new.html).
