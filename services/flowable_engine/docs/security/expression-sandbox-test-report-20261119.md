# Expression sandbox test report — 19 November 2026

Status: Review round 2 complete. Final clean verify: 460 passed, 0 failures, 0 errors, 1 skipped (461 tests), including all 159 sandbox checks. Final local read-only scan: 97 deployed definitions, 0 definite static refusals, 0 scan errors, 88 requiring review and 9 with no static issue found.

## What changed (five lines)

1. BPMN and DMN use restricted resolvers for variables, structured data, and explicitly listed pure JDK methods.
2. BPMN exposes platform operations only in their generated expression slots; DMN exposes no Spring beans.
3. An engine pre-parse hook refuses unsupported implementations and every activity exception mapping.
4. Explicit condition languages, native form-template rendering, and the unused Event Registry are disabled.
5. Refusals carry definition/element identifiers and a structured warning without variable values.

## Final bean and method allow-list

| Bean | Allowed expression methods | Engine use |
| --- | --- | --- |
| `groupVoting` | `begin(execution)`, `finished(execution)` | BPMN |
| `reusableOverrides` | `forCall(execution)`, `inputForCall(execution, id, field, childVariable)` | BPMN |
| `businessCalendarReminder` | `resolve(execution, reminderId)` | BPMN |
| `externalTaskDelegate` | None | Service-task delegate reference |
| `internalActivityDelegate` | None | Service-task delegate reference |
| `decisionTaskDelegate` | None | Service-task delegate reference |
| `groupVotingTaskListener` | None | Task-listener delegate reference |
| `reminderNotificationListener` | None | Execution-listener delegate reference |
| `reminderStartListener` | None | Execution-listener delegate reference |
| `reminderCancellationListener` | None | Execution-listener delegate reference |

Pure data methods and scalar built-ins added in Review round 1 are described below and in `docs/flowable.md`. Helper references require exact generated slots, matching platform metadata, and bounded voting thresholds. Bean names take precedence over identically named process variables. Methods are allowed only on the actual registered bean instance. Delegate references are additionally restricted by their BPMN position; authors cannot substitute a variable-provided delegate. `execution` and `task` may be passed to approved methods but their properties and methods are refused. Map/List/array/JSON lookups are read-only; a Map key named `class` remains ordinary data.

DMN retains only the exact built-in Flowable date delegate classes (`toDate`, `addDate`, `subtractDate`, `now`) and collection delegate (`allOf`, `anyOf`, `noneOf`, `notAllOf` and the existing `containsAny`, `contains`, `notContainsAny`, `notContains` aliases). Custom function delegates are excluded. BPMN function delegates are excluded. Standard DMN input comparisons and Flowable's date aliases retain their existing preprocessing.

## Negative test cases

All files below are under `services/workflow-service/src/test/resources/security/`. Tests deploy directly through the BPMN or DMN repository and evaluate/start any deployment that succeeds. They do not invoke the authoring preparation or validation services. BPMN negative tests disable Flowable's optional semantic validator, so the sandbox must enforce its own refusal. Production validation and XML safety settings are unchanged.

Payloads are harmless placeholders: forbidden Java property/method reads, unknown bean names, test-only canary references, or unsupported element metadata. The test-only canary records invocation or construction; it remains untouched for every refused case. Script contents are inert placeholders. No external services or operating-system actions are used.

| File | Position | Placeholder style | Expected | Actual | Canary untouched | Proof |
| --- | --- | --- | --- | --- | --- | --- |
| `assignee.bpmn20.xml` | assignee | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `candidateGroups.bpmn20.xml` | candidateGroups | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `dueDate.bpmn20.xml` | dueDate | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `skipExpression.bpmn20.xml` | skipExpression | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `string-class.bpmn20.xml` | string-class | .class | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `bracket-class.bpmn20.xml` | bracket-class | bracket class | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `deferred.bpmn20.xml` | deferred | deferred getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `execution-property.bpmn20.xml` | execution-property | execution property | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `execution-method.bpmn20.xml` | execution-method | execution method | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `task-method.bpmn20.xml` | task-method | task method | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `unknown-bean.bpmn20.xml` | unknown-bean | Spring bean | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `canary-bean.bpmn20.xml` | canary-bean | unknown canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `allowed-bean-method.bpmn20.xml` | allowed-bean-method | bean getClass | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `map-method.bpmn20.xml` | map-method | Map method | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `json-method.bpmn20.xml` | json-method | JsonNode method | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `ordinary-getter.bpmn20.xml` | ordinary-getter | Java getter | Refused at evaluation | Refused at evaluation | Yes | Getter canary |
| `gateway.bpmn20.xml` | sequence condition | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `timeDate.bpmn20.xml` | timer timeDate | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `timeDuration.bpmn20.xml` | timer timeDuration | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `timeCycle.bpmn20.xml` | timer timeCycle | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `mi-collection.bpmn20.xml` | mi-collection | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `mi-completion.bpmn20.xml` | mi-completion | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `call-element.bpmn20.xml` | call-element | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `call-in.bpmn20.xml` | call-in | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `call-out.bpmn20.xml` | call-out | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `execution-expression.bpmn20.xml` | execution listener expression | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `task-expression.bpmn20.xml` | task listener expression | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `service-expression.bpmn20.xml` | service expression | getClass placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `field-expression.bpmn20.xml` | field injection | getClass placeholder | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `flowable-class.bpmn20.xml` | flowable:class | class delegate | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `activiti-class.bpmn20.xml` | activiti:class | class delegate | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `execution-class.bpmn20.xml` | execution listener | class delegate | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `task-class.bpmn20.xml` | task listener | class delegate | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `script-task.bpmn20.xml` | script task | script | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-shell.bpmn20.xml` | service type shell | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-http.bpmn20.xml` | service type http | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-camel.bpmn20.xml` | service type camel | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-mule.bpmn20.xml` | service type mule | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-mail.bpmn20.xml` | service type mail | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-dmn.bpmn20.xml` | service type dmn | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-external-worker.bpmn20.xml` | service type external-worker | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `type-unknown.bpmn20.xml` | service type unknown | built-in task | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `dmn-input-expression.dmn` | dmn-input-expression | method call | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `dmn-input-entry.dmn` | dmn-input-entry | method call | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `dmn-output-entry.dmn` | dmn-output-entry | unknown bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `dmn-output-reflection.dmn` | dmn-output-reflection | method call | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `mi-collection-class.bpmn20.xml` | mi-collection-class | custom code | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `mi-aggregation-class.bpmn20.xml` | mi-aggregation-class | custom code | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `mi-aggregation-delegate.bpmn20.xml` | mi-aggregation-delegate | custom code | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `listener-script.bpmn20.xml` | listener-script | custom code | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `event-listener-class.bpmn20.xml` | event-listener-class | custom code | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `custom-properties-class.bpmn20.xml` | custom-properties-class | custom code | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `dynamic-property.bpmn20.xml` | assignee diagnostic | variable-derived sentinel member | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `dynamic-method.bpmn20.xml` | assignee diagnostic | variable-derived sentinel member | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `dynamic-list-index.bpmn20.xml` | assignee diagnostic | variable-derived sentinel member | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `dynamic-array-index.bpmn20.xml` | assignee diagnostic | variable-derived sentinel member | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `reflection-chain.bpmn20.xml` | assignee | getClass/forName test-only class placeholder | Refused at evaluation | Refused at evaluation | Yes | Refusal check; untouched flag alone is only a control |
| `gateway-language.bpmn20.xml` | sequence condition language | JUEL ordinary-getter canary | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `boundary-language.bpmn20.xml` | boundary condition language | JUEL ordinary-getter canary | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `event-start-language.bpmn20.xml` | event subprocess start condition language | JUEL ordinary-getter canary | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `catch-language.bpmn20.xml` | intermediate catch condition language | JUEL ordinary-getter canary | Refused at deploy | Refused at deploy | Yes | Refusal check; untouched flag alone is only a control |
| `canary-assignee.bpmn20.xml` | assignee canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-candidateGroups.bpmn20.xml` | candidateGroups canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-dueDate.bpmn20.xml` | dueDate canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-gateway.bpmn20.xml` | gateway canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-timeDate.bpmn20.xml` | timeDate canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-timeDuration.bpmn20.xml` | timeDuration canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-timeCycle.bpmn20.xml` | timeCycle canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-skipExpression.bpmn20.xml` | skipExpression canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-mi-collection.bpmn20.xml` | mi-collection canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-mi-completion.bpmn20.xml` | mi-completion canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-call-element.bpmn20.xml` | call-element canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-call-in.bpmn20.xml` | call-in canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-call-out.bpmn20.xml` | call-out canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-execution-expression.bpmn20.xml` | execution-expression canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-task-expression.bpmn20.xml` | task-expression canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-service-expression.bpmn20.xml` | service-expression canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-field-expression.bpmn20.xml` | field-expression canary | registered excluded canary bean | Refused at deploy | Refused at deploy | Yes | Active excluded-bean call |
| `canary-dmn-input-expression.dmn` | dmn-input-expression canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-dmn-input-entry.dmn` | dmn-input-entry canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `canary-dmn-output-entry.dmn` | dmn-output-entry canary | registered excluded canary bean | Refused at evaluation | Refused at evaluation | Yes | Active excluded-bean call |
| `map-exception-serviceTask.bpmn20.xml` | map-exception-serviceTask | test-only canary | Refused at deploy | Refused at deploy | Yes | Static-initializer class canary |
| `map-exception-callActivity.bpmn20.xml` | map-exception-callActivity | test-only canary | Refused at deploy | Refused at deploy | Yes | Static-initializer class canary |
| `map-exception-userTask.bpmn20.xml` | map-exception-userTask | test-only canary | Refused at deploy | Refused at deploy | Yes | Static-initializer class canary |
| `map-exception-manualTask.bpmn20.xml` | map-exception-manualTask | test-only canary | Refused at deploy | Refused at deploy | Yes | Static-initializer class canary |
| `map-exception-receiveTask.bpmn20.xml` | map-exception-receiveTask | test-only canary | Refused at deploy | Refused at deploy | Yes | Static-initializer class canary |
| `map-exception-subProcess.bpmn20.xml` | map-exception-subProcess | test-only canary | Refused at deploy | Refused at deploy | Yes | Static-initializer class canary |
| `timer-start-canary.bpmn20.xml` | timer-start-canary | test-only canary | Refused at deploy | Refused at deploy | Yes | Active excluded-bean call |
| `several-processes-canary.bpmn20.xml` | second process deploy expression | registered excluded canary bean | Refused at deploy | Refused at deploy | Yes | Active excluded-bean call |
| `position-begin.bpmn20.xml` | position-begin | test-only canary | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `position-finished.bpmn20.xml` | position-finished | test-only canary | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `position-forCall.bpmn20.xml` | position-forCall | test-only canary | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `position-inputForCall.bpmn20.xml` | position-inputForCall | test-only canary | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `position-resolve.bpmn20.xml` | position-resolve | test-only canary | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `voting-threshold-zero.bpmn20.xml` | voting-threshold-zero | platform operation guard | Refused at evaluation | Refused at evaluation | Yes | Stage/outbox unchanged; operation not reached |
| `voting-threshold-over-limit.bpmn20.xml` | voting-threshold-over-limit | platform operation guard | Refused at evaluation | Refused at evaluation | Yes | Stage/outbox unchanged; operation not reached |
| `voting-wrong-slot-begin.bpmn20.xml` | voting-wrong-slot-begin | platform operation guard | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `voting-wrong-slot-finished.bpmn20.xml` | voting-wrong-slot-finished | platform operation guard | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `call-wrong-slot-forCall.bpmn20.xml` | call-wrong-slot-forCall | platform operation guard | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `call-wrong-slot-inputForCall.bpmn20.xml` | call-wrong-slot-inputForCall | platform operation guard | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `reminder-wrong-slot.bpmn20.xml` | reminder-wrong-slot | platform operation guard | Refused at deploy | Refused at deploy | Yes | Stage/outbox unchanged; operation not reached |
| `form-start.bpmn20.xml` + `canary.form` | Native start form | Ordinary-getter template | Refused at rendering | Missing form engine, default and named JUEL | Yes | Renderer unavailable before template evaluation |
| `form-task.bpmn20.xml` + `canary.form` | Native task form | Ordinary-getter template | Refused at rendering | Missing form engine, default and named JUEL | Yes | Renderer unavailable before template evaluation |


The DMN audit API records a failed evaluation and its Flowable exception rather than necessarily throwing from the outer repository API. Tests inspect that failure and its sandbox exception. Every manifest case also checks exactly one structured warning from the sandbox logger, including definition, element and operation fields; the checked messages do not contain the test variable values. Flowable may emit its own existing diagnostic messages separately. The two additional form cases each check default and explicitly named JUEL rendering: these return Flowable's missing-form-engine exception before template evaluation, rather than the sandbox WARN. Task form-key metadata remains usable. There are now 101 manifest cases plus 2 native-form cases. Each required runtime expression position has an additional registered-but-excluded bean call, alongside the harmless syntax refusal checks. Timer start and the second process in a multi-process resource also have active canary calls evaluated at deployment. All canaries remain untouched. A harmless getClass placeholder does not itself demonstrate side-effect prevention; the paired active-canary rows supply that evidence. Message-start names are literal in Flowable 8 and are covered separately as a non-evaluating positive case.

## Positive cases

| Positive case | Evidence | Actual result |
| --- | --- | --- |
| `${amount > 10000}` | Direct process deployment, amount 12000 | Passed: true |
| `${approverUser}` | Direct process deployment | Passed: alice |
| `${status == "APPROVED" && urgent}` | Direct process deployment | Passed: true |
| `${customer.tier}` on Map | Direct process deployment | Passed: GOLD |
| `${customer.tier}` on Jackson 2 and Jackson 3 JsonNode | Two direct process deployments | Both passed: GOLD |
| List and array index reads | Two direct process deployments | Both passed |
| Map key named `class` | Direct process deployment | Passed: ordinary data |
| DMN date/collection functions | Resolver test plus directly deployed `positive-functions.dmn` | Passed: all five allowed delegate classes and an input comparison |
| Platform bean cannot be replaced by a process variable | Direct expression-manager check | Passed: actual bean identity retained |
| Group voting, including generated assignee ternary, listener, begin/finished | `GroupVotingAcceptanceTest` | Passed: 17 tests |
| Reminder schedules and all three generated listeners | `BusinessCalendarReminderAcceptanceTest` | Passed: 13 tests |
| Reusable call activities, forCall/inputForCall and mappings | `ReusableWorkflowAcceptanceTest` | Passed: 5 tests |
| Pinned decisions through decisionTaskDelegate, publish then run | `DmnWorkflowAcceptanceTest` | Passed: 1 test |
| Directory DMN expressions and decision failures | `DirectoryDmnAcceptanceTest` | Passed: 5 tests |
| External tasks through externalTaskDelegate | `ExternalTaskAcceptanceTest` | Passed: 9 tests |
| Notifications through platform internalActivityDelegate | `NotificationOutcomeAcceptanceTest` | Passed: 3 tests |
| Personal draft engine execution | `PersonalDraftTestsAcceptanceTest` | Passed: 5 tests |

Generated expression inventory was derived by searching all `${` / `#{` occurrences in `src/main`, excluding Spring configuration placeholders and the existing regex-based notification substitutions. The inventory includes the voting-assignee ternary as well as every bean reference and method in the allow-list; `DecisionTaskDelegate.variableName` remains a variable lookup and was not changed.

## Commands and actual results

Rows through "Module run 2" are retained from the previous worker's draft, not independently re-run here. Continuation evidence starts at "Resume start state" and the final build below supersedes all earlier runs.

| Run | Exact command | Actual result |
| --- | --- | --- |
| Source inspection | `mvn -B -ntp -f services/workflow-service/pom.xml dependency:sources '-DincludeGroupIds=org.flowable'` | Success; no tests |
| Initial compile | `mvn -f services/workflow-service/pom.xml -B -ntp -DskipTests compile` | Success; tests deliberately not run |
| Focused run 1 | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Failed: 47 passed, 8 failures, 1 error, 0 skipped |
| Focused run 2 | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Failed at test compilation; no tests ran |
| Focused run 3 | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Failed: 62 passed, 1 failure, 0 errors, 0 skipped |
| Module run 1 | `mvn -f services/workflow-service/pom.xml -B -ntp clean verify` | Failed: 301 passed, 0 failures, 63 context-start errors, 1 skipped |
| Focused run 4 | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Failed: 60 passed, 3 logging-assertion failures, 0 errors, 0 skipped |
| Focused run 5 | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Success: 63 passed, 0 failures/errors/skips |
| Superseded focused run | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Success: 64 passed, 0 failures/errors/skips; temporary additional check removed after scope clarification |
| Module run 2 | `mvn -f services/workflow-service/pom.xml -B -ntp clean verify` | Success: 364 passed, 0 failures/errors, 1 skipped; rerun after final diagnostic fix |
| Resume start state (coordinator-provided) | `mvn -f services/workflow-service/pom.xml -B -ntp clean verify` | Failed at test compilation: `await(String)` resolved to the local CountDownLatch helper; no tests ran |
| Continuation module run before additional security fixes | `mvn -f services/workflow-service/pom.xml -B -ntp clean verify` | Success: 368 passed, 0 failures/errors, 1 skipped (369 total); original 67 sandbox checks passed |
| Expanded focused run | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Failed: 72 passed, 3 failures, 0 errors/skips; three new conditional-event fixtures were rejected by XML schema before reaching the sandbox |
| Corrected focused run | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest' test` | Success: 75 passed, 0 failures/errors/skips |
| Module after sandbox review | `mvn -f services/workflow-service/pom.xml -B -ntp clean verify` | Failed: 375 passed, 1 failure, 0 errors, 1 skipped (377 total); all 75 sandbox checks passed; existing outbox claim-order test failed |
| Outbox diagnostic, temporary 100 repetitions | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=CaseInteractionAcceptanceTest#latestLiveIntentPrecedesBackfillAndClaimsAreExclusive' test` | Failed: 99 passed, 1 ordering failure, 0 errors/skips |
| Outbox explicit-due-row precondition, temporary 100 repetitions | `mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=CaseInteractionAcceptanceTest#latestLiveIntentPrecedesBackfillAndClaimsAreExclusive' test` | Success: 100 passed, 0 failures/errors/skips; temporary repetition/cleanup removed before final build |
| Round 0 final module run | `mvn -f services/workflow-service/pom.xml -B -ntp clean verify` | Success: 376 passed, 0 failures/errors, 1 skipped (377 total); includes all 75 sandbox checks |
| Diff whitespace check | `git diff --check` | Passed; no whitespace errors |


Initial failures were investigated rather than relaxing the allow-list:

- The first negative run used the wrong DMN result API, and one test tried to access `task` outside a task-listener context. DMN assertions now inspect failed audits; the task-method case uses a real task listener. Missing opaque engine identifiers now produce a clear refusal.
- Some initial task fixtures were rejected by Flowable's built-in validator before the sandbox hook. The final manifest tests skip only that optional validator and require the sandbox's own exception and warning for every manifest file.
- One script-listener fixture had invalid nested XML content. It now contains valid listener metadata and an inert placeholder body.
- One intermediate test compilation used audit methods on the list-returning DMN API. It was corrected to `executeWithAuditTrail`.
- The first full module run exposed a new test-context collision with the shared H2 database. The security class now uses its own H2 database, following the existing acceptance-test pattern.
- The final review also found a variable-value exposure in dynamic member diagnostics. Both property and method messages now use stable operation labels, with sentinel regressions.
- The log assertions caught opaque generated process-definition IDs for long keys and missing call-output location metadata. Logging now resolves the definition key through Flowable and uses the parent call activity when evaluating child output mappings.

The continuation compile failure was fixed by qualifying the Awaitility method, preserving the predecessor's scan-settling logic and the separate CountDownLatch helper. The three expanded-test failures were invalid conditional-event fixtures: adding `xsi:type="tFormalExpression"` made the language attribute schema-valid. XML validation remained enabled. No sandbox permission was broadened.

No pre-existing test needed a broader sandbox permission. The later module failure was in an existing outbox ordering test, not expression evaluation. The claim query filters rows by `available_at` before sorting by sequence. Immediate capture/claim with the real clock reproduced an ordering failure in 1 of 100 repetitions; the test had not explicitly made both rows due. Its fixture now sets only those two rows' availability to a fixed past timestamp. The real repository, ordering, and exclusive-claim assertions remain unchanged; 100 corrected repetitions and the final build passed. No production outbox logic changed. The security reviewer also checked this constant, fixture-scoped SQL and found no issue.

The counted skip is the existing H2-only immutable-history check in `PersonalDraftAcceptanceTest.postgresHistoryCannotBeUpdatedOrDeleted`; PostgreSQL migration tests ran separately. `PifOrderWorkflowAcceptanceTest` aborted in its before-all assumption because the optional sibling checkout is absent (Surefire reports zero tests for that class).

## Compatibility search

The source inventory below is retained from the first implementation. Review round 1 also scanned every deployed BPMN/DMN resource in the active local database; its results and per-definition artifact are recorded below.

The tracked baseline contains no standalone BPMN/DMN files; definitions are embedded in Java fixtures/factories and `scripts/verify-local-directory.mjs`. The repository-wide search found 16 existing files containing definition XML. The new corpus intentionally contains refused cases and is listed above.

| Existing item | Compatibility result and reason |
| --- | --- |
| `acceptance/BpmnFixtures.java:67` | The intentional unknown-function gateway remains refused. It is a negative fixture, not a working definition made incompatible. |
| `workflowdefinition/ReusableOverridesTest.java:37` | The intentional engine-object method expression remains invalid. It was already a negative authoring validation case. |
| `acceptance/DmnFixtures.java:41`, `acceptance/DecisionFailureAcceptanceTest.java:112`, `acceptance/DirectoryDmnAcceptanceTest.java:144`, `directory/EntraDmnAcceptanceTest.java:74` (all under the workflow-service test Java tree) | Raw native business-rule tasks are refused if deployed directly. Their normal platform publication path converts them to the approved `decisionTaskDelegate`; the existing publish/run tests cover that path. |
| `scripts/verify-local-directory.mjs:51` | Same authoring-only business-rule task: publish through the platform to obtain the approved delegate. The script itself was not run. |
| `docs/decisions/ADR-007-dmn-version-binding-and-bpmn-integration.md:21` | The documented rejected native DMN task option is also refused by the engine. This is not an executable example. |
| Explicit condition languages and native rendered form templates | No existing executable examples or native FormService rendering callers found; native rendering is now unavailable, while platform form-key metadata remains supported. |
| Remaining embedded fixtures, blank factories, and documentation variable examples | No forbidden Java calls or native code delegates found. Standard variable comparisons and assignment references remain supported. |

Existing platform INTERNAL/EXTERNAL service-task authoring metadata still requires its normal conversion to an approved delegate; it is not standalone executable Flowable configuration. Review round 1 subsequently scanned deployed local BPMN/DMN definitions without reading runtime variable values or changing data; no sibling repositories were scanned. The optional sibling PIF workflow fixture is absent from this worktree.

Search commands included `rg -n '\$\{|#\{' services/workflow-service/src/main/java`, `rg --files -g '*.bpmn' -g '*.bpmn20.xml' -g '*.dmn' -g '!**/target/**'`, and repository-wide `git grep` for native task/delegate metadata and expression method calls. XML-containing tracked source files were also enumerated with a small read-only Python scan.

## Independent review

Subagent: Application Security Engineer | model: gpt-6.1-sol (medium, default) | task: review resolver, engine parse guard, and negative-test coverage.

| Finding | Action and result |
| --- | --- |
| Custom multi-instance collection handlers and aggregators could instantiate arbitrary classpath classes. | Refuse every custom collection handler and aggregation implementation/type. Added three direct-deployment cases, including a canary-constructor check. The reviewer re-read the guard and confirmed the omission is closed. |
| Negative coverage should include script listeners, process event listeners, custom property resolvers, and bean-name shadowing. | Added those fixtures and a positive test proving a variable cannot replace a platform bean. |
| Dynamic member values could appear in refusal diagnostics. | Replaced evaluated member names with constant operation labels. Added two sentinel-value tests checking the exception, warning, and untouched canary. The reviewer confirmed closure. |
| Continuation review: explicit condition languages select Flowable scripting, bypassing the EL resolver. | Refuse every non-null condition language on sequence flows and conditional event definitions, including event-subprocess starts. Added four schema-valid direct-deployment canary fixtures. All passed; reviewer confirmed closure. |
| Continuation review: native JUEL form rendering uses its own unrestricted resolver. | Disable native form engines with an empty HashMap (supports null-key default lookup). Default/named rendering for start/task forms all refused; task form-key metadata retained. Reviewer confirmed closure. |
| Continuation review: deployed DMN function integration deserves explicit coverage. | Added `positive-functions.dmn`, deployed directly through the decision repository. All five approved function delegate classes work with a decision input comparison. |
| The engine pre-parse hook is a valid factory-equivalent boundary for XML deployments in Flowable 8. | Retained this smaller hook: it runs before listener/behavior construction and recursively checks subprocesses. Added an exact class allow-list so new model classes are refused by default. |

The earlier worker recorded the initial multi-instance/diagnostic findings above. A fresh Application Security Engineer review during continuation found the condition-language and native-form paths; both were fixed and re-reviewed before the final passing run. The reviewer checked the final harmless manifest and harness, resolver replacement, JSON access, bean identity, function mapping, DMN evaluation, refusal logging, and listener/task paths. Confirmed findings and their fixes are recorded above; no ordinary-method fallback was found. Its final reviews confirmed closure of both findings and made shipment conditional on passing verification. `java_expert` was not used: local Flowable 8 source and the security review supplied the needed hook details. The round 1 re-review was limited to requested items 1, 2, 5 and 7. No additional roles were used: there was no auth/RBAC, schema/migration, frontend or layout change, and the dispatched task required direct diagnosis without other helper workers. The deployment scanner was not independently reviewed, as requested by the scoped review brief.

## Scope, files, and remaining limits

| Changed path | Purpose |
| --- | --- |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/expressionsandbox/ExpressionSandboxConfiguration.java` | Wire both expression managers and the process engine parse hook; disable native form rendering. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/expressionsandbox/SandboxExpressions.java` | Read-only structured-data resolver, bean-method allow-list, and restricted function registration. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/expressionsandbox/SandboxBpmnParseHandler.java` | Refuse unsupported executable model elements, listeners, field injection, custom multi-instance code, and explicit condition languages. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/expressionsandbox/SandboxRefusal.java` | Structured refusal logging and scoped decision-cell location metadata. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/decisiondefinition/application/DirectoryRuleEngineExecutor.java` | Attach decision/input/output IDs to refusals while preserving directory-output handling. |
| `services/workflow-service/src/test/java/com/uobkh/workflowplatform/expressionsandbox/ExpressionSandboxTest.java` | Direct-engine negative cases, data/function positives, bean shadowing, and logging/canary checks. |
| `services/workflow-service/src/test/resources/security/` (109 files) | 101 manifest negatives, native form fixtures, deployment-time canaries, literal message-name and malformed-DMN cases, positive DMN cases, manifest and shared template. |
| `services/workflow-service/src/test/java/com/uobkh/workflowplatform/acceptance/WorkflowDependencyReviewAcceptanceTest.java` | Preserve the scan-settling regression fix and qualify Awaitility to fix compilation. |
| `services/workflow-service/src/test/java/com/uobkh/workflowplatform/acceptance/CaseInteractionAcceptanceTest.java` | Make both ordering-test fixture rows explicitly due before claiming. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/expressionsandbox/SandboxPlatformExpressions.java` | Restrict helper references to exact generated BPMN expression slots without evaluating them. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/expressionsandbox/SandboxDeploymentScan.java` | Loopback-only, server-enforced read-only repository inventory and static model/EL checks. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/groupvoting/GroupVotingService.java` | Check voting context and both thresholds before querying or inserting vote stages. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/workflowdefinition/application/ReusableOverrides.java` | Guard reusable helper context. |
| `services/workflow-service/src/main/java/com/uobkh/workflowplatform/reminder/BusinessCalendarReminderService.java` | Guard reminder scheduling context. |
| `services/workflow-service/src/main/resources/application.yml` | Explicitly disable unused Event Registry. |
| `services/workflow-service/src/test/java/com/uobkh/workflowplatform/expressionsandbox/SandboxReviewTest.java` | Pure-method/callback, cache, built-in, registry, scanner, literal message-name, model-mapping and cache-eviction checks. |
| `services/workflow-service/src/test/java/com/uobkh/workflowplatform/workflowdefinition/ReusableOverridesTest.java` | Give its existing helper fixture the platform CallActivity metadata. |
| `services/workflow-service/src/test/java/com/uobkh/workflowplatform/acceptance/ExecutionRecoveryAcceptanceTest.java` | Verify actual descending timestamps and unique paging despite mixed timestamp precision. |
| `docs/security/expression-sandbox-deployed-local-scan-20261119.tsv` | One row per observed deployed definition/version, with conservative static findings. |
| `docs/flowable.md` | Sandbox rules and bean/method allow-list. |
| `docs/security/expression-sandbox-test-report-20261119.md` | This evidence and handoff report. |

This uses the allowed equivalent Flowable engine hook rather than custom activity/listener factory subclasses. No dependencies, API shapes, database schemas, application XML validators, UI, deployment settings, or other worktrees changed. The previous worker recorded reading the shared checkout's `AGENTS.md` and stale `HANDOFF.md`; neither exists in the tracked base of this worktree, and neither shared file was changed.

UI/e2e: browser checks were skipped because this is an engine-internal change with no API-shape or UI change. Existing publish-to-run acceptance tests were included in the module run; no browser journey was added.

Remaining limits: ordinary Java objects and custom Map/List implementations in engine variables must come from trusted application code; implicit EL coercion and data reads can call their methods. Prefer JSON/scalars at external input boundaries. Native FormService template rendering is intentionally unavailable. This is not a CPU/memory/instance-count quota. Large data, costly expressions, loops, and timer volume still need separate operational limits. Layer 3 must add designer restrictions and earlier author-friendly validation. Approved platform operations remain available to workflow authors and keep their existing domain validation. Future Flowable upgrades or new platform beans/methods require explicit review and regression cases. Mutation of already-cached engine models by trusted application code is outside this author-supplied XML boundary. The test corpus is broad but not a mathematical proof against every future engine/library behavior.

Worktree: `C:/Users/sinhao.UOBKAYHIAN/orca/workspaces/Source/expression-sandbox`.
Branch: `task/expression-sandbox`, based on `origin/dev` at `8a3c416`.
No commit, merge, push, deployment, or shared-checkout changes were made.

## Review round 1

Summary: closed the requested hardening and compatibility items, added 76 sandbox checks, and retained all platform workflow acceptance coverage. The original 75 sandbox checks expanded to 151; the full module now reports 452 passes, no failures/errors, and 1 skip. No commit or deployment was made.

| Finding | What was done | Test/evidence | Result |
| --- | --- | --- | --- |
| 1. Exception mappings can load a class and catch a refusal. | Refuse non-empty mapExceptions on every Activity before behavior creation; platform generation contains no mappings. | Six XML fixture families (including nested subprocess mapping), direct model checks for all nine concrete allowed activity types, static-initializer canary. | Passed; no initializer ran. |
| 2. Platform methods were callable from arbitrary expressions. | Restrict AST helper references to exact generated MI collection/completion, reusable IN mappings and reminder timeDate slots; also retain domain context/metadata guards and 1–100 voting bounds. | All five methods in gateway conditions; same-element wrong slots; thresholds 0 and 101; unchanged stage/outbox counts; voting/reminder/reusable acceptance tests. | Passed; unsupported calls refused before effects. |
| 3. Custom expression manager lost its cache. | Restored process cache configuration; both managers now default to 4096 entries and cache text limit -1. | Same-expression identity and text-limit bypass on both managers. | Passed. Flowable 8 source confirms the process init branch is skipped for custom managers; its stock DMN init did not itself configure this cache. |
| 4. Stored definitions are re-parsed on cache miss. | Added a separate read-only local repository scanner using the same model guard and a non-evaluating JUEL AST pass. | Legacy definition deployed before guard installation, evicted from the definition cache and refused on reload; local inventory below. | Passed. Compatibility is deliberately conservative, not a claim that all runtime bindings are valid. |
| 5. Harmless data methods were refused. | Added the requested String and exact standard JDK Collection/Map methods. Excluded custom subclasses/delegation wrappers; validate String arguments, scalar membership data and comparators to block callbacks. | 17 positive method cases on both managers; 10 callback/custom-class negatives; deployed DMN .startsWith("x") input entry. | Passed; equals/hashCode/toString/comparator canaries untouched. |
| 6. Missing built-in identifiers. | Restore authenticatedUserId/currentTenantId from Flowable context as read-only scalars; always refuse variableContainer. | Both managers, variable shadowing and scalar dereference refusal. | Passed. No authentication or authorization mechanism changed. |
| 7. Unused Event Registry retained another expression engine. | Disable flowable.eventregistry.enabled; Boot also sets the native process disable flag. No application callers were found. | No engine bean, native disable flag true, inert .channel resource, full startup/build. | Passed. BPMN and DMN are the sandboxed engines; Event Registry is disabled. |
| 8. Untouched flag did not prove non-execution for placeholder-only cases. | Added active excluded-bean variants at every required expression position, timer-start deployment and a multi-process file. | 101 manifest cases, 2 native forms and callback tests. | Passed. Message-start names are literal, not evaluated expressions in this engine version; see evidence below. |
| 9. Misleading default decision label. | Use neutral unknown fallback and the process definition key for DefinitionVariableContainer deployment evaluation. | Deployment-time timer/multi-process negatives and structured warnings. | Passed. No process refusal is default-labelled as a decision. |
| 10. Cell separator was scrubbed. | Use colon between input-expression and input-entry IDs. | DMN refusal diagnostics in the module log. | Passed; colon is preserved by the sanitizer. |
| 11. Null input expression dereference in location logging. | Null-guard the local logging lookup; retain production XML validation. | Malformed DMN fails with Flowable's inputExpression schema diagnostic. | Passed for normal deployment. If schema validation is deliberately disabled, Flowable 8's own ELExecutionContextBuilder at line 98 dereferences the missing input before this hook; the proposed later diagnostic path is unreachable in that case. No vendor behavior was rewritten. |
| 12. Duplicate delegate/listener inventories. | One bean-policy map supplies BEANS and role-specific reference sets. | Existing service/listener acceptance cases and refused unknown delegates. | Passed. |
| 13. Per-call logger/regex creation. | Static Logger and precompiled sanitizer Pattern. | Existing diagnostic/canary tests and diff review. | Passed. |

The message-start observation was verified against Flowable 8 MessageEventDefinitionParseHandler: it copies the message name directly into messageRef. The new test deploys and starts by the literal canary-shaped name without invoking the bean. Timer-start expressions do evaluate at deployment and are refused. Flowable's collection XML attribute maps to inputDataItem, so the exact-slot guard uses that converter property. Subprocess-level mapException XML is ignored by that converter path; the XML regression therefore maps a nested service task, and separate model-level tests prove that a non-empty mapping on a SubProcess itself is refused.

Data-method compatibility limits are intentional: only the exact reviewed storage-owning JDK classes and immutable/empty/singleton factories are accepted. Wrappers can delegate to custom implementations and stay refused. Membership probes and stored keys/elements must be immutable scalars (or enums); custom sorted comparators are refused. String conversion methods use no object coercion. Arbitrary application objects still require trusted provenance for implicit EL coercion and existing structured-data reads. These changes add no general Java object access.

Subagent: Application Security Engineer | model: gpt-6.1-sol (medium, default) | task: re-review items 1, 2, 5 and 7.

The reviewer identified same-element slot reuse and implicit callback paths in the first revisions. Exact-slot AST checks and argument/data guards closed both; the reviewer confirmed no concrete remaining bypass in those four items, conditional on passing verification. It did not run tests or review the scanner. java_expert and other helper workers were not used.

### Local deployed-resource scan

Target was verified against the active workflow-service Deployment in local Docker kind cluster workflow-jwt-local and its Docker PostgreSQL container, then reached through loopback port 5433. No EKS or remote database was contacted. Credentials came from existing local configuration in memory and were never printed or written. The Java 21 standalone tool used BPMN and DMN RepositoryService APIs, schema updates and schedulers disabled, and server-enforced read-only connections confirmed by SHOW transaction_read_only. It evaluated no expressions and changed no definitions, instances, locks, schemas or rows.

| Local inventory | Result |
| --- | --- |
| Deployed BPMN definition/deployment pairs | 74 |
| Deployed DMN definition/deployment pairs | 23 |
| Definite static refusals | 0 |
| Definitions needing runtime binding/type/position review | 87 |
| Definitions with no static issue found | 10 |

The [per-definition inventory](expression-sandbox-deployed-local-scan-20261119.tsv) contains all 97 observed definitions, keeping versions distinct with definition key plus deployment ID. REVIEW flags identify unknown runtime bindings, structured-data types or platform-method context; they are not confirmed failures. STATIC_OK is not a runtime certification. Stored variables and external services were not read or exercised. Review these dynamic cases before rollout and rerun the inventory after further publishing.

Scanner setup failures were investigated without relaxing read-only enforcement: the default Java executable was Java 17, corrected to Maven's Java 21; schema metadata needed the schema-prefix flag and search path. Flowable's normal process-engine close hook then attempted an execution-lock UPDATE even with its executor inactive. PostgreSQL rejected it because the session was read-only, so no mutation occurred. The final query-only tool suppresses that cleanup (it owns no job locks), disables unused standalone configurators, and completes with exit 0 and an empty error log. The server read-only guard remained enabled throughout.

### Round 1 commands and real results

| Exact command | Result |
| --- | --- |
| mvn -f services/workflow-service/pom.xml -B -ntp -DskipTests compile | Passed before adding the scan CLI; no tests requested. |
| mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest,ReusableOverridesTest' test | Compile failure: Flowable engines are not AutoCloseable; no tests ran. Corrected explicit lifecycle cleanup. |
| mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest,ReusableOverridesTest,BusinessCalendarReminderAcceptanceTest,ReusableWorkflowAcceptanceTest,GroupVotingAcceptanceTest' test | 147 total: 126 passed, 6 fixture/expectation failures, 15 errors from the wrong collection model property, 0 skipped. Fixed converter-property use, child deployment in canary cases, placeholder negative, literal message semantics and subprocess fixture. |
| mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExpressionSandboxTest,SandboxReviewTest,ReusableOverridesTest,GroupVotingAcceptanceTest,BusinessCalendarReminderAcceptanceTest,ReusableWorkflowAcceptanceTest' test | First attempt failed test compilation: wrong EventRegistryEngine package and abstract Task fixture. Next attempt: 188 passed, 0 failures, 1 malformed-fixture schema error, 0 skipped. All 115 corpus tests and platform acceptance cases passed. |
| mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=SandboxReviewTest' test | First attempt: 35 passed, 1 upstream missing-input preprocessing error, 0 skipped after deliberately bypassing schema validation. Restored normal schema validation and tested its real diagnostic: 36 passed, 0 failures/errors/skips. |
| mvn -f services/workflow-service/pom.xml -B -ntp dependency:build-classpath '-Dmdep.outputFile=C:/Users/sinhao.UOBKAYHIAN/orca/workspaces/Source/expression-sandbox/.local/scan.classpath' | Passed; dependency path preparation, no tests. |
| python .local/run_local_sandbox_scan.py | Initial preflights stopped before database access while resolving local envFrom and the Java version; subsequent metadata/close setup failures remained server read-only. Final exit 0: 97 definitions, read-only confirmed, no error output; command invokes SandboxDeploymentScan using the compiled module and Maven dependency classpath. |
| mvn -f services/workflow-service/pom.xml -B -ntp clean verify | Before final scan-lifecycle cleanup: 452 passed, 0 failures/errors, 1 skipped. Next run: 451 passed, 1 existing timestamp-order test failure, 0 errors, 1 skipped. |
| mvn -f services/workflow-service/pom.xml -B -ntp '-Dtest=ExecutionRecoveryAcceptanceTest#mergesFailureAndNativeHistoryPagesWithoutDuplicatesAndFiltersOrigins' test | Passed: 1 test. The test now verifies all expected records and descending reported timestamps instead of assuming native millisecond and incident nanosecond timestamps preserve call order. No production sorting/auth logic changed. |
| mvn -f services/workflow-service/pom.xml -B -ntp clean verify | Final: 452 passed, 0 failures/errors, 1 skipped (453 total), including 115 corpus and 36 review checks. |
| git diff --check | Passed. |

The counted skip remains PersonalDraftAcceptanceTest.postgresHistoryCannotBeUpdatedOrDeleted on H2; PostgreSQL migration coverage passed. The optional sibling PIF checkout is absent and its before-all assumption reports zero tests. Browser/e2e checks remain skipped because this is engine-internal hardening with no UI or application API-shape change; publish/run acceptance coverage passed. No commit, push, merge or deployment occurred. Resource exhaustion limits, runtime binding review for stored definitions, and Layer 3 designer validation remain follow-ups.


## Review round 2

| Finding | Action | Test | Result |
| --- | --- | --- | --- |
| 1. Helper positions omitted documentation and extension text. | Inspect documentation, owned extension properties and string collections alongside the other model properties. | Voting task model with helper references in documentation and extension text, alongside its generated group-voting slots. | Passed. Generated voting slots remain valid; documentation and extension placements are refused. |
| 2. Map/List property reads accepted arbitrary implementations. | Require exact approved storage types and safe key types. Check stock Jackson receiver and child types before resolution or coercion. | Ordinary JDK and Jackson 2/3 reads, custom and wrapped collection refusal, embedded Java object refusal. | Passed. JDK and stock Jackson reads work; custom types and embedded Java objects are refused. |
| 3. The reflective walk followed navigation links. | Traverse process/subprocess containment iteratively and exclude graph navigation from owned-property inspection. | Model containing 4,000 connected tasks and 3,999 linked flows. | Passed. The linked model completed validation. |
| 4. Reusable call metadata was checked differently at deployment and execution. | Share the reusable call metadata predicate, including the presence of input mappings. | Same call model with and without input mappings. | Passed. The helper mapping is refused if input mappings are absent. |
| 5. Generated expressions and namespace were copied across layers. | Share the canonical BPMN text and namespace across publication, position checks and runtime guards. | Group voting, business calendar reminders and reusable workflow acceptance tests. | Passed. Generated platform expressions remain compatible. |
| 6. A bad resource could abort the scan. | Emit a resource ERROR row with the exception type and keep scanning. Reject DOCTYPEs before BPMN conversion. | DOCTYPE, malformed XML and a resource-read exception followed by a valid BPMN resource. | Passed. Three ERROR rows were recorded and the valid resource was still inspected. |
| 7. Method calls were also counted as property reads. | Visit the method receiver and arguments while classifying the method selector once. | Property receiver and direct method receiver cases, plus comparison against the original local scan. | 39 spurious property findings removed from the local scan. The receiver test passed and retained actual property-read warnings. |
| 8. The scan missed disabled native event and form uses. | Inventory .channel, .event and .form resources, BPMN eventType extensions and native formKey attributes in the Flowable, Activiti and Camunda namespaces. Form-key findings identify rendering compatibility while metadata stays available. | All three resource kinds, a Flowable eventType extension and a native formKey attribute. | Four local definitions carry native form keys. All disabled-feature detectors passed in the fixture. |
| 9. Voting reparsed thresholds and reminders looked up their current element again. | Parse thresholds once for voting start, check voting position on completion and reuse the guarded reminder boundary. | Group voting and business calendar reminder acceptance tests. | Passed. Both workflow suites retained their existing outcomes. |
| 10. Membership pre-scanned entire values every evaluation. | Use reviewed probe-driven JDK lookups, keep constant-size checks for small factory collections and search Hashtable once with probe-side equality. | Existing method compatibility and refusal checks plus mixed-list and Hashtable membership checks. | Passed. Standard membership and probe-driven callback guards remain covered. |

The original code's full membership pre-scan is gone. Hash-backed lookups retain their normal lookup complexity and natural sorted lookups retain theirs for approved probes. List membership still has its inherent search cost. Hashtable is the explicit exception to fast native lookup because it compares using stored keys; the sandbox searches once using the trusted probe's equality. Caching a validation result for a mutable Java collection can become stale after a write. Custom comparators, BigDecimal probes and naturally sorted BigInteger probes are refused. The stock Jackson path assumes application-created exact nodes have trusted backing storage and numeric payloads. Ordinary mapper-parsed JSON uses library-owned storage. Flowable model conversion and the separate element-type guard still walk nested subprocess containment recursively.

Subagent: Application Security Engineer | model: gpt-6.2-sol (medium, default) | task: Review round 2 items 1–4.

The scoped review confirmed the documentation and extension checks, iterative flow-graph traversal, and reusable metadata parity. It identified custom Jackson node and embedded Java object dispatch as a residual property-read issue. The reviewer verified the exact receiver/child type fix against local dependency source. The reviewer performed source checks and ran no tests.

### Round 2 local deployed-resource scan

The scan covered the same 97 definitions in the local Docker/kind database, with PostgreSQL transaction read-only mode confirmed, exit code 0 and an empty error log. No remote target was contacted. The [round 2 per-definition inventory](expression-sandbox-deployed-local-scan-round2-20261119.tsv) preserves separate deployment versions.

| Inventory | Round 1 | Round 2 |
| --- | ---: | ---: |
| BPMN definition/deployment pairs | 74 | 74 |
| DMN definition/deployment pairs | 23 | 23 |
| Definite static refusals | 0 | 0 |
| Definitions requiring review | 87 | 88 |
| Definitions with no static issue found | 10 | 9 |
| Structured-data property warning rows | 39 | 0 |
| Native form-key warning rows | 0 | 4 |

The method classification change removed 39 warning rows without changing any definition's overall review status. The four native form-key references affect four definitions. Three already needed review, and the fourth accounts for the increase from 87 to 88. The round 2 scan recorded zero ERROR rows and found no event-registry references, event/channel resources or standalone native form resources. The remaining review flags depend on runtime bindings, data types, platform expression positions or native form rendering use.

### Round 2 verification

| Check | Result |
| --- | --- |
| Focused ExpressionSandboxTest and SandboxReviewTest before adding the round 2 regressions | 151 passed, 0 failures, 0 errors, 0 skipped. |
| mvn -f services/workflow-service/pom.xml -B -ntp clean verify | Initial compile stopped on a duplicate scanner factory local and ran no tests. After renaming it, 459 passed and 1 skipped. The subsequent run with the JSON refinement passed 460 with 1 skipped. |
| mvn -f services/workflow-service/pom.xml -B -ntp clean verify | Final sources, including Flowable event extensions and form namespace coverage. Exit 0, 460 passed, 0 failures, 0 errors, 1 skipped. All 115 corpus checks and 44 review checks passed. |
| python .local/run_round2_local_sandbox_scan.py | Final sources. Exit 0, read-only mode confirmed, 97 definitions, 0 error rows and empty stderr. |
| git diff --check | Passed. |

The counted skip was PersonalDraftAcceptanceTest.postgresHistoryCannotBeUpdatedOrDeleted on H2. The optional sibling PIF checkout was absent and its before-all assumption reported zero tests. Browser checks were skipped for the engine-internal change. Changes remain uncommitted.


## Local deployment and workflow run test

The sandbox commit is `feec93cd79b6b87cd587edfc639af71d9890242f`. The tested merge on `task/sandbox-on-authz` is `7d36b754f01eb75fb563df64ce00ee502726859a`, with parents `530743cfad08e1fb5a6e550a23b980321ba2dd38` and `feec93cd79b6b87cd587edfc639af71d9890242f`. Maven `clean verify` on the merge completed with 527 tests, zero failures or errors, and one skip.

Only Workflow Service was replaced in kind `workflow-jwt-local`. PRE ran `workflow-jwt-local/workflow-service:530743c`. POST runs `workflow-service:7d36b75`. The migration gate completed, the pod became ready, health returned UP, and startup had no errors. The pod template diff contained only the image. Email and notifications used local Mailpit and the local Workbench inbox. The verified database dump is `.local/workflow-db-before-sandbox-20261119-1602.dump` and was preserved.

### Before and after

The inventory was frozen before test authoring. It contains the latest deployed version of 18 distinct process keys and all six versions of `ApprovalFlow_V1`. Reusable rows use a separately published pinned caller. Three historical Contract callers were also attempted. The requester started workflows or created cases through the Workbench gateway. The approver performed eligible tasks. Main and alternate are attempted routes. An eligibility gap means the available identities could not complete that task.

All 70 paired attempts had the same start, end and stop point or error. In each phase, 47 started, 11 ended, and 35 reached an eligibility gap. Values in the result columns are **started/ended**. The table includes case starts, which returned HTTP 201 for creation but stayed `PENDING_START` after Workflow Service returned HTTP 500 from `POST /api/v1/internal/case-workflows/start`. The four request types were `APPROVALTRESHOLD`, `CONTRACT_AMENDMENT`, `EMAIL_NOTIFICATION`, and `EMAIL_NOTIFICATION_TEST`. Those failures were present on PRE and POST.

| Workflow | Version | PRE | POST | Verdict |
| --- | ---: | --- | --- | --- |
| `ApprovalFlow_V1` | 1 | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | Eligibility gap |
| `ApprovalFlow_V1` | 2 | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | Eligibility gap |
| `ApprovalFlow_V1` | 3 | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | Eligibility gap |
| `ApprovalFlow_V1` | 4 | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | main, alternate: yes/no eligibility gap at `Activity_0swudu0` | Eligibility gap |
| `ApprovalFlow_V1` | 5 | main: yes/yes<br>alternate: yes/no at `Activity_0swudu0`, HTTP 500 `INTERNAL_ERROR` | main: yes/yes<br>alternate: yes/no at `Activity_0swudu0`, HTTP 500 `INTERNAL_ERROR` | OK where completed, Same baseline failure |
| `ApprovalFlow_V1` | 6 | main, alternate: yes/yes | main, alternate: yes/yes | OK |
| `Contract` | 1 | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 400 `DECISION_EVALUATION_FAILED` | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 400 `DECISION_EVALUATION_FAILED` | Same baseline failure |
| `Contract` | 3 | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 500 `INTERNAL_ERROR` | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 500 `INTERNAL_ERROR` | Same baseline failure |
| `Contract` | 4 | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_0swudu0` | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_0swudu0` | Eligibility gap |
| `Contract` | 6 | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 500 `INTERNAL_ERROR` | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 500 `INTERNAL_ERROR` | Same baseline failure |
| `MEW` | 3 | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_0uzg4bk` | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_0uzg4bk` | Eligibility gap |
| `Phase2Smoke20260922115218` | 1 | main: no/no, HTTP 500 `INTERNAL_ERROR` | main: no/no, HTTP 500 `INTERNAL_ERROR` | Same baseline failure |
| `approval_treshold_14d5d9c9d22a48e796a6877acbfab246` | 4 | main: yes/no eligibility gap at `Activity_04c0rn2`<br>Case API: no/no pending start, HTTP 500 | main: yes/no eligibility gap at `Activity_04c0rn2`<br>Case API: no/no pending start, HTTP 500 | Eligibility gap, Same baseline failure |
| `browserSmokeWorkflow` | 1 | main: yes/yes | main: yes/yes | OK |
| `contract_amendment_d81677ff4b4f414aae376d9734cba6d7` | 28 | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_1lqivg0`<br>Case API: no/no pending start, HTTP 500 | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_1lqivg0`<br>Case API: no/no pending start, HTTP 500 | Eligibility gap, Same baseline failure |
| `dmnApprovalProcessLive20260914` | 1 | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 400 `DECISION_NO_MATCH`<br>main with matching DMN inputs, alternate with matching DMN inputs: yes/no eligibility gap at `approvalTask` | main, alternate, main with verified assignee, alternate with verified assignee: no/no, HTTP 400 `DECISION_NO_MATCH`<br>main with matching DMN inputs, alternate with matching DMN inputs: yes/no eligibility gap at `approvalTask` | Eligibility gap, Same baseline failure |
| `emailnotification` | 4 | main: yes/yes | main: yes/yes | OK |
| `local_directory_5a3e6c5549a94e68b73951a2427321bc` | 1 | main: no/no blocked by directory dependency (`DIRECTORY_USER_UNAVAILABLE`) | main: no/no blocked by directory dependency (`DIRECTORY_USER_UNAVAILABLE`) | Blocked by dependency |
| `managerApprovalDmnLive20260914` | 1 | main, alternate: yes/no eligibility gap at `approvalTask` | main, alternate: yes/no eligibility gap at `approvalTask` | Eligibility gap |
| `multipleapprover` | 5 | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_0uzg4bk` | main, alternate, main with verified assignee, alternate with verified assignee: yes/no eligibility gap at `Activity_0uzg4bk` | Eligibility gap |
| `pif_fe4a83cd28c24953a8624a03996d7736` | 1 | main, alternate: yes/no eligibility gap at `Activity_0vxswv6`<br>main with verified assignee: yes/no eligibility gap at `Activity_0w8bc41`<br>alternate with verified assignee: yes/no eligibility gap at `Activity_18779g7` | main, alternate: yes/no eligibility gap at `Activity_0vxswv6`<br>main with verified assignee: yes/no eligibility gap at `Activity_0w8bc41`<br>alternate with verified assignee: yes/no eligibility gap at `Activity_18779g7` | Eligibility gap |
| `reminderflow` | 3 | main, alternate: yes/no eligibility gap at `Activity_0y0jq3h`<br>Case API: no/no pending start, HTTP 500 | main, alternate: yes/no eligibility gap at `Activity_0y0jq3h`<br>Case API: no/no pending start, HTTP 500 | Eligibility gap, Same baseline failure |
| `testemail` | 3 | main: no/no, HTTP 500 `INTERNAL_ERROR`<br>Case API: no/no pending start, HTTP 500 | main: no/no, HTTP 500 `INTERNAL_ERROR`<br>Case API: no/no pending start, HTTP 500 | Same baseline failure |
| `threeapprovers` | 3 | main, alternate: yes/yes | main, alternate: yes/yes | OK |
| `threeapproversCopye1996f2ff06f4cfb8dd84464bb4be084` | 2 | main, alternate: yes/yes | main, alternate: yes/yes | OK |
| `two_layer_approval_c6abc5f2f2f840f8a01d07a7d9e76176` | 1 | main, alternate: yes/yes | main, alternate: yes/yes | OK |

`Contract`, `MEW`, and `multipleapprover` invoked stored `Amount_Decision` versions. The contract amendment workflow invoked `contractamend__v11` and its transaction decision. The matching live DMN inputs (`amount=150000`, `riskLevel=LOW`, `customerType=STANDARD`) reached the pinned manager approval on both images. The initial nonmatching inputs returned `DECISION_NO_MATCH`. The local-directory item was blocked by `DIRECTORY_USER_UNAVAILABLE`. Group voting, the reminder's timed delivery, and the full PIF journey remain unverified because the case starts or task eligibility blocked those paths.

### ApprovalFlow_V1 conditions

- v1 has no stored sequence-flow condition.
- v2–v5 use `${approved == true}` on `Flow_0au7p1n` and `${approved = false}` on `Flow_1u6ea1l`. The single equals was the expression flagged for review. On v5, approve reached the end on both images and reject returned HTTP 500 `INTERNAL_ERROR` at `Activity_0swudu0` on both. v2–v4 stopped at task eligibility.
- v6 uses `${approved == true}` and `${approved == false}` on those same flows. Both routes reached an end on both images through the pinned caller.

The comparison found zero pass-to-fail regressions. The candidate logged these structured refusals on paths which also failed on PRE.

```text
Expression sandbox refused definition=Amount_Decision__v1 element=LiteralExpression_0zhmkw8 identifier=identifier:Contract
Expression sandbox refused definition=ApprovalFlow_V1 element=Activity_0swudu0 identifier=identifier:approvalRoute
Expression sandbox refused definition=ApprovalFlow_V1 element=Activity_0swudu0 identifier=identifier:approverUser
```

### Running instances, smoke and rollback

One intentionally paused PRE PIF test instance continued from `Activity_0vxswv6` to `Activity_0w8bc41` after the switch. The approver completed one task. The next task was outside that identity's eligibility.

The requester authored `sandbox_smoke_20261119_new` v1, the approver published it, and the requester ran it to its end. A headless signed-in Playwright check (`.local/sandbox-ui.spec.cjs`, line reporter) passed for the published workflow designer and `/workflow/cases`. The designer rendered the BPMN canvas. Cases returned its page data and displayed the table. Neither check recorded console errors or failing workflow-service calls. The initial Cases assertion used a response counter too early. The passing test waited for the Cases API response directly.

Workflow Service remains on `workflow-service:7d36b75`. The rollback tag was created in kind from the exact image ID used by the PRE pod. To restore that image, run the following commands. The test workflows and cases remain in the local database. The designer runs use business key prefixes `sandbox-smoke-20261119-pre-` and `sandbox-smoke-20261119-post-`. Case API assigns its normal case numbers as business keys. The equivalent prefix is stored in the test case payload's `smokeKey` field.

```powershell
docker exec workflow-jwt-local-control-plane kubectl --kubeconfig /etc/kubernetes/admin.conf -n workflow-jwt-local set image deployment/workflow-service app=workflow-service:rollback-20261119-1602
docker exec workflow-jwt-local-control-plane kubectl --kubeconfig /etc/kubernetes/admin.conf -n workflow-jwt-local rollout status deployment/workflow-service --timeout=95s
Invoke-WebRequest http://localhost:8080/actuator/health
```

### Local test publications

Workflow and decision publishing access both returned true for the approver. The publication list contains only workflows, all version 1.

- `sandbox_smoke_20261119_approvalflow_v1_1` v1 calls `ApprovalFlow_V1` v1.
- `sandbox_smoke_20261119_approvalflow_v1_2` v1 calls `ApprovalFlow_V1` v2.
- `sandbox_smoke_20261119_approvalflow_v1_3` v1 calls `ApprovalFlow_V1` v3.
- `sandbox_smoke_20261119_approvalflow_v1_4` v1 calls `ApprovalFlow_V1` v4.
- `sandbox_smoke_20261119_approvalflow_v1_5` v1 calls `ApprovalFlow_V1` v5.
- `sandbox_smoke_20261119_approvalflow_v1_6` v1 calls `ApprovalFlow_V1` v6.
- `sandbox_smoke_20261119_managerapprovaldmnlive20260914_1` v1 calls `managerApprovalDmnLive20260914` v1.
- `sandbox_smoke_20261119_threeapprovers_3` v1 calls `threeapprovers` v3.
- `sandbox_smoke_20261119_threeapproverscopye1996f2ff06f4cfb8dd84464bb4be084_2` v1 calls `threeapproversCopye1996f2ff06f4cfb8dd84464bb4be084` v2.
- `sandbox_smoke_20261119_two_layer_approval_c6abc5f2f2f840f8a01d07a7d9e76176_1` v1 calls `two_layer_approval_c6abc5f2f2f840f8a01d07a7d9e76176` v1.
- `sandbox_smoke_20261119_new` v1 is the publish-and-run smoke workflow.


## Case API 8663cc6 local deploy

The clean task merge `8663cc6` was used to build `workflow-jwt-local/case-api:8663cc6`. Case API `clean verify` previously reported 109 tests, zero failures, and 27 skips on that commit. Only the Case API image changed in kind `workflow-jwt-local`. The pod has one ready replica, health is UP, and the startup log has no errors. Workflow Service remains on `workflow-service:7d36b75`.

### Migration and backup

The original migration gate rejected applied V11 as unresolved. Both the applied `V11__configuration_personal_authoring.sql` row and the committed `V13__configuration_personal_authoring.sql` have checksum `115306290`. The repository history contains no committed V11 for this migration, so the drift was local. With user approval, one guarded transaction changed only that successful history row's version and script fields to V13. The normal migration gate then applied V14, V15, V16 and V17. All four recorded success. The database history now contains successful V1–V10 and V13–V17.

The pre-migration database backup is `.local/case-api-db-before-8663cc6-20261119-1723.dump`. The `pg_restore --list` check confirmed that the archive contains the Case API schema history and case table. The backup was kept in place.

### Signed-in smoke

Each retry used the original test case inputs through the same Workbench Case API creation endpoint, `POST /api/services/workflow-platform-cases/api/v1/cases`. A new local case was created per request. All four remained `PENDING_START` after the downstream `POST /api/v1/internal/case-workflows/start` returned HTTP 500.

| Workflow | Case creation | Workflow start |
| --- | --- | --- |
| approval_treshold | HTTP 201 | HTTP 500 |
| contract_amendment | HTTP 201 | HTTP 500 |
| reminderflow | HTTP 201 | HTTP 500 |
| testemail | HTTP 201 | HTTP 500 |

Workflow Service logged a PostgreSQL length violation for each insert into `application.case_start_identity`. The `request_hash` column is `varchar(256)`. The start code stores the workflow identifiers and serialized variables in that column, which exceeds the limit for these inputs. The error occurs before the engine starts the workflow. The Case API rollout did not resolve these existing failures.

The approver requested a requester-owned case they could not see. The plain, zero-padded, matrix-suffix and percent-encoded-digit requests each returned HTTP 404, `CASE_NOT_FOUND`, and `Case not found`. The requester fetched the same case with HTTP 200.

The signed-in Playwright smoke passed with one test in `.local/case-api-8663cc6-ui.spec.cjs`. The Cases list at `/workflow/cases` and one case detail page loaded with HTTP 200, visible content, and zero console or network errors.

### Rollback

The rollback conditions did not occur, so `workflow-jwt-local/case-api:8663cc6` remains active. The kind rollback tag points to the exact image used by the original Case API pod. These commands replace only the Case API image.

```powershell
docker exec workflow-jwt-local-control-plane kubectl --kubeconfig /etc/kubernetes/admin.conf -n workflow-jwt-local set image deployment/case-api app=workflow-jwt-local/case-api:rollback-20261119-1723
docker exec workflow-jwt-local-control-plane kubectl --kubeconfig /etc/kubernetes/admin.conf -n workflow-jwt-local rollout status deployment/case-api --timeout=100s
Invoke-WebRequest http://localhost:8081/actuator/health
```
