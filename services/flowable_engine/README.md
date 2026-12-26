# Workflow Platform

Workflow Service and Case API target Java 21, Spring Boot 4.1.2 and springdoc 3.2.0.
The [Spring Boot upgrade report](docs/spring-boot-4.1.2-upgrade-report.md) records all
11 service projects, compatibility changes, test results and release blockers.
Source dependency versions do not establish the versions running in deployed images.

Local Gateway, Workflow and Case API now run in JWT mode in Docker-backed kind,
with existing localhost URLs, databases, brokers and data volumes retained.
See the [local runtime/rollback runbook](docs/runbooks/local-workflow-cases-jwt.md)
and [functional/technical specification](docs/workflow-cases-service-jwt-functional-technical-spec.md).
Legacy Compose application containers remain stopped for coordinated rollback.

Cases now supports session-scoped stable database result sets while paging.
Later-page updates prompt Refresh; paging retains the saved rows/order/count.
Refresh resets to page1 with the same filters; applying filters creates a new set.
Gateway session verification ends access on timeout/revocation; bounded existing
recovery cleans temporary snapshots. Release gateway, gated Case API V10, then
DEV mfe-cases. See [stable browsing](docs/decisions/ADR-024-session-scoped-case-browsing.md).

Cases now supports session-scoped stable database result sets while paging.
Later-page updates prompt Refresh; paging retains the saved rows/order/count.
Refresh resets to page1 with the same filters; applying filters creates a new set.
Gateway session verification ends access on timeout/revocation; bounded existing
recovery cleans temporary snapshots. Release gateway, gated Case API V10, then
DEV mfe-cases. See [stable browsing](docs/decisions/ADR-024-session-scoped-case-browsing.md).

Case API V9 now captures durable creator alerts for distinct APPROVED, REJECTED,
COMPLETED and CANCELLED status updates. Result intent commits with status/history;
retries and Clear all retain deduplication. Release gateway result intake first,
then gated Case API only. See [creator results](docs/decisions/ADR-023-durable-case-creator-results.md).

Case API V9 now captures durable creator alerts for distinct APPROVED, REJECTED,
COMPLETED and CANCELLED status updates. Result intent commits with status/history;
retries and Clear all retain deduplication. Release gateway result intake first,
then gated Case API only. See [creator results](docs/decisions/ADR-023-durable-case-creator-results.md).

Cases recovery now commits broker work before ACK and records notification
revisions with status/history (Case API V8). Authorized revision signals and UI
read retries replace healthy protocol-2 Cases browser polling. Backend recovery
remains. Run Case API tools.MigrateApplication before replacing its image; serving
Flyway is disabled. Release Case API then DEV mfe-cases only. See
[ADR-022](docs/decisions/ADR-022-case-recovery-revisions.md).

Availability periods remain owner-managed: only the persisted owner may change
one. Every authenticated Delegation user can now view colleagues' periods in their
current exact nonempty Entra department through the read-only department table.
Self is excluded; scope/filter/order precede count/paging (25 maximum). Missing
or unverified department denies this view. Cross-owner audit, metadata, attention
and management permissions are unchanged. Workflow Service then mfe-delegation1.3.3
release; no schema/platform change. See [availability policy](docs/availability-delegation.md)
and the [Delegation user and module guide](docs/delegation-user-guide.md) for usage,
capabilities, limitations and troubleshooting.

Approval and rejection thresholds are validated against the selected group's
current member count in the editor and again during Validate/Publish. Drafts can
retain incomplete settings; published XML and active voter snapshots stay fixed.
Release Workflow Service then DEV frontend only; no schema/platform change.

Approval-group choices now use only active LOCAL RBAC groups with enabled members, managed in Access
Rights (2026-10-22). Existing saved Entra/legacy group IDs and voter snapshots
remain unchanged. This catalogue/UI refinement deploys Java gateway and DEV
frontend/Cases only; Workflow Service and database need no replacement/migration.

Workflow/Cases RBAC and live changes (2026-10-22, Phase 1/2 extension) add RBAC
group selection, a department-only superadmin delegation exception, creator/action
case visibility and durable RabbitMQ/SSE invalidations with slower recovery
checks. See [changes and rollout](docs/workflow-cases-live-rbac.md) and ADR-021.
V21 and the gateway integration precede activation. The approved local rollout is
healthy: gateway, Workflow Service, Case API and the three affected UIs are active,
with the separate inbox/broker. PDPA remains deferred; its database was not
created. The legacy PIF writer is retained stopped after a PIF-only backup.
Earlier feature-specific release notes below describe their original scope.

Task reads add a backward-compatible canApprove display hint for the validated
assigned Entra approver; group tasks reuse canVote. Cases hides approval controls
from other viewers while retaining progress. No extra queries/schema/platform
change. Release Workflow Service then mfe-cases for this display contract.

Supervisors can change a paused, vote-free group-voting stage's group from Cases.
Creator exclusion, directory checks and both thresholds remain. Native voter
tasks and before/after audit commit atomically. Active/decided groups stay fixed.
Release Workflow Service then mfe-cases only; no schema/platform change. See
[group voting](docs/group-voting.md).

For a business-facing explanation, examples, current limits and proposed next
steps, see the [multiple-instance approval guide and wishlist](docs/multi-instance-approval-guide-and-wishlist.md).

New timed delegation periods accept the current whole minute, and still reject
earlier minutes. Validation repeats after eligibility checks and participant
locks so a stale one-minute window cannot be saved. DEV Delegation1.1.4 defaults
to current Singapore time and end=start+1 minute. No schema/platform change;
deploy Workflow Service first, then only mfe-delegation.

Delegation audit page and CSV now show only events linked to currently active,
pending Flowable tasks, including Needs attention. Period-only configuration,
completed/cancelled/suspended and missing-task events remain stored unchanged.
Filtering uses public engine APIs before count/order/paging in one read snapshot;
existing Singapore/status sorting and personal authorization remain. Release
Workflow Service then DEV mfe-delegation1.1.1 only. No schema/platform change.

Timed availability adds minute-precision Singapore start/end times with an
exclusive end and legacy whole-day compatibility (V19/V20). Work is event-driven;
the 60-second fallback scans due periods and retries, without requeuing unchanged
tasks or polling Entra. Completed work receipts default to24 hours with hourly
bounded cleanup; audit history stays immutable. Workflow Service SQL sessions
display timestamptz in Asia/Singapore, preserving the absolute instants.
Gate V19/V20, release Workflow Service, then DEV mfe-delegation1.1.0. Enable timed
creation only after every serving replica is time-capable; see
[availability/delegation](docs/availability-delegation.md) and ADR-020.

Delegation revalidation no longer records an existing cover as a new assignment
after an eligibility outage. Matching task/rule/period/assignee recovery restores
Active and appends one verification event; routine checks across days stay silent.
No repeated assignment alert or task-delegated event. Release Workflow Service
only with the existing migration gate/overrides; no schema or platform change.

Delegation audit sorts globally by Singapore calendar day descending, verified
case-number presence first, then status priority: ACTIVE, NEEDS_ATTENTION,
SUCCEEDED, RETURNED, SUPERSEDED, APPROVED, REJECTED, REVIEWED, CLOSED, SKIPPED.
Time/id descending break ties. UI/CSV use Status; JSON/filter outcome stays
compatible. Release Workflow Service then DEV mfe-delegation 1.0.14 only;
no schema or platform change.

Delegation audit reads add optional historical periodFromDate/periodToDate for
the simplified name-based detail card in DEV mfe-delegation 1.0.8. Dates come from
the saved period snapshot at/before each event; later edits do not relabel history.
All raw IDs/snapshots and CSV fields remain retained. Release Workflow Service
then mfe-delegation only; no schema or platform change.

Automatic delegation excludes native TEST executions, including reusable children,
and records a deduplicated skip audit. Pending legacy automatic test cover returns
to its original owner when the recorded assignment still matches. Delegation
audit/CSV add native execution origin and Case number without inferring from key
format. Release Workflow Service then mfe-delegation1.0.5; no schema/config change.
See [delegation policy](docs/availability-delegation.md).

Base group voting is a Phase 1/2 extension: distinct Entra votes, approval and
rejection thresholds, original-creator exclusion and a visible pause when the
policy cannot be met. New group choices come from Workbench RBAC. Existing local
group references still resolve at runtime. Escalation is deferred. Gate V17/V18
before Workflow Service replacement, then release the DEV
Workbench frontend and Cases UI. See [group voting](docs/group-voting.md).

Delegation uses independently validated Entra user access tokens in DEV/EKS.
No recovery Secret is required to open/save delegation. Incident recovery keeps
its separate server-key checks; existing key mounts remain available. Helm still
gates application migrations before rollout. See [authentication setup](docs/delegation-eks-trust.md)
and [ADR-018](docs/decisions/ADR-018-delegation-entra-token-authentication.md).

Delegation candidate queries sort by Entra display name before paging. No schema/configuration/platform change; see docs/availability-delegation.md.

Availability and delegation is a Phase 1/2 extension: independent unavailable dates, Singapore/exact-department/shared-group cover, assigned Approval/Review coverage, supervisors, personal alerts and immutable searchable audit. UI: independently deployed DEV Workbench `mfe-delegation`. See [feature and migration requirements](docs/availability-delegation.md) and ADR-017.

## Dependency review (2026-10-15)

Phase 1/2 authoring now prepares a single parent draft when a pinned DMN or reusable workflow publishes a newer version. Untouched prepared drafts select latest published pins; opened/author-edited drafts retain their XML and queue explicit review. Workbench displays Needs review in its existing Status column, followed by ordinary Draft rows, with a pending-update banner and optional personal watch alerts. Published versions and running processes remain pinned. See [dependency review](docs/workflow-dependency-review.md) and [ADR-016](docs/decisions/ADR-016-workflow-dependency-review.md).

Workflow Service application migrations now run as an explicit gated command, before application replacement; runtime Flyway is disabled. Preserve every live Compose override, including the local case-inbox publisher override. Workbench watch tables have a separate API-owned gated migration. No shared Notification Service change is required.

## Incident case and event context (2026-10-15)

Workflow incident reads add optional caseNumber, activityName and activityType.
Case numbers come from explicit CASE origin on the root execution (or recorded
failed start); readable step/event labels use the exact published BPMN version.
No schema or Notification/Case API change is needed. Release Workflow Service
before the DEV Workbench SPA; see docs/execution-recovery.md.

Execution Monitor also accepts optional incidentId for exact incident navigation
when no case number exists. Rolled-back test/API starts use their persisted
incident UUID; existing executions use the recorded root and recovered starts
follow the recorded recovery process. No workflow-key-only fallback is used.

## RabbitMQ DLQ application feature retired (2026-10-13)

The user requires Flowable job recovery only. DEV Workbench removes the RabbitMQ
Notification DLQ UI and redirects its old child route to Workflow Incidents.
Workflow Service's native recovery and existing execution/notification outcome
projection remain unchanged; this Source checkout needs no code/schema rebuild.
Shared Notification removes capture/replay application code, preserves archived
V2-V4 data and adds payload-free V5 intake outcomes to retain failure visibility.
Its broker safety queues and normal email delivery remain. SMTP retry retains its
separate authenticated service boundary. Personal case alerts/inbox/SSE and Phase
1/2 ownership remain unchanged. Earlier RabbitMQ DLQ UI instructions are historical
and superseded by this scope; see Notification ADR-002 and DEV workflow-incidents.md.


## Cases created-date search (2026-10-12)

The DEV Workbench Cases list supports optional Created from/Created to dates
alongside text search. Case API filters all stored records and counts/paginates
matching results using inclusive Singapore calendar days. Existing no-filter
requests and the compatibility array endpoint retain their contracts. This is
Phase 1/2 maintenance; no migration or Workflow/Notification change is required.
Build/release Case API before the independent Cases UI; see
[search contract and verification](docs/case-api.md#created-date-search-2026-10-12).

## Case interaction alerts (2026-10-08)

Phase 1/2 now includes opt-in durable case interaction alerts in the Workbench
personal inbox, with authenticated SSE to the shared navbar. Assigned users take
priority; unassigned candidate-group tasks notify all enabled mapped Entra members.
See [configuration, deployment and limitations](docs/case-interaction-notifications.md)
and [ADR-015](docs/decisions/ADR-015-case-interaction-inbox-sse.md).
This extension changes Workflow Service (additive V12) and the current Workbench
checkout at `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on `dev`
(local hosting moved from Updated_WorkbenchGateway on 2026-10-12);
Case API and shared Notification Service remain unchanged. In that current UI
checkout, Workflow/Email are compiled into the Workbench SPA and Cases remains
`mfe-cases`. Older independent-UI descriptions below describe the donor checkout.

> **Requested target (2026-10-07; migration pending):** one frontend repository
> with one React application and no MFE, plus one backend repository containing
> the full Express gateway and independently buildable services. See the
> [split analysis and migration sequence](docs/frontend-backend-repository-split.md)
> and [ADR-013](docs/decisions/ADR-013-single-frontend-backend-repositories.md).
> Current Phase 1/2 status, runtime layout and commands below remain unchanged.

> **Repository boundary (2026-10-02):** Workflow Service and Case API remain in
> this checkout under `services/`, with their messaging contract and database
> initialization under `contracts/` and `infrastructure/`. This checkout's
> Compose file runs both APIs and their PostgreSQL container. The Workbench
> shell, eight independently deployed UI apps and browser gateway live at
> the `feature/workbench_gateway` Workbench checkout at
> `C:\Projects\WorkflowSystem\UI\WorkBenchGateway\workbench_appshell_gateway`.

A case and workflow platform built around React, bpmn-js, dmn-js, independent Spring Boot services, Flowable and PostgreSQL.

All eight migrated Workbench UI apps now adapt to their mounted workspace on
desktop and narrow screens, including pagination, list cards, forms and designer
panels. See the sibling Workbench README and HANDOFF for UI builds and verification.
This presentation update does not change the services or their API contracts.

The seven UIs use Workbench's existing manifest-based mount/unmount loader,
like Client 360, Inhouse Systems, Master Search and PIF, with independent
images and isolated styles rather than app-composition iframes. See Workbench
ADR-003. Browser APIs still pass through the authenticated Workbench gateway.

## Current status

**Phase 1 and Phase 2 are implemented (verified 2026-09-24).** Phase 2 adds explicit asynchronous notification activities plus durable business-day reminders. This repository owns Flowable timers, a Transactional Outbox and confirmed publication; template management and delivery are delegated to the separately deployed shared Notification Service.

Optional directory approvers use `null` for no selection. Workflow Service handles
cleared user cells during both direct and pinned BPMN decision execution, including
already-published versions; callers need not replace them with empty-string IDs.
See [DMN guidance](docs/dmn-decisions.md#optional-directory-output-runtime-compatibility-2026-10-06).

The working platform supports:

- an independently deployable Case API that owns business cases, request types, business status and workflow correlation
- Case API selection and start of the configured published `MAIN` workflow; the frontend never submits a workflow key
- immutable `{PREFIX}-{YYYYMM}-{SEQUENCE}` case numbers with 1–5 uppercase alphanumeric prefixes and seven sequence digits
- atomic PostgreSQL counters per numbering-scheme version and calendar year; the displayed month does not reset the sequence
- effective-dated, audited numbering versions; a new prefix starts a new series without changing historical case numbers
- retryable `SUBMITTED` / `PENDING_START` state when Workflow Service start is unavailable
- a catalogue-backed BPMN **Update case status** activity that calls the Case API rather than writing its tables
- server-paged case list/create/detail and responsive request-type administration; every immutable prefix version appears in a grid, opens a configuration detail with a paged audit timeline, and uses always-visible actions plus accessible success/error prompts
- case detail that identifies the pinned main workflow, the workflow currently executing (including an active reusable child), and the current step; places the fixed highlighted main-workflow diagram directly below the summary and opens an executed reusable child only after the user selects its Call Activity or accessible open control; presents the three newest plain-language process milestones with an expandable full timeline; shows submitted Case data in a readable field/value table with nested objects and lists; and keeps Approval progress compact with only its three summary cards until the user expands the decision/action details. Pending is the number of required decisions still remaining, not merely the number of tasks active at once, and becomes zero after rejection
- case-level approval actions that show resolved assignees/candidate groups, allow one-click approval or rejection when exactly one task has an exact workflow assignee, and synchronize engine wait/completion state back to the case
- responsive Business Calendar administration with server-generated immutable `CAL-000001`-style codes, immutable effective-dated versions, configurable working weekdays, manual holidays/closures/working-day overrides, append-only before/after edit history and a published-version business-date calculator
- reviewed government `.ics` holiday import, including MOM exports with blank separator lines or a UTF-8 BOM: upload creates a persisted preview of new/duplicate/conflicting/invalid dates, confirmation changes only the editable draft, and import provenance retains a SHA-256 fingerprint plus source metadata

- blank-canvas `MAIN` and `REUSABLE` workflow authoring with bpmn-js
- blank Decision Table creation and editing with dmn-js
- application-owned drafts, reopen/save, validation, immutable publication and later draft versions
- copy of any `MAIN` or `REUSABLE` workflow into an independent version 1 draft after the author supplies a new name; the source definition and its version history remain unchanged
- latest published BPMN/DMN inspection with a one-click Edit action that creates the next versioned draft; every published historical version can also be opened as an exact read-only snapshot, and published BPMN nodes expose their saved settings in a read-only details panel
- append-only workflow/DMN definition audit timelines for create, copy, metadata, draft-save, draft-create, publish and draft-only delete commands; events are committed with the definition change and store a content fingerprint rather than duplicating definition XML
- guarded deletion of workflow and decision definitions that have never been published
- application-owned decision definitions with stable keys, immutable published versions, validation and direct evaluation
- a curated palette for start/end events, user tasks, internal service tasks, Business Rule Tasks, gateways, wait states and Reusable Flow Call Activities
- user-task and reusable-flow property editing without Java/Spring implementation details, including expression-based assignee/candidate-group routing
- published decision/version selection and explicit input/output mappings on Business Rule Tasks
- native Flowable Call Activity execution with explicit input/output mappings
- embedded Flowable DMN execution with deterministic published decision-version binding
- exact reusable child-version binding at parent publication time
- direct and indirect dependency-cycle rejection
- published MAIN process start, user-task claim/complete, history and runtime diagram data
- a responsive Execution Monitor with server paging, failed-start visibility, failure reasons and authenticated supervisor recovery; failed starts restart on their original published version and dead-letter jobs resume the existing execution. Case starts retry through Case API. See [recovery setup](docs/execution-recovery.md).
- a read-only Process Execution timeline that merges Flowable activity history with append-only start/claim/approval/rejection audit events across reusable child processes
- durable execution incidents retained independently from rolled-back commands, with occurrence history, safe error metadata, correlation IDs, async-job/dead-letter capture and global/process-scoped read APIs
- in-designer test runs for an exact published MAIN workflow version with JSON variables
- runtime approval testing that discovers active parent/immediate-child user tasks, supports claim, and completes them as approved or rejected
- runtime navigation back to the originating workflow or the workflow list
- an accessible application shell using the TODP reference's navy, red and neutral visual system across workflow, decision, designer and runtime screens, with workspace responsiveness across all eight Workflow and Email apps, including designers, forms and history/detail views
- PostgreSQL persistence for application and Flowable state
- an explicit BPMN **Send notification** activity whose author selects an exact shared template version, recipients/groups and process-to-template mappings
- an explicit non-interrupting **Reminder notification** boundary timer for pending User Tasks; it resolves a published Business Calendar through Case API, retains the exact calendar version and due instant, cancels when the task finishes first, and records scheduled/triggered/skipped/cancelled audit outcomes
- an application-owned Transactional Outbox that commits notification intent with Flowable execution state
- durable RabbitMQ publication using the shared `notification.send.v1` contract, persistent messages, mandatory routing and correlated publisher confirms
- a read-only template-catalogue adapter to the separately deployed shared Notification Service, which owns rendering, recipient groups, delivery retries, DLQ and SMTP
- a Workflow Platform-owned visual Email Template Configuration module deployed as a separate UI app; its Case Configuration-style list/detail flow creates immutable versions, shows exact historical configuration and presents a version-creation audit timeline through the existing shared Notification Service API without changing that service

Workbench provides the current browser authentication and gateway boundary.
An authenticated public external API boundary and domain authorization remain future
work. Entra user/contact selection is available as an opt-in directory provider.

## Architecture

```text
Workbench frontend (:5173)
      |-- eight independently built UI apps (:5178–5185)
      `-- Workbench backend gateway (:4000)
              |-- case operations/configuration --> Case API (:8081)
              |                                      |-- case_application schema (Flyway)
              |                                      `-- selects/starts top-level workflow over HTTP
              `-- workflow design/runtime -------> Workflow Service (:8080)
                                             |-- application schema (Flyway)
                                             |-- Flowable BPMN + DMN 8 / flowable schema
                                             `-- notification outbox
                                                        |
                                                        v
                                              shared RabbitMQ (:5672)
                                                        |
                                                        v
                                      Shared Notification Service (:8082)
                                             (separate repository)

Workflow and case persistence uses PostgreSQL (:5433 host / :5432 container). The shared Notification Service owns its separate database and delivery infrastructure.
```

BPMN XML and DMN XML are the canonical executable representations. Saving a draft never deploys it. Publication validates the model, resolves application-level reusable-flow and decision references to exact immutable versions, and deploys through Flowable APIs. Published versions are immutable: the UI's Edit action creates the next draft rather than changing published XML.

Runtime observability is intentionally layered. Flowable remains the source of engine activity history and of the server-paged root-execution list; `application.execution_audit_event` records application commands and outcomes; `application.execution_incident` is the current incident projection; and `application.execution_incident_event` retains the append-only occurrence/resolution history. New starts carry Flowable-native reference metadata identifying `CASE`, `TEST` or `API` origin without creating a second execution registry. Audit records never copy process-variable maps, BPMN/DMN XML, secrets or stack traces.

See [architecture](docs/architecture.md), [messaging and notifications](docs/messaging.md), [shared notification integration and reminder usage](docs/shared-notification-service-integration.md), [Case API and numbering](docs/case-api.md), [designer](docs/workflow-designer.md), [DMN decisions](docs/dmn-decisions.md), [Flowable integration](docs/flowable.md), and [reusable workflows](docs/reusable-workflows.md).

## Technology versions

- Java 21
- Spring Boot 4.1.2
- Flowable Open Source 8.0.0
- PostgreSQL 18.6
- RabbitMQ and SMTP infrastructure are supplied by the shared Notification Service deployment
- React 19.3.0
- TypeScript 7.0.2
- Vite 8.3.0
- bpmn-js 18.28.0
- dmn-js 17.10.2
- ical4j 4.3.0 for iCalendar parsing
- Maven, Flyway, JUnit 5, Testcontainers and Vitest

## Run locally

Prerequisites: Docker Desktop with Compose and the sibling shared Notification Service repository. Port 5433 is used by default to avoid common local PostgreSQL conflicts.

```powershell
Set-Location C:\Projects\project_360\services\notification_email_service
.\deployment\initialize-execution-recovery.ps1
docker compose up --build -d

Set-Location C:\Projects\project_360\services\flowable_engine
docker volume create workflow-platform_workflow-postgres-data
docker compose up -d workflow-postgres
docker compose build workflow-service case-api
docker compose run --rm --no-deps --entrypoint java workflow-service '-Dloader.main=com.uobkh.workflowplatform.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose run --rm --no-deps --entrypoint java case-api '-Dloader.main=com.uobkh.caseapi.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose up -d workflow-service case-api

Set-Location C:\Projects\WorkflowSystem\DEV\Workbench\workbench_appshell
.\deployment\deploy-local.ps1 -Services @('frontend')
docker compose ps
```

Open:

- Workflow Editor: http://localhost:5173/workflow/workflows
- Workflow API: http://localhost:8080/swagger-ui.html
- Case API: http://localhost:8081/swagger-ui.html
- Workflow Service health: http://localhost:8080/actuator/health
- Case API health: http://localhost:8081/actuator/health
- Shared Notification Service health: http://localhost:8082/actuator/health
- Email Templates in Workbench: http://localhost:5173/workflow/email-templates
- RabbitMQ management: http://localhost:15672
- Mailpit inbox: http://localhost:8025

Stop Workbench, then the API stack, without deleting data:

```powershell
Set-Location C:\Projects\WorkflowSystem\UI\WorkBenchGateway\workbench_appshell_gateway
docker compose down
Set-Location C:\Projects\project_360\services\flowable_engine
docker compose down
```

The API stack reuses the external named volume
`workflow-platform_workflow-postgres-data`; Compose does not remove that volume.
Do not delete it manually because it contains definitions, cases and history.

Native development guidance is in [local development](docs/local-development.md).

Each deployment unit has its own build context, POM/package manifest, Dockerfile, image and runtime configuration. These commands do not build the other backend services:

```powershell
Set-Location C:\Projects\project_360\services\flowable_engine
docker compose build case-api
docker compose run --rm --no-deps --entrypoint java case-api '-Dloader.main=com.uobkh.caseapi.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose up -d --no-deps case-api
docker compose build workflow-service
docker compose run --rm --no-deps --entrypoint java workflow-service '-Dloader.main=com.uobkh.workflowplatform.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose up -d --no-deps workflow-service
```

## Deploy to EKS dev

For an existing local stack, pass every saved Compose overlay to build, migration
and replacement, using the running container's Compose labels as the inventory.
The base-only examples above describe a fresh base setup. Case API serving
startup does not migrate; a failed migration gate must leave its old container
running. Its dev Helm chart performs the same gate in a separate pre-install/
pre-upgrade Job, before the serving Deployment changes.

Each service has its own `deployment/` folder with a build descriptor, Helm chart, environment values, and a
deployment Dockerfile. The image copies the JAR produced by `mvn -B -ntp verify` into the UBI OpenJDK 21 runtime.
See the [GitHub deployment inputs](../../README.md#eks-deployment) for Neusoft's AWS CodePipeline setup.

| Release | Service | Database on the shared dev RDS instance | Talks to |
|---|---|---|---|
| `workflow-service` | `workflow-service:8080` | `workflow` (schemas `application`, `flowable`) | `case-api`, `notification`, RabbitMQ `notification-rabbitmq` as `workflow-service` |
| `case-api` | `case-api:8081` | `case_api` (schema `case_application`) | `workflow-service` |

- Deploy the shared-services `notification` release first. Workflow Service publishes to its broker, and reads
  its RabbitMQ password from that release's `notification-dev-credentials` Secret.
- Dev runs with the local sample user directory (`USER_DIRECTORY_PROVIDER=local`) and no authentication, until the
  Entra app registrations exist.
- Nothing is exposed outside the cluster. From the office network:
  `kubectl --context 360-dev -n dev port-forward svc/workflow-service 8080:8080`, then
  http://localhost:8080/swagger-ui.html (use `svc/case-api 8081:8081` for Case API).

## Test

Backend (requires Java 21, Maven and Docker for the PostgreSQL integration tests):

```powershell
mvn -f ../workflow_service/pom.xml -B -ntp clean verify
mvn -f ../case_api_service/pom.xml -B -ntp clean verify
```

Frontend (from the `feature/workbench_gateway` Workbench checkout):

```powershell
Set-Location frontend/workflow-platform
npm ci
npm test
npm run build
```

The editor is verified independently from `frontend\email-template-editor`
with the same `npm test` and `npm run build` commands.

The acceptance suite covers workflow composition and copying, exact historical workflow/DMN versions, append-only definition audit, DMN behavior, shared notification command creation, business-day reminder scheduling/cancellation/triggering, case-number formatting, year-keyed allocation, prefix validation and stable database pagination. Business Calendar coverage verifies weekend/holiday exclusion, working-day overrides, zero-day behavior and safe parsing of explicit all-day/multi-day ICS events. PostgreSQL checks cover database-level mutation guards, while the case-number Testcontainers test covers same-year cross-month continuation, yearly reset, independent schemes and concurrent uniqueness when Docker is available. Frontend tests cover historical viewers/timelines, authoring/runtime behavior, MAIN/REUSABLE copy actions, notification/reminder properties, case pagination, Case detail workflow/approval/timeline presentation, fixed runtime diagrams, Business Calendar navigation/create behavior and shared navigation. End-to-end delivery verification requires both repositories and follows the shared-service integration guide.

## Repository structure

[Workflow Service](../workflow_service/) and [Case API](../case_api_service/) are separate Spring Boot applications. Run the Maven commands above from this folder. The joint Compose stack, messaging contracts, PostgreSQL initialization and deployment runbooks stay here. See the [service directory](../README.md) for the other components.

## Known limitations

- X-Actor is attribution only. General domain authorization remains deferred; execution recovery requires the scoped authenticated Workbench sup boundary and dedicated server credentials described in execution-recovery.md.
- Case screens never ask the user to type an approver identity. Direct approval or rejection requires an exact User Task assignee resolved by the workflow; candidate-group claims require authenticated membership and therefore remain unavailable from Case screens until authentication is implemented.
- One User Task represents one decision/completion. Candidate groups provide any-one-of-many eligibility, not multiple required votes. With the current shared `approved` completion variable, the safest all-must-approve model is separate sequential User Tasks with an approval/rejection gateway after each; dynamic multi-instance approval authoring is not yet exposed.
- The Case detail approval total follows the selected execution route in exact pinned BPMN and reusable workflows, excluding unselected exclusive branches while retaining later sequential and parallel approvals. Pending is required decisions minus recorded approvals; rejection or terminal outcomes reduce pending to zero. Unknown alternative-route/repeated-approval totals are labelled instead of summed. This projection is owned by DEV Workbench Cases; Source APIs/schema remain unchanged.
- Case detail links to its pinned Process Execution history. The Case list intentionally remains focused on business work and does not add another execution column; operators use the global Execution Monitor for cross-case investigation.
- Case configuration is presented as administrative UI but is not yet protected by real roles because authentication is deferred.
- Business Calendar administration likewise uses caller-supplied `X-Actor` attribution until authentication is implemented. ICS recurrence rules are surfaced as invalid preview items and require an expanded source file; raw uploaded files are not retained after their fingerprint and reviewed import items are persisted.
- Reminder notification supports one-shot or bounded recurring business-day reminders with an optional final reminder and automatic workflow rejection deadline. Entra recipient-directory selection is available through the opt-in Workflow Service provider; task authorization remains deferred. See [reminder usage and task actions](docs/tasks/2026-10-01-task-actions-recurring-reminders.md).
- The synchronous start retry has no cross-service idempotency key yet; an ambiguous network timeout could require operator reconciliation before retry.
- Case screens explicitly synchronize generic engine state for the visible page on load and after approval actions, with at most five concurrent refresh calls. Waiting at an approval remains workflow `RUNNING` while business status is `PENDING_APPROVAL`; `SUSPENDED` is reserved for a real explicit process suspension. Workflows still use **Update case status** where domain-specific business status beyond approval/running/completion must be reported; there is no background event-driven projection.
- The Case list is server-paged at 25 rows by default (50/100 are selectable) but does not yet provide search or filtering.
- All eight Workflow and Email apps fit their measured Workbench workspace. Lists use internal scrolling and labelled mobile cards with visible actions/pagination; forms, histories and designer panels scroll inside the workspace when needed.
- The internal activity catalogue contains a deliberately small demonstrator action.
- The runtime viewer exposes the selected process plus parent/child links; it does not render a combined multi-process canvas.
- Notification recipients are explicit email addresses/workflow expressions or shared-service group keys. Authenticated user/contact lookup and Teams/in-application adapters are not implemented in this platform.
- This Compose stack depends on the separately deployed Notification Service HTTP API and RabbitMQ. It does not start or administer their delivery database, SMTP adapter or DLQ.
- The production frontend build works but Vite reports the main JavaScript bundle above its default 500 kB warning threshold.
- External-system gateway security belongs to Phase 3; the current Case API and Workflow Service contracts are application/internal boundaries.

## Next planned phase

Phase 3 adds the API Gateway / controlled public workflow execution boundary. Do not begin it without an explicit request.

General User Tasks now support Complete work, Submit information, Review and Acknowledge; Approval Tasks retain Approve/Reject. Existing untyped published User Tasks retain their approval behavior. The mounted designer registers its bundled BPMN icon font on the document so Shadow DOM context icons can render.


## Case current-task assignees (2026-10-01)

Case detail now displays editable assignees for active general User Tasks and
disabled workflow-selected approvers for Approval Tasks, including legacy untyped
tasks. Assignment is per running task, including reusable children, through
Workflow Service PUT /api/v1/tasks/{id}/assignee; the server checks the exact
runtime completion action, uses Flowable APIs and records TASK_ASSIGNED in the
command transaction. Published BPMN and Case API persistence remain unchanged.
Phase 1/2 remain current; authenticated domain authorization and a user directory
remain future work. See [tracking](docs/tasks/2026-10-01-case-task-assignees.md).


## Cases list assignment follow-up (2026-10-01)

The Workbench Cases list also displays Assignee using the same
current-task control as Case detail. General work can be assigned/reassigned;
approval/legacy approvers are disabled. Each parallel active task has a separate
field; rows without current tasks leave the Assignee cell blank. The existing Workflow
Service endpoint and audit behavior are reused without backend/schema changes.
Only visible-page cases are synchronized and their active parent/immediate-child
tasks loaded, in batches of at most five. The mobile labelled-card view includes
the same controls. Phase 1/2 and the deferred directory/authorization boundaries
remain unchanged.

Validation: 107 UI tests passed and the Case module production build passed.
Changed UI files: CasesPage.tsx/tests, CaseTaskAssignee.tsx and styles.css in the
Workbench checkout. Existing assignment protection remains service-side.


## Assignee dropdown refinement (2026-10-01)

The Cases list header is Assignee and no-task rows leave the cell blank.
The Case list/detail assignment control omits Selected by the workflow and uses
a dropdown for general tasks, with six local test identities from Workbench
frontend/workflow-platform/src/case/testAssignees.ts. They are Alice Tan,
Bob Lim, Charlie Wong, Dana Lee, Evelyn Goh and Frank Chen, with corresponding
alice/bob/charlie/dana/evelyn/frank@example.test IDs. Existing task assignees not
in the fixture list remain visible and selected. Approval and legacy assignees
are disabled. Blank selections cannot be saved.

This is an assignment-test catalogue, not Entra accounts, simulated sign-in,
a user-directory integration or authenticated task authorization. Workflow
Service's existing general-only assignment command/audit is reused, with no
backend or database changes. Current Phase 1/2 boundaries remain unchanged.


## Workflow creation keys and type selector (2026-10-01)

Workflow creation no longer asks authors for a Key. Workbench submits name,
workflow type and description; Workflow Service generates a stable key when key
is omitted. The name is Unicode-normalized, accents removed, ASCII words joined
with underscores and lowercased. Empty/non-Latin-only names use workflow; a
leading digit receives workflow_. The base is capped at 87 characters and
followed by the definition UUID without hyphens, keeping the complete key at
most 120 characters and satisfying BPMN's letter-first key rule. Same-name
workflows get independent keys without a check-then-allocate name counter.
Existing keys and metadata renames never change identity. Explicit valid keys
remain supported for existing API clients/fixtures; invalid explicit keys retain
request validation. Copy keeps its existing independent key policy.

The Workflow type choices now use scoped, compact selectable cards with the
radio beside its label, a shared radio name, visible focus, and a grid that
stacks when the workspace is narrow. Their CSS overrides the generic label/input
rules that had separated labels from full-width radio inputs. NewWorkflowPage
uses responsive-page and new-workflow-page; other form layouts are unchanged.
Current Phase 1/2 boundaries and version immutability remain unchanged.


## Readable case task labels (2026-10-01)

Workbench Case timeline now resolves general and approval task names from the exact runtime BPMN of each process represented in the loaded timeline, including child executions and older pages. Missing names use User task/Workflow step rather than activity IDs. Workflow headings omit internal keys; known local test assignees display names without changing persisted identities. Case task cards omit process IDs. Technical execution identifiers remain available in the collapsed execution-history Technical details. Tenant-qualified Entra identities resolve current directory names; other external identities retain their existing labels. This is a Workbench UI change only; service contracts, stored audit, authorization and Phase 1/2 remain unchanged. Tracking: docs/tasks/2026-10-01-readable-case-task-labels.md.


## Case detail section order (2026-10-01)

User-requested order is case summary, Case data, then main workflow diagram, followed by existing work/approval and timeline sections. This supersedes earlier guidance that the diagram must be immediately below the summary. Workbench CaseDetailPage and existing order assertions were updated; no service or contract changes.


## Cases search (2026-10-01)

GET /api/v1/cases/page accepts optional search (maximum 200 characters). Case API trims the term and applies a parameterized case-insensitive literal substring filter to case number, request type name/code, stored status and creator. Search count and rows use identical joins/filter with existing stable ordering, maximum page size 100 and zero-based pagination. Blank search preserves the existing contract; the legacy array endpoint is unchanged. Workbench Search/Clear reset to page zero while retaining page size and refreshing only visible cases in batches of five. No migration or Workflow/Notification Service change. Search does not query payload, workflow names or assignees. Source files: CaseController.java, CaseService.java, CaseServicePaginationTest.java. Current Phase 1/2 remains unchanged.


## DMN output-column editing (2026-10-01)

Workbench's editable DmnEditor now preserves inner event targets for its own Shadow DOM canvas before dmn-js/Inferno document-level handlers run. This fixes output-header rename popup positioning and premature popup dismissal during column removal. Double-click an output header to edit its display label/output variable name; right-click for native add/remove operations. Published viewers remain immutable and existing modeling/undo rules are unchanged. A real-modeler Shadow DOM regression reproduces the original popup failure and verifies rename/add/remove through saved DMN XML. No service/API/schema change. Source tracking: docs/tasks/2026-10-01-dmn-output-editing.md.


## Decision version history layout (2026-10-01)

The sibling Workbench Decision versions page now displays newest versions first
in a table with bounded internal scrolling and sticky column headings. Definition
audit previews the three latest records with expand/collapse; older changes keep
existing server paging and remain loaded after collapse. Exact published snapshot
links and draft navigation are preserved. Phase 1/2, APIs, database and DMN XML
are unchanged. See docs/tasks/2026-10-01-decision-version-history.md for files and
verification; implementation is in the owning Workbench checkout.

## Local DMN user directory (2026-10-02)

Phase 1/2 now includes an explicitly enabled backend local test-user directory,
DMN **User (directory)** output selection and current name/email enrichment.
Canonical DMN still uses string IDs and immutable versions. Both direct evaluation
and pinned BPMN execution expose companion Name/Email outputs through explicit
mappings; Send notification remains explicit and uses the existing shared outbox.
Case assignment choices use the same directory. Entra/Graph and domain authorization
remain future work. See [usage and verification](docs/tasks/2026-10-02-dmn-local-directory.md)
and ADR-010. Local Compose enables the fixture provider; other profiles default disabled.

DMN directory-user cells can be cleared in the picker. Blank/null selections are
valid optional approvers; BPMN routing must skip their unused tasks/notifications.

### Generated decision keys (2026-10-02)

Create decision asks for Name and Description only. Workflow Service derives the
stable key from the name using the same convention as workflow creation: NFKD
normalization, removal of combining marks, lowercase ASCII words separated by
underscores, plus the definition UUID without hyphens. The base is capped at 87
characters so the full key stays within 120. Empty ASCII bases use decision;
numeric-leading bases use decision_. Duplicate names receive distinct keys.
Existing keys and published executable/version bindings never change.

POST /api/v1/decision-definitions accepts name and description with key omitted. Explicit
keys remain accepted for existing API clients, matching the workflow-create
compatibility contract; the visual authoring client does not submit them.

### DMN rule-row actions (2026-10-02)

In a decision draft, click the numbered row control (for example 3 ▾) to open the
existing row menu. Choose Remove rule to delete that row; Add rule above/below,
copy/paste and other native actions remain available. Row controls are keyboard
focusable native buttons; Enter/Space activate the menu without adding a rule.
Deletion uses dmn-js commands and supports Ctrl/Cmd+Z undo. Save the draft to
persist the row change. Published viewers remain read-only.


## Entra user selection (2026-10-05)

Phase 1/2 now supports an opt-in Microsoft Graph user-directory provider in
Workflow Service. It shares DMN selection/validation/runtime contact resolution
with Workflow editor Browse users controls for assignees and notification/reminder
emails. Directory IDs include tenant and object GUID; direct email picking saves
a snapshot, while mapped DMN outputs resolve current contacts at execution.
Configure USER_DIRECTORY_PROVIDER=entra and USER_DIRECTORY_ENTRA_TENANT_ID,
USER_DIRECTORY_ENTRA_CLIENT_ID, USER_DIRECTORY_ENTRA_CLIENT_SECRET on Workflow
Service only. Application Graph User.Read.All and admin consent are required.
Credentials/tokens never enter UI/XML. Defaults/local fixtures, exact version pins,
outbox delivery and existing task authorization boundaries remain. See
[setup, usage and troubleshooting](docs/entra-user-directory.md).

## Automatic directory name search (2026-10-05)

The shared DMN, BPMN assignee and notification/reminder user picker now searches
as the author types, after a 300 ms pause. Search/Enter and pagination run
immediately. Changed text resets the page and continuation; stale responses are
ignored and selecting a user remains explicit. Workflow Service Entra search uses
Graph $search for candidates, then requires the typed phrase in its displayed
order: sin hao and tan sin match Tan Sin Hao, while hao sin does not. Case and
repeated whitespace are ignored. Mail/sign-in name retain prefix matching. Active-user
filtering, bounded server paging, escaped clauses, strict cursor query validation,
stable selected IDs, contact resolution and existing authorization remain.
Local fixture substring behavior is unchanged. Configuration is unchanged; rebuild
Workflow Service and all six shared Workflow UI images for this source update.
See docs/entra-user-directory.md for setup and Graph word-search limitations.

## Workflow draft save preserves canvas (2026-10-05)

The BPMN designer keeps its live modeler when Save draft or the save performed
by Validate succeeds. The opening XML is loaded only when a draft is opened or
created; returned draft metadata still updates the optimistic lock/version.
Saving therefore preserves the current zoom, pan, selection and undo history.
Initial opening and the explicit Fit control retain fit-to-viewport behavior.
Implementation is in Workbench frontend/workflow-platform/src/pages/DesignerPage.tsx.
Current Phase 1/2, XML persistence and published immutability remain unchanged.

## Actionable decision/start failures (2026-10-05)

A Business Rule Task with no matching DMN rule now fails explicitly with HTTP 400
and DECISION_NO_MATCH instead of dereferencing a null result. The safe message
identifies the selected decision name/version, workflow step and any absent mapped
workflow-variable names, and directs the author to check mappings/rules. Submitted
values are excluded. Flowable audit-trail rule matches distinguish no match from a
valid matched rule with blank outputs; those outputs remain nullable. Engine
evaluation failures and multiple results use DECISION_EVALUATION_FAILED and
DECISION_MULTIPLE_RESULTS with the same safe decision/step context. Raw engine
exceptions are never presented as rule explanations.
Wrapped ApiException causes retain their controlled status/code/message; unknown
errors keep generic responses and correlated server logs. Start failures still
roll back engine work and write a durable PROCESS_START incident separately; a
controlled failure's code/reason is retained with the original trace ID.

Case API parses the Workflow Service error envelope into readable lastError text
with the code and validated diagnostic reference. It states that the case remains
pending start and never embeds raw HTTP JSON, HTML, stack traces or transport
exception messages. Unstructured/internal responses use a bounded generic reason.
Timeout/unavailable responses advise reconciliation before retry because an HTTP
outcome can be uncertain. Existing case identifiers, state, retry command, workflow
version pins and Phase 1/2 boundaries remain. No migration or automatic case retry.

## Execution user names and diagram navigation (2026-10-06)

The Workbench-owned Process Execution UI resolves Entra IDs to current directory
names in process-variable tables, task assignees and timeline identity labels.
The shared field/value renderer also handles nested/array identity values. It
uses the existing authenticated Workflow Service directory API with per-view
request deduplication and a five-call concurrency limit; unavailable names do
not block execution/history rendering. Stored IDs remain unchanged and available
in title attributes. Display names are current directory data, not historical
identity snapshots; this lookup never changes approval authority or attribution.

Process Execution now enables read-only diagram navigation with Zoom in, Zoom
out and Fit controls. Pan/drag is enabled only while zoom differs from the fitted
scale; Fit locks it again. Ordinary wheel input at Fit scrolls the page, while
deliberate Ctrl/pinch zoom remains available. RuntimeViewer's default stays fixed
for Case detail and keeps accessible executed-child selection/highlights. No
BPMN/DMN, backend, database or published definition changes. Phase 1/2 and service
boundaries remain unchanged. Rebuild the six Workbench shared-source UI images.

## Directory names throughout view pages (2026-10-06)

All Workflow view surfaces now display current names for tenant-qualified Entra
user IDs through the existing authenticated Workflow Service directory API.
This includes Case list/detail assignment options, completed and pending approval
people, case/process timeline sentences, variables and nested data, definition
and configuration audit actors, incident history/resolver labels, published-version
publisher labels, read-only BPMN assignees and literal DMN output cells. Email
Template configuration, versions and history also resolve creator identities
through the injected Workbench client. Ordinary values and process expressions
retain their existing meaning; original IDs remain in storage and hover titles.

Shared Workflow routes scope name caching to the mounted page, deduplicate IDs
and permit at most five concurrent lookups. Email Templates retains an independent
build and its own bounded view cache. Missing directory names display User name
unavailable without blocking inspection. Names are current directory data, not
historical snapshots or task authority. No service/schema, published XML, stored
identity or notification delivery changes. Phase 1/2 remains current. Rebuild the
six shared-source Workflow UI images plus email-template-editor for this change.
## Reusable overrides and reminder testing (2026-10-06)

Phase 1/2 supports per-Call Activity element overrides on an exact published reusable version. Names can be supplied for supported tasks, activities, events, gateways and flow labels; supported assignment, notification and reminder fields also accept fixed values or a single parent variable reference. Omitted/null/blank variable values retain defaults. Runtime diagrams, task actions, history and contextual definition views show that invocation's effective values. Shared definitions and version pins remain immutable. See [reusable workflows](docs/reusable-workflows.md) and ADR-011.

Reminder **Testing mode** adds initial/repeat/final-grace seconds alongside the normal day settings. With testing checked, a supplied positive initial seconds value selects elapsed-time scheduling; blank seconds falls back to business days. Recurring seconds schedules require seconds for repeat and final grace. The total seconds horizon is bounded to 86400. `REMINDER_TEST_SECONDS_ENABLED` defaults false in the application and true in the local Compose stack; set it false outside testing. See [designer guide](docs/workflow-designer.md).

## DLQ recovery and operational status (2026-10-06)

The Workbench `/workflow/dead-letters` module now lists shared Notification Service broker-DLQ captures (the 2026-10-07 correction supersedes its initial Flowable job scope). Native Flowable dead-letter retry is available from Execution Monitor; the compatibility workflow API remains. See the Notification DLQ correction below. Case/Execution status projection described here remains implemented.

Process detail and Execution Monitor both return `FAILED` while any incident under
the root, including reusable descendants, is unresolved. The UI labels this **Error**.
`engineStatus` retains the underlying RUNNING/WAITING/SUSPENDED/COMPLETED state.
Case API persists `case_workflow.workflow_status=FAILED` plus the safe `last_error`,
while preserving/recalculating its business status. Cases display the Error overlay
without adding a business ERROR enum or erasing approval state. Successful recovery
recalculates the current business and engine status; another unresolved incident
keeps the Error overlay.

Flyway V10 adds incident `RETRY_QUEUED` and append-only `RETRY_REQUESTED` events.
Queueing never resolves an incident: only native job success does. A later native
failure or dead-letter transition is recorded again, and scanner reconciliation
skips already-recorded current dead letters. Retry controls rely on actual native
job availability and are disabled while queued, resolved or suspended.

CaseWorkflowReconciler performs at most 25 sequential Case synchronizations per
scheduled pass: ten failures from the Workflow Service's paged CASE/FAILED HTTP
contract, five previously stored errors (so successful recovery clears them), and
ten running/suspended/failed cases in a rotating keyset sweep. Each lane advances
independently and duplicate IDs are synchronized only once per pass. Prioritized
failures must match the case's current pinned instance; failed starts remain under
the existing Case start-recovery contract. The delay defaults to 15 seconds
(`case.workflow-sync.delay-ms`); set `case.workflow-sync.enabled=false` to disable
it. Large datasets converge over multiple passes, not within one fixed 15-second
window. Workflow unavailability retains stored state until a later pass. Case
synchronization uses row locking plus the previously read updated_at to avoid
replacing a newer projection. GETs remain read-only. Mounted operational pages
refresh visible status every 15 seconds; detail-page refresh does not reset diagram
zoom, selected child diagrams or expanded/paged timeline history.

## Notification DLQ correction (2026-10-07)

The user refined the DLQ module to show only actual RabbitMQ notification dead letters. `/workflow/dead-letters` is now **Notification DLQ**, still independently served on port 5185, and calls the shared Notification API `/api/v1/dead-letters/page` plus selected-record `/replay`. The shared Notification Service was explicitly included in this task. It durably saves actual queue entries before ACK and keeps retry/intake history; RabbitMQ depth can become zero while database records remain. Queued retry and accepted intake never imply email sent; the module shows delivery status separately. Arbitrary workflow errors, native Flowable dead-letter jobs and SMTP failures without broker dead-letter capture do not create records.

Flowable recovery moves to Execution Monitor with **Retry workflow step**, using the existing protected native recovery dialog/command. Case/Execution Error projections and automatic Case reconciliation remain in place. Notification replay alone does not resolve native workflow incidents or change case business outcomes. The subsequent notification-outcome projection resolves only its own notification incident after confirmed delivery settlement (see Source docs/notification-outcomes.md). Source's Flowable dead-letter-jobs API is retained for compatibility and operational diagnostics, not used by the Notification DLQ page.

The Workbench gateway requires verified `sup`, discards browser-supplied `X-Notification-DLQ-Key`, and adds a server-only file credential to Notification replay paths. Initialize `services/notification_email_service/.local/dlq-replay.key` with that repository's `deployment/initialize-dlq-replay.ps1` before both Compose stacks start. Missing keys fail closed. Notification V2 is additive and no databases are reset. See `services/notification_email_service/docs/dead-letters.md` and ADR-001 for schema, API, states and recovery semantics.

## RabbitMQ DLQ timestamp (2026-10-07)

The list now shows **RabbitMQ DLQ time** (`brokerDeadLetteredAt`) from the first `x-death` entry matching the configured notification send queue, as the only timestamp shown in the main table. **Last captured** (`lastSeenAt`) remains stored for capture history and API compatibility. RabbitMQ orders its death groups by recency, and AMQP 0.9.1 `time` is the first dead-letter time for that queue/reason group; it must not be described as an unconditional latest failure timestamp. See [RabbitMQ 4.1 documentation](https://www.rabbitmq.com/docs/4.1/dlx#dead-lettered-effects-on-messages). The displayed broker time is updated when a new occurrence is captured; retries use the existing exact-command path and do not invent timestamps.

Additive Notification Flyway **V3** stores nullable `broker_dead_lettered_at` on the current record and each captured append-only event. Metadata/detail/history APIs serialize UTC instants and the UI formats them in the viewer's local timezone. Missing/malformed/unrelated headers show **Unavailable**, without substituting the application capture date. Earlier V2 captures discarded their broker headers, so their original timestamps cannot be reconstructed from stored command bodies; they remain NULL. No synthetic backfill, replay or new failure is triggered by this change. Paging, sort order, status and authorization remain unchanged.

## DLQ email-details boundary (2026-10-07)

The Workbench Notification DLQ adds a View email dialog through Notification Service `GET /api/v1/dead-letters/{id}/email`. Subject/content are read from exact matching accepted delivery rows, or clearly labelled as a current-template preview when intake never succeeded. Missing templates prevent rendered previews, but known Workflow legacy inline subject/body can be shown as clearly labelled captured text. Workflow Service and Case API do not read Notification tables or acquire email rendering/storage. The main list shows only broker DLQ time; last capture time remains persisted. This remains Phase 1/2; no Source service or schema change is needed.

## Notification delivery status projection (2026-10-07)

Phase 1/2 now includes downstream notification failures in application execution Error status, even after engine completion. Read docs/notification-outcomes.md and ADR-014 for the bounded status-only Notification API contract, per-command incidents, sticky retry/outage behavior and final-delivery resolution. Additive Workflow Flyway V11 extends only application.notification_outbox. Never restart a workflow to recover a notification; keep SMTP/replay in Notification Service and native incidents independent. Case API retains business outcomes and projects workflow FAILED/last_error through its existing bounded HTTP reconciler. Rebuild Notification Service, Workflow Service, Case API and Workbench cases/executions UIs; preserve populated databases. Existing authoring/versioning/start boundaries remain unchanged.
## DLQ recipient recovery integration (2026-10-07)

Phase 1/2 now exposes protected selected-recipient recovery in the independently owned Notification DLQ module. Accepted intake stays in Needs attention until all primary deliveries are SENT or policy SUPPRESSED. The module adds paged delivery details and newest-100 capture/replay/intake/manual-retry history. SMTP retry requeues only a selected FAILED delivery, preserves its previous error until success and never restarts the workflow or republishes its command. Existing notification-outcome reconciliation clears only that notification incident after final settlement; other incidents and case business outcomes remain intact.

Implementation and additive V4 belong to services/notification_email_service; UI/gateway changes belong to WorkBenchGateway. Rebuild Notification, Workbench backend and dead-letters-ui only. No Source code/schema or Case/Execution UI rebuild is needed for these three controls. See services/notification_email_service/docs/dead-letters.md for scoped API, canonical command matching, supervisor credential protection and retry history. Source continues using only the bounded status-only outcome API.
## Workflow Incidents module (2026-10-12)

The current DEV Workbench module at `/workflow/dead-letters` now lists all
recorded Workflow Service incidents through the existing `/api/v1/incidents`
API, including resolved failures and rolled-back starts. Status/category/severity
filters and authoritative per-incident history remain read-only. Notification
DLQ recovery is retained at `/workflow/dead-letters/notifications`; native
recovery remains in task execution/Execution Monitor. This is a Workbench UI and
registry release with no Source service/schema or shared Notification change.
See [recovery guidance](docs/execution-recovery.md).
