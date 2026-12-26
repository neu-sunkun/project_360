# Flowable Integration

## Engine ownership

Flowable 8.0.0 BPMN and DMN engines are embedded in the Spring Boot Workflow Service. Application code uses `RepositoryService`, `RuntimeService`, `TaskService`, `HistoryService`, `DmnRepositoryService` and `DmnDecisionService`; it never reads or changes Flowable `ACT_*` tables.

Flowable owns tables in the PostgreSQL `flowable` schema and initializes/upgrades them through its supported engine setting. Workflow Service Flyway owns only `application`; Case API Flyway separately owns `case_application` and neither service crosses that database boundary.

## Expression sandbox

BPMN and DMN expressions support variables, scalar operators, and Map/List/array/JSON key or index reads. Ordinary Java properties and methods are refused, apart from the pure JDK data methods below. `execution` and `task` are opaque arguments; `authenticatedUserId` and `currentTenantId` are read-only scalars, and `variableContainer` is refused. Spring beans are hidden except for the platform entries below; process variables cannot replace those entries. DMN exposes no beans and retains only Flowable's built-in date and collection functions. The unused Event Registry engine is explicitly disabled, including its channel-resource processing.

| Bean | Allowed expression methods |
| --- | --- |
| `groupVoting` | `begin`, `finished` |
| `reusableOverrides` | `forCall`, `inputForCall` |
| `businessCalendarReminder` | `resolve` |
| `externalTaskDelegate`, `internalActivityDelegate`, `decisionTaskDelegate` | None; approved service-task delegate references only |
| `groupVotingTaskListener` | None; approved task-listener reference only |
| `reminderNotificationListener`, `reminderStartListener`, `reminderCancellationListener` | None; approved execution-listener references only |

An engine BPMN pre-parse hook allows supported control-flow elements and approved delegate references. It refuses class/script listeners, script tasks, native integration tasks, unknown task types, field injection into platform delegates, custom multi-instance collection handlers/aggregators, and every activity exception mapping before behavior creation. Explicit condition languages on sequence flows and conditional events are also refused because they select a separate scripting engine. Helper methods are restricted to the exact generated voting collection/completion, reusable IN mapping, and reminder timeDate expressions; domain guards also check the element and metadata, with voting thresholds bounded to 1–100. It also covers direct repository deployments and personal draft runs; application XML preparation is not the security boundary. Native DMN tasks remain refused: platform decision tasks use `decisionTaskDelegate` with pinned decision versions. Refusals emit a structured WARN with definition/element identifiers and the refused operation, without variable values.

String methods: `startsWith`, `endsWith`, `contains`, `equals`, `equalsIgnoreCase`, `isEmpty`, `length`, `toUpperCase`, `toLowerCase`, `trim`. Exact standard JDK storage-owning collection classes and immutable/empty/singleton factory classes support `size`, `isEmpty`, and `contains`; corresponding maps support `containsKey`, `size`, and `isEmpty`. Map and List property reads also require exact approved classes. Membership uses approved scalar probes and rejects custom sorted comparators. Small factory collections that compare from stored values also require scalar contents. String methods do not coerce application objects. Both expression managers retain a 4096-entry cache and the normal unlimited cache-text-length setting; BPMN also honors its engine cache configuration.

Native Flowable form-template rendering is disabled because it also uses unrestricted scripting; its API returns Flowable's missing-form-engine exception. Form keys remain platform metadata. Ordinary Jackson 2 and 3 JSON trees support property and index reads. Custom node classes and embedded Java objects are refused. Application-created Jackson container storage and numeric payloads, and objects that reach implicit EL coercion, must come from trusted application code.

This does not impose CPU, memory, timer, or instance-count limits. Designer/deploy-time authoring validation (Layer 3) remains separate. See the [security test report](security/expression-sandbox-test-report-20261119.md) for evidence, compatibility, and remaining limits.

### Read-only local deployment scan

Use Java 21, set `DB_URL` to the explicit loopback PostgreSQL endpoint and obtain `DB_USERNAME`/`DB_PASSWORD` from existing local configuration without printing or saving credentials. The scan rejects remote URLs, enforces read-only PostgreSQL sessions, starts no Spring application or scheduler, and suppresses normal engine shutdown lock updates. It reads deployed resources through the BPMN/DMN repositories and applies the same model guard plus non-evaluating JUEL syntax inspection.

```powershell
mvn -f ../workflow_service/pom.xml -B -ntp dependency:build-classpath '-Dmdep.outputFile=target/sandbox-scan.classpath'
$scanClasspath = '../workflow_service/target/classes;' + (Get-Content ../workflow_service/target/sandbox-scan.classpath -Raw).Trim()
& "$env:JAVA_HOME/bin/java" -cp $scanClasspath com.uobkh.workflowplatform.expressionsandbox.SandboxDeploymentScan
```

Output uses definition key plus deployment ID so versions remain distinct. `REFUSED` means a confirmed static restriction, `REVIEW` means runtime variable bindings/types or method position still need checking, `ERROR` identifies a resource the scanner could not inspect, and `STATIC_OK` means only that no static issue was found. Existing event-registry references and native form keys are reported for compatibility review. The tool never evaluates stored expressions or modifies definitions or instances. Stored definitions are checked again on engine re-parse after restart/cache eviction; review scan findings before rollout.

## Publication

Saving a draft does not deploy it. Publication performs application validation, prepares executable BPMN, asks Flowable to parse/validate it and deploys with a deterministic deployment name. The resulting Flowable process-definition ID is recorded against the immutable application workflow version.

Reusable Flow Call Activities are published with an exact `calledElement` process-definition ID plus `flowable:calledElementType="id"`. Input and output mappings become Flowable `in`/`out` parameters, and inherited variables are disabled so the declared mapping is the contract.

User-task authoring metadata becomes supported Flowable assignee, candidate-group, form-key, due-date and priority configuration. Fixed values and expressions such as `${approverUser}` and `${approverGroup}` are preserved, allowing a pinned DMN result to determine the runtime assignment. Internal Activities are routed to the platform-owned delegate rather than author-entered class or bean names. The controlled `UPDATE_CASE_STATUS` action calls Case API using the `caseId` variable and configured status/current-step metadata; it never writes Case API tables.

Decision publication validates DMN XML, assigns the deterministic executable key `<logicalKey>__v<version>`, deploys through `DmnRepositoryService`, and records the resulting Flowable identifiers on the immutable application decision version. A BPMN Business Rule Task is converted at workflow publication to a service task backed by the platform-owned `decisionTaskDelegate`. The delegate applies the author-declared input mapping, executes the pinned key through `DmnDecisionService`, and applies the declared outputs to process variables.

## Runtime

Only a published `MAIN` version can be started directly. The service calls `startProcessInstanceById` using the Flowable ID recorded at publication. Query APIs combine runtime and history data to expose application-level status, variables, active activities, completed activities, and parent/child process links.

User-task claim and completion go through `TaskService`. The Phase 1 runtime test console claims candidate tasks and completes approvals with `approved`, `approvalComment` and `approvedBy` variables. Business Case screens do not accept a typed claim identity: they directly complete only exact-assignee tasks and leave candidate-group tasks waiting for future authenticated claim. Completing a child user task lets native Flowable Call Activity semantics map child outputs, complete the child, and resume the waiting parent.

A User Task has one completion regardless of how many users are eligible to claim it. Candidate groups implement an any-one queue. Multiple required decisions are represented by multiple User Tasks and gateway synchronization; multi-instance approval authoring is not exposed by the current Phase 1 designer.

Case API's explicit status synchronization uses the application-facing process and task HTTP contracts for the pinned instance and its immediate reusable children. It does not access `ACT_*` tables. Waiting at a User Task is normal active Flowable execution and therefore projects as workflow `RUNNING`, not `SUSPENDED`; the business status is `PENDING_APPROVAL` only for Approval Tasks or historical untyped User Tasks; general pending work projects as `IN_PROGRESS` or explicitly modelled `PENDING_CLIENT_RESPONSE`. The Case detail page reads the same task contract and uses task completion for exact-assignee decisions, so the displayed assignee and candidate groups are the actual Flowable task values.

Direct decision evaluation and BPMN-triggered evaluation both use Flowable's DMN service. These calls require writable transactions even when no application entity changes because Flowable persists decision execution audit history.

## Configuration

- Async executor is disabled in Phase 1.
- History/audit data is enabled for the runtime viewer and acceptance checks.
- The local profile reads `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`.
- `CASE_API_URL` configures the runtime status callback adapter.
- `CORS_ORIGIN` allows browser requests to `/api/**` from one origin or a comma-separated list. Surrounding spaces are trimmed and empty entries are ignored. Each entry must be `http://host[:port]` or `https://host[:port]`. Use the value sent in the browser's `Origin` header, which omits default ports. Wildcards, `null`, user info, paths (including a trailing slash), queries and fragments fail startup. Replace the host placeholders in `uat.yaml` and `prod.yaml` with the actual browser origins before deployment. An unset value allows no cross-origin requests except in the `local` profile, which defaults to `http://localhost:5173`. An explicitly blank value disables cross-origin access in every profile.
- Actuator health is available at `/actuator/health`.

RabbitMQ jobs and asynchronous external work are Phase 2 concerns and are not emulated in the current service.

## Native recurring reminder timers

Publication expands recurring reminder metadata only in executable BPMN. Regular/final non-interrupting timers use pinned calendar timeDate schedules; completing the task removes all remaining native jobs. The generated deadline interrupts the task, records automatic expiry/rejection and sets root approved=false, then reaches a terminate-all End Event. Acceptance coverage includes a reusable child deadline, final grace cancellation and re-entering the same task. Historical one-shot definitions continue resolving a fresh schedule each task entry. See [ADR-009](decisions/ADR-009-user-task-actions-and-reminder-deadlines.md).


## Case current-task assignees (2026-10-01)

Case detail now displays editable assignees for active general User Tasks and
disabled workflow-selected approvers for Approval Tasks, including legacy untyped
tasks. Assignment is per running task, including reusable children, through
Workflow Service PUT /api/v1/tasks/{id}/assignee; the server checks the exact
runtime completion action, uses Flowable APIs and records TASK_ASSIGNED in the
command transaction. Published BPMN and Case API persistence remain unchanged.
Phase 1/2 remain current; authenticated domain authorization and a user directory
remain future work. See [tracking](tasks/2026-10-01-case-task-assignees.md).
