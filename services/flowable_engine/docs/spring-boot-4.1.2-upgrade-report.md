# Spring Boot 4.1.2 upgrade report

Date: 28 October 2026, Asia/Singapore.

All 11 current Java service projects now configure Spring Boot **4.1.2**. Java
remains **21**. All 11 services have built successfully. Full-suite validation
records **561 passing tests with zero failures, errors or remaining skips** across
the completed runs, including **19 PIF tests** after its existing source mismatch
was repaired. The latest preserved JWT/transport source was additionally rebuilt
and checked through focused regressions; those reruns are listed separately.

This is a source and build update. The user explicitly selected **source updates
and report only** during the continuation. No application image was deployed,
published or replaced, and no application containers were stopped. The local
release preflight still found retained legacy writers running alongside kind on
shared volumes; a later rollout must resolve the existing single-writer and
backup gates. No EKS change was made.

## Service inventory

Paths below are relative to `C:/Projects/WorkflowSystem/`.

| Service | Project folder | Previous Boot | New Boot | Final validation |
|---|---|---|---|---|
| Workflow Service | `Source/services/workflow-service` | 4.0.2 | 4.1.2 | Build passed; 235 tests |
| Case API | `Source/services/case-api` | 4.0.2 | 4.1.2 | Build passed; 88 tests |
| Gateway | `DEV/Workbench_API/workbench_gateway_api` | 3.5.16 | 4.1.2 | Build passed; 106 tests across the full suite and separate shared-inbox contract run |
| Client360 | `DEV/WorkBench_Services/client360_service` | 3.5.16 | 4.1.2 | Build passed; 11 tests |
| Master Search | `DEV/WorkBench_Services/mastersearch_service` | 3.5.16 | 4.1.2 | Build passed; 18 tests |
| PDPA | `DEV/WorkBench_Services/pdpa_service` | 3.5.16 | 4.1.2 | Build passed; 12 tests |
| RWS | `DEV/WorkBench_Services/rws_service` | 3.5.16 | 4.1.2 | Build passed; 12 tests |
| PIF | `DEV/WorkBench_Services/pif-service` | 4.0.2 | 4.1.2 | Source mismatch repaired; build passed; 19 tests |
| Email notifications | `shared-services/notifications/email` | 4.0.2 | 4.1.2 | Build passed; 41 tests |
| In-app notifications | `shared-services/notifications/in-app` | 4.0.2 | 4.1.2 | Build passed; 10 tests |
| Export | `shared-services/export` | 3.5.16 | 4.1.2 | Build passed; 9 tests |

Every project above has its own updated `pom.xml`. The notifications aggregator
at `shared-services/notifications/pom.xml` remains an aggregator only; it is not
a Boot application or the parent of the notification services.

## Dependency updates

Maven Versions Plugin 2.21.0 updated the four property-based Boot versions and
the seven Boot parent versions. All final references are exact `4.1.2` pins.
The Boot Maven packaging plugin follows the same version through the property
or parent; generated executable jars use the updated Boot loader.

Workflow, Case API, Email and PIF also changed **springdoc 3.0.3 to 3.2.0**.
This aligns their API documentation dependency with the published Boot 4.1
compatibility matrix.

The following are versions managed by the respective Boot BOMs, rather than
new independent overrides:

| Library | Boot 3.5.16 baseline | Boot 4.0.2 baseline | Boot 4.1.2 target |
|---|---|---|---|
| Spring Framework | 6.2.19 | 7.0.3 | 7.0.10 |
| Spring Security | 6.5.11 | 7.0.2 | 7.1.2 |
| Hibernate ORM | 6.6.53.Final | 7.2.1.Final | 7.4.13.Final |
| Flyway | 11.7.2 | 11.14.1 | 12.4.0 |
| Embedded Tomcat | 10.1.55 | 11.0.15 | 11.0.27 |
| Preferred Jackson generation | Jackson 2, 2.21.4 | Jackson 3, 3.0.4 | Jackson 3, 3.1.7 |

Boot 4.1.2 also manages Jackson 2 at **2.21.7**, retained where existing code
uses it. Actual resolved libraries are recorded by the packaged jars; the table
does not mean every service uses every listed library. Existing Flowable **8.0.0**,
Case API ical4j **4.3.0**, application artifact versions, and Java 21 compiler
targets were retained. Existing explicit test dependency pins were not rewritten
as part of this upgrade; the resolved Testcontainers core used in validation is
2.0.5 through Boot dependency management.

## Boot 3 to Boot 4 compatibility changes

These changes apply to Gateway, Client360, Master Search, PDPA, RWS and Export.

### Starters and direct dependencies

- Replaced `spring-boot-starter-web` with `spring-boot-starter-webmvc`.
- Replaced `spring-boot-starter-oauth2-resource-server` with
  `spring-boot-starter-security-oauth2-resource-server`.
- Added explicit, BOM-managed Jackson 2 `jackson-databind` and
  `jackson-datatype-jsr310` dependencies for the existing internal JSON helpers.
- Gateway added test-scoped `spring-boot-restclient` and
  `spring-boot-resttestclient` for its existing HTTP startup tests.

### Application initialization and errors

- Moved JDBC and Redis exclusions to Boot 4's module packages, using
  `DataRedisAutoConfiguration` in place of `RedisAutoConfiguration`.
- Updated the security exclusion and explicitly excluded Boot 4's separate
  `ServletWebSecurityAutoConfiguration`. This preserves the existing custom
  Entra/session or private-service filters instead of installing a different
  default servlet chain. The HTTP tests verify public liveness and denial of
  missing or spoofed private identity.
- Moved the error-controller interface to
  `org.springframework.boot.webmvc.error.ErrorController`; existing error response
  construction and status handling remain.
- Updated the Rabbit exclusion in `application.yml` to
  `org.springframework.boot.amqp.autoconfigure.RabbitAutoConfiguration`.

### JSON configuration and compatibility

The old `spring.jackson.serialization.write-dates-as-timestamps` property is not
a valid Jackson 3 serialization enum and prevented application startup. It is now
configured as `spring.jackson.datatype.datetime.write-dates-as-timestamps=false`.
The HTTP mapper also selects `spring.jackson.use-jackson2-defaults=true` and keeps
the existing UTC setting.

Internal Jackson 2 helpers were retained instead of converting stored payloads
or receipt hashes to a different serializer. Six new `JsonCompatibilityTest`
classes pin the exact JSON bytes and SHA-256 hash for a fixture containing an
offset timestamp, decimal scale, Unicode, punctuation and a null value. This
protects a concrete compatibility boundary; it does not assert that every
possible payload or persisted value has been exhaustively tested.

### HTTP test migration

Gateway's `ApplicationStartupTest` now uses Boot 4's `TestRestTemplate` package
and explicit `@AutoConfigureTestRestTemplate`. Five new `ApplicationStartupTest`
classes cover the extracted services and Export, using a real embedded HTTP
server and the JDK HTTP client.

The new tests caught both the invalid Jackson property and the separately
enabled default servlet security chain before release. Their final runs passed.

Case API's existing HTTP/JWT fixture increased only its test-client read timeout
from 2 to 10 seconds after a response stream timed out under concurrent fixture
startup. Identity, signature, claim and session assertions remain. Production
timeouts, token expiry and authorization policy were not changed.

## Changed file inventory

All paths in this section are relative to the service project identified above.

| Scope | Updated or added files |
|---|---|
| Every service | `pom.xml` |
| Gateway | `src/main/java/com/workbench/WorkbenchApplication.java`; `src/main/java/com/workbench/shared/ErrorController.java`; `src/main/resources/application.yml`; `src/test/java/com/workbench/ApplicationStartupTest.java`; new `src/test/java/com/workbench/JsonCompatibilityTest.java` |
| Client360, Master Search, PDPA, RWS and Export | `src/main/java/com/workbench/ServiceApplication.java`; `src/main/java/com/workbench/shared/ErrorController.java`; `src/main/resources/application.yml`; new `src/test/java/com/workbench/ApplicationStartupTest.java`; new `src/test/java/com/workbench/JsonCompatibilityTest.java` |
| Case API | `src/test/java/com/uobkh/caseapi/access/ServiceJwtTest.java`, limited to the fixture read timeout and its comment |
| PIF compatibility repair | `src/main/java/com/uobkh/pif/order/OrderService.java`; `src/test/java/com/uobkh/pif/PifFlowIntegrationTest.java`; `src/test/java/com/uobkh/pif/extraction/KeyValueQuoteExtractorTest.java` |
| Source documentation | `README.md`; `AGENTS.md`; `HANDOFF.md`; `docs/architecture.md`; this report |
| Gateway documentation | `README.md`; `AGENTS.md`; `HANDOFF.md` |
| Four extracted domain services | Each service's `README.md` and `AGENTS.md` |
| PIF documentation | `README.md`; `AGENTS.md`, including the baseline mismatch and its compatibility repair |
| Shared documentation | `README.md`; `notifications/README.md`; `notifications/in-app/README.md`; current-version entries in `docs/project.md` and `notifications/in-app/docs/project.md` |
| Export documentation | `README.md` |

The two shared `docs/project.md` files are tracked and their current-version facts
were updated. Source's `AGENTS.md` and `HANDOFF.md` are locally ignored guidance;
they were updated for continuity without force-adding them. Historical ADR/version
statements describing earlier releases were preserved. The pre-existing
JWT/HTTP-test changes and retained legacy `shared-services/notification` tree
were not removed or reset.

Source's code graph was refreshed with `graphify update .` using AST extraction
only. The final graph has 4,204 nodes and 12,025 edges; semantic document
extraction was not run. Generated graph artifacts are separate from the release
build and do not establish runtime acceptance.

## Validation performed

Builds ran in the existing `maven:3.9.11-eclipse-temurin-21` image, using Maven
3.9.11 and Java 21.0.9. The host Java installation was not changed.

- Workflow: full `clean verify`, including Flowable/DMN, reusable workflows,
  voting, delegation, migration and recovery suites; **235 passed**.
- Case API: final `verify` with its disposable recovery database and broker
  enabled; **88 passed**, including the previously skipped recovery/snapshot
  integration cases.
- Gateway: full `verify` with disposable PostgreSQL; **105 passed and one
  environment-gated test skipped in that run**. The remaining shared-inbox test
  then ran separately against the upgraded Inbox jar and passed. Across the two
  runs, **106 distinct tests passed**, with no remaining skipped test.
- Email: full `clean verify` with Testcontainers PostgreSQL/RabbitMQ; **41 passed**.
- Inbox: final `verify` with the explicit isolated PostgreSQL/RabbitMQ fixtures;
  **10 passed**. Its built jar additionally ran on a read-only root filesystem
  with writable `/tmp` on the isolated test network; `/ready` returned success.
- Client360, Master Search, PDPA, RWS and Export: final `verify` with disposable
  PostgreSQL enabled; **11, 18, 12, 12 and 9 tests passed**, respectively.
- PIF: final `clean verify` with Testcontainers PostgreSQL/RabbitMQ; **19 passed**, including
  eight integration tests. Three integration cases were added for the repaired
  repository boundary, and the stale extraction assertion was aligned with its
  existing structured-underlying contract. The final clean build passed with
  explicit Spring test-context cleanup and clean pool shutdown before fixture
  teardown; the earlier forked-JVM timeout did not recur.
- Current JWT source refresh: Workflow `ServiceJwtTest` **5 passed**, Case API
  `ServiceJwtTest` **7 passed**, and Gateway JWT/startup/JSON checks **9 passed**.
  The transport-policy classes were rerun separately after their source was
  consolidated into the existing JWT test files: **4 per core service**. The three
  current core executable jars were rebuilt. These focused reruns preserve the
  concurrent JWT work and are not added to the full-suite total. Together these
  focused refreshes executed 33 passing tests with zero failures/errors/skips.
- The Gateway-to-Inbox contract covered recipient isolation, duplicate result
  receipt handling, gateway recreation and Clear-all receipt preservation using
  synthetic owners.

The 561-test full-suite total counts each test once across the baseline ten
services and completed PIF suite; it does not add the focused current-source
reruns or initial failed attempts. No application databases or real user/case
records were used as test fixtures. No signed-in browser acceptance, EKS rollout,
or post-release JWT acceptance was performed because no release occurred.

### Reproducing the build checks

With Java 21 and Maven available, run `mvn -B -ntp verify` in each service folder.
For both notification services together, use:

```sh
mvn -B -ntp -f shared-services/notifications/pom.xml verify
```

The existing tests opt into isolated infrastructure using these environment
variables. Supply disposable fixtures, never application database URLs:

| Test scope | Fixture environment |
|---|---|
| Gateway and extracted database suites | `JAVA_TEST_DATABASE_URL` |
| Case recovery/snapshots/broker | `RECOVERY_PROBE_DB_URL`, plus the existing fixture broker hostname/user contract |
| Inbox integration | `INBOX_TEST_DATABASE_URL`, `INBOX_TEST_RABBITMQ_HOST`, `INBOX_TEST_RABBITMQ_PORT` |
| Gateway-to-Inbox contract | `CASE_RESULT_TEST_INBOX_URL` pointing to the isolated upgraded Inbox |
| Tests using Testcontainers from a build container | Docker socket access and `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal` on this Docker Desktop setup |

The temporary fixture database and broker used a dedicated Docker network with
no published host ports. The temporary Inbox server, database, broker and test
network were removed after validation; no application containers were removed.
All 11 tested executable jar manifests independently report
`Spring-Boot-Version: 4.1.2`.
Validation logs, initial-state metadata, artifact/test summaries and helper
scripts are private under ignored `Source/.local/spring-boot-4.1.2-upgrade/`.

## PIF baseline mismatch and compatibility repair

The initial PIF compilation failed at four `OrderService` call sites because its
`OrderRepository` contract had already changed:

| Call site | Service calls | Repository currently exposes |
|---|---|---|
| `OrderService.java:63` | `list(limit, offset)` | `list(Collection<Status>, limit, offset)` |
| `OrderService.java:71` | `count()` | `count(Collection<Status>)` |
| `OrderService.java:118` | `updateFields(id, version, fields, time)` | That method is absent |
| `OrderService.java:137` | `markSubmitted(id, version, actor, time)` | Requires an additional `Map<String,Integer>` argument |

An isolated source copy compiled with the previous versions using:

```sh
mvn -B -ntp -Dspring-boot.version=4.0.2 -Dspringdoc.version=3.0.3 compile
```

That compilation produced the same diagnostics, establishing an existing source
inconsistency rather than a Boot 4.1.2 API change. At the user's request to
continue, the service calls were reconciled with the existing repository API:

- `list` and `count` receive an empty status collection, preserving all-status
  browsing and count semantics.
- Field edits use `updateContent` with `withContent`, retaining the existing
  clients, underlyings and internal fee remarks. Row locking, optimistic version
  checks and transactional audit writes remain.
- Submission passes the order's existing template-version metadata to the
  repository. It does not invent template versions, add a notification lookup,
  or change the existing notification-sending policy.

Three added PostgreSQL integration tests verify extended-content preservation,
stale-version rejection with one edit audit, repeat submission with one decision
audit and retained metadata, and all-status paging/count behavior.

The first full run then exposed an existing stale extractor assertion expecting
an `underlyings` string in the generic field map. The current extraction contract
already returns a structured list. The test now checks the exact two tickers,
names, initial spot prices and `FREE_TEXT` source, and verifies that no flattened
field is emitted. The extraction implementation was not changed.

The PIF integration class also explicitly closes its Spring context after the
class, before disposable infrastructure is torn down. This addresses the
scheduled-work/JVM-shutdown noise observed at fixture cleanup; production
scheduling and shutdown configuration are unchanged.

The baseline logs remain `pif-verify.log` and `pif-baseline-compile.log`; the repair
validation is recorded in `pif-repaired-final-verify.log` and
`pif-clean-final-verify.log` under the private evidence
directory. No schema, migration, public API, recipient selection or new background
processing was introduced by this repair. Runtime impact: **no platform changes**.

## Runtime impact and release status

No new platform resources, public endpoints, hosts, ports, Secrets, service
accounts, permissions, timers or application schema migrations were introduced.
Java 21 build/runtime image selections, existing data mounts, TLS and all
Entra/session/RBAC/Case/task checks were retained. The Jackson changes are
packaged application defaults; they require no new operator environment value.

The upgraded persistence/web/security libraries require a new application image
and normal rollout validation. Existing migration/preflight gates must still run
before image replacement even when no new application migration is expected.
Startup time, health/readiness, graceful shutdown and memory behavior must be
checked in the real deployment; test/build success is not that acceptance.

The read-only local preflight found all of the following running:

- kind Gateway/Workflow/Case deployments using their existing images;
- retained Java Gateway container `workbench_gateway_api-api-1`;
- retained Node Gateway `workbench_appshell-backend-1`;
- retained Node PIF worker `workbench_appshell-pif-service-1`.

The legacy containers mount the retained `workbench_appshell_pifdata` and/or
`workbench_appshell_exportdata` volumes. The kind Gateway also retains its PIF
and export host-path bridges. This conflicts with the documented single-writer
release invariant and supersedes the older assumption that those containers were
stopped. Their data or running state was not changed by this upgrade.

At the user's explicit source-only choice, no application Docker images were rebuilt/published for release,
no serving image was replaced, and no initial kind preparation or legacy Compose
cutover was rerun. Local/EKS rollout and signed-in business acceptance remain
outstanding. At the user's subsequent request, the upgrade implementation, tests
and tracked documentation are staged across the eight owning repositories.
Previously staged JWT/HTTP-test work is preserved in Source and Gateway; their
indexes therefore also contain those independent changes. No commit or push.

Local ignored Source guidance, the pre-existing untracked Gateway `HANDOFF.md`,
generated build/graph/evidence files and the retained legacy
`shared-services/notification/` folder are excluded from the upgrade staging.

## Remaining work

1. Coordinate the existing legacy-writer shutdown and backup gates before a later local
   release; preserve the current kind Secrets, projections, TLS and storage.
2. Build affected application images with new tags, retain rollback images, run
   the existing migration/preflight entrypoints, and replace only affected active
   workloads through their current deployment path.
3. Verify health/readiness and run the local JWT contract helper after the core
   service release. Complete signed-in Cases/task/delegation and relevant module
   acceptance separately. EKS remains operator-owned.

## References

- [Spring Boot 4 migration guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)
- [Spring Boot 4.1 release notes](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.1-Release-Notes)
- [Spring Boot system requirements](https://docs.spring.io/spring-boot/system-requirements.html)
- [Managed dependency coordinates](https://docs.spring.io/spring-boot/appendix/dependency-versions/coordinates.html)
- [springdoc compatibility matrix](https://springdoc.org/#what-is-the-compatibility-matrix-of-springdoc-openapi-with-spring-boot)
- [Local JWT deployment and rollback runbook](runbooks/local-workflow-cases-jwt.md)
