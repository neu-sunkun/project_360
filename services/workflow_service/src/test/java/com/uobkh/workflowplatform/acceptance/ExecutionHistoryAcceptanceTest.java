package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.executionhistory.ExecutionHistoryQueryService;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import com.uobkh.workflowplatform.executionhistory.IncidentInput;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowDetailResponse;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import org.flowable.engine.TaskService;
import org.flowable.engine.RuntimeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ExecutionHistoryAcceptanceTest {

    @Autowired WorkflowDefinitionService definitions;
    @Autowired WorkflowExecutionService executions;
    @Autowired WorkflowTaskService tasks;
    @Autowired TaskService flowableTasks;
    @Autowired ExecutionHistoryQueryService history;
    @Autowired ExecutionContextResolver contextResolver;
    @Autowired ExecutionIncidentService incidents;
    @Autowired RuntimeService runtimeService;
    private final List<String> createdProcessIds = new ArrayList<>();

    @AfterEach
    void removeActiveTestExecutions() {
        for (String processInstanceId : createdProcessIds) {
            if (runtimeService.createProcessInstanceQuery().processInstanceId(processInstanceId).count() > 0) {
                runtimeService.deleteProcessInstance(processInstanceId, "acceptance test cleanup");
            }
        }
        createdProcessIds.clear();
    }

    @Test
    void assignsAndReassignsGeneralWorkWithAuditWithoutCompletingIt() {
        for (String action : List.of("COMPLETE", "SUBMIT_INFORMATION", "REVIEW", "ACKNOWLEDGE")) {
            String key = "assignment" + action.replace("_", "");
            String xml = BpmnFixtures.reusableUserTask(key, "General work")
                    .replace("<bpmn:userTask ", "<bpmn:userTask app:userTaskAction=\"" + action + "\" ");
            createAndPublish("Assignment " + action, key, xml);
            var process = executions.start(new StartProcessRequest(key, 1, null, Map.of()));
            createdProcessIds.add(process.processInstanceId());
            var engineTask = flowableTasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult();
            var task = tasks.get(engineTask.getId());

            assertThat(tasks.assign(task.id(), " alice@example.test ", "operator", "trace-assign").assignee())
                    .isEqualTo("alice@example.test");
            assertThat(tasks.assign(task.id(), "bob@example.test", "operator", "trace-reassign").assignee())
                    .isEqualTo("bob@example.test");
            assertThat(flowableTasks.createTaskQuery().processInstanceId(process.processInstanceId()).active().count()).isEqualTo(1);
            assertThat(tasks.get(task.id()).completionAction()).isEqualTo(action);
            var events = history.timeline(process.processInstanceId(), true, 0, 50).items().stream()
                    .filter(event -> "TASK_ASSIGNED".equals(event.eventType())).toList();
            assertThat(events).hasSize(2);
            assertThat(events).anySatisfy(event -> {
                assertThat(event.actor()).isEqualTo("operator");
                assertThat(event.details()).containsEntry("previousAssignee", "alice@example.test")
                        .containsEntry("assignee", "bob@example.test");
            });
            assertThatThrownBy(() -> tasks.assign(task.id(), " ", "operator", null))
                    .hasMessageContaining("Enter an assignee");
            assertThatThrownBy(() -> tasks.assign(task.id(), "x".repeat(121), "operator", null))
                    .hasMessageContaining("120 characters");
            runtimeService.suspendProcessInstanceById(process.processInstanceId());
            assertThatThrownBy(() -> tasks.assign(task.id(), "charlie", "operator", null))
                    .hasMessageContaining("Only active tasks");
            runtimeService.activateProcessInstanceById(process.processInstanceId());
            tasks.complete(task.id(), "SUBMIT_INFORMATION".equals(action)
                    ? Map.of("submittedInformation", "test") : Map.of());
            assertThatThrownBy(() -> tasks.assign(task.id(), "charlie", "operator", null))
                    .hasMessageContaining("was not found");
        }
    }

    @Test
    void approvalAssigneesRemainReadOnlyIncludingLegacyTasks() {
        for (boolean explicit : List.of(false, true)) {
            String key = explicit ? "explicitReadOnlyApproval" : "legacyReadOnlyApproval";
            String xml = BpmnFixtures.reusableUserTask(key, "Approval");
            if (explicit) xml = xml.replace("<bpmn:userTask ", "<bpmn:userTask app:userTaskAction=\"APPROVAL\" ");
            createAndPublish(key, key, xml);
            var process = executions.start(new StartProcessRequest(key, 1, null, Map.of()));
            createdProcessIds.add(process.processInstanceId());
            var engineTask = flowableTasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult();
            var task = tasks.get(engineTask.getId());
            tasks.claim(task.id(), "selected-approver");
            assertThatThrownBy(() -> tasks.assign(task.id(), "other-user", "operator", null))
                    .hasMessageContaining("Approval task assignees");
            assertThat(tasks.get(task.id()).assignee()).isEqualTo("selected-approver");
            assertThat(history.timeline(process.processInstanceId(), true, 0, 50).items())
                    .noneMatch(event -> "TASK_ASSIGNED".equals(event.eventType()));
        }
    }

    @Test
    void mergesEngineActivityAndAppendOnlyCommandEvents() {
        createAndPublish("Execution Audit", "executionAudit", BpmnFixtures.reusableUserTask(
                "executionAudit", "Audit Approval"));
        var process = executions.start(new StartProcessRequest(
                "executionAudit", 1, "AUDIT-1", Map.of()), "starter", "trace-start");
        createdProcessIds.add(process.processInstanceId());
        var task = flowableTasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult();

        tasks.claim(task.getId(), "approver", "claim-operator", "trace-claim");
        tasks.complete(task.getId(), Map.of("approved", true, "approvalComment", "safe"),
                "approver", "trace-complete");

        var timeline = history.timeline(process.processInstanceId(), true, 0, 50);
        assertThat(timeline.items()).extracting(item -> item.eventType())
                .contains("PROCESS_STARTED", "TASK_CLAIMED", "TASK_APPROVED", "PROCESS_COMPLETED",
                        "ACTIVITY_COMPLETED");
        assertThat(timeline.items().stream().filter(item -> item.eventType().equals("TASK_APPROVED"))
                .findFirst().orElseThrow().details().toString()).doesNotContain("approvalComment");
        assertThat(timeline.items().stream().filter(item -> item.eventType().equals("TASK_APPROVED"))
                .findFirst().orElseThrow().traceId()).isEqualTo("trace-complete");
    }

    @Test
    void deduplicatesDeadLetterReconciliationAndPreservesJobLifecycle() {
        createAndPublish("Job Incident Audit", "jobIncidentAudit", BpmnFixtures.reusableUserTask(
                "jobIncidentAudit", "Wait For Job Incident"));
        var process = executions.start(new StartProcessRequest(
                "jobIncidentAudit", 1, "JOB-INCIDENT-1", Map.of()), "starter", "trace-job-start");
        createdProcessIds.add(process.processInstanceId());
        var context = contextResolver.resolve(process.processInstanceId());

        incidents.record(new IncidentInput(context, "asyncActivity", null, "job-1",
                "ASYNC_JOB", "ERROR", "JOB_EXECUTION_FAILED", "The async job failed.",
                null, "flowable-engine", "job-trace-1", "job-failure:job-1:2"));
        var incidentId = incidents.record(new IncidentInput(context, "asyncActivity", null, "job-1",
                "DEAD_LETTER_JOB", "CRITICAL", "JOB_DEAD_LETTERED",
                "The async job exhausted retries.", null, "flowable-engine", "job-trace-2",
                "dead-letter:job-1"));
        var reconciledId = incidents.record(new IncidentInput(context, "asyncActivity", null, "job-1",
                "DEAD_LETTER_JOB", "CRITICAL", "JOB_DEAD_LETTERED",
                "The async job exhausted retries.", null, "dead-letter-reconciler", null,
                "dead-letter:job-1"));

        var detail = incidents.detail(incidentId);
        assertThat(reconciledId).isEqualTo(incidentId);
        assertThat(detail.incident().status()).isEqualTo("DEAD_LETTERED");
        assertThat(detail.incident().attemptCount()).isEqualTo(2);
        assertThat(detail.events()).extracting(event -> event.action())
                .containsExactly("DEAD_LETTERED", "OPENED");
        assertThat(incidents.global("DEAD_LETTERED", "CRITICAL", "DEAD_LETTER_JOB", 0, 25).items())
                .extracting(item -> item.id()).contains(incidentId);
    }

    @Test
    void retainsIncidentWhenTaskCompletionRollsBack() {
        createAndPublish("Failing Execution", "failingExecution", BpmnFixtures.userTaskWithFailingGateway(
                "failingExecution", "Approval Before Failure"));
        var process = executions.start(new StartProcessRequest(
                "failingExecution", 1, "INCIDENT-1", Map.of()), "starter", "trace-failing-start");
        createdProcessIds.add(process.processInstanceId());
        var task = flowableTasks.createTaskQuery().processInstanceId(process.processInstanceId()).singleResult();

        assertThatThrownBy(() -> tasks.complete(task.getId(), Map.of("approved", true),
                "approver", "trace-failure")).isInstanceOf(RuntimeException.class);

        assertThat(flowableTasks.createTaskQuery().taskId(task.getId()).singleResult()).isNotNull();
        var incidents = history.incidents(process.processInstanceId(), true, 0, 25);
        assertThat(incidents.items()).hasSize(1);
        assertThat(incidents.items().getFirst().errorCode()).isEqualTo("TASK_COMPLETION_FAILED");
        assertThat(incidents.items().getFirst().lastTraceId()).isEqualTo("trace-failure");
    }

    @Test
    void includesReusableChildrenAndPagesTheMergedTimelineWithoutOverlap() {
        WorkflowDetailResponse child = definitions.create(new CreateWorkflowRequest(
                "History Child", "historyChild", WorkflowType.REUSABLE, null), "test");
        definitions.saveDraft(child.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTask("historyChild", "Child Approval"), child.draft().lockVersion()));
        definitions.publish(child.definition().id(), "test");

        WorkflowDetailResponse parent = definitions.create(new CreateWorkflowRequest(
                "History Parent", "historyParent", WorkflowType.MAIN, null), "test");
        definitions.saveDraft(parent.definition().id(), new SaveDraftRequest(
                BpmnFixtures.parent("historyParent", "historyChildCall", child.definition().id(), 1),
                parent.draft().lockVersion()));
        definitions.publish(parent.definition().id(), "test");

        var process = executions.start(new StartProcessRequest(
                "historyParent", 1, "HISTORY-PARENT-1", Map.of("requestId", "REQ-HISTORY")),
                "starter", "trace-parent-start");
        createdProcessIds.add(process.processInstanceId());
        String childProcessId = executions.get(process.processInstanceId())
                .childProcesses().getFirst().processInstanceId();
        var childTask = flowableTasks.createTaskQuery().processInstanceId(childProcessId).singleResult();
        tasks.complete(childTask.getId(), Map.of("approved", true), "approver", "trace-child-complete");

        var completeTimeline = history.timeline(process.processInstanceId(), true, 0, 100);
        assertThat(completeTimeline.items()).extracting(item -> item.processInstanceId())
                .contains(process.processInstanceId(), childProcessId);
        assertThat(history.timeline(process.processInstanceId(), false, 0, 100).items())
                .noneMatch(item -> childProcessId.equals(item.processInstanceId()));

        var firstPage = history.timeline(process.processInstanceId(), true, 0, 2);
        var secondPage = history.timeline(process.processInstanceId(), true, 1, 2);
        assertThat(firstPage.totalElements()).isEqualTo(completeTimeline.totalElements());
        assertThat(secondPage.totalElements()).isEqualTo(completeTimeline.totalElements());
        HashSet<String> firstPageIds = new HashSet<>();
        firstPage.items().forEach(item -> firstPageIds.add(item.id()));
        assertThat(secondPage.items()).noneMatch(item -> firstPageIds.contains(item.id()));
        assertThat(java.util.stream.Stream.concat(firstPage.items().stream(), secondPage.items().stream())
                .map(item -> item.id()).toList())
                .containsExactlyElementsOf(completeTimeline.items().stream().limit(4).map(item -> item.id()).toList());
    }

    @Test
    void listsRootExecutionsWithExplicitOriginAndActiveIncidentFiltering() {
        createAndPublish("Monitored Execution", "monitoredExecution", BpmnFixtures.reusableUserTask(
                "monitoredExecution", "Monitor Approval"));
        var process = executions.start(new StartProcessRequest("monitoredExecution", 1, "TEST-MONITOR-1",
                Map.of(), ExecutionOrigin.TEST, "test-run-1"), "tester", "trace-monitor-start");
        createdProcessIds.add(process.processInstanceId());
        var context = contextResolver.resolve(process.processInstanceId());
        incidents.record(new IncidentInput(context, "monitorActivity", null, null,
                "TEST_FAILURE", "ERROR", "MONITOR_TEST_FAILURE", "A safe test incident.", null,
                "test", "trace-monitor-incident", "monitor-test:" + process.processInstanceId()));

        var page = executions.list("monitoredExecution", "MONITOR", "ACTIVE", ExecutionOrigin.TEST,
                null, null, true, 0, 25);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.processInstanceId()).isEqualTo(process.processInstanceId());
            assertThat(item.origin()).isEqualTo("TEST");
            assertThat(item.originReference()).isEqualTo("test-run-1");
            assertThat(item.status()).isEqualTo("FAILED");
            assertThat(item.currentStep()).contains("Monitor Approval");
            assertThat(item.activeIncidentCount()).isEqualTo(1);
            assertThat(item.highestIncidentSeverity()).isEqualTo("ERROR");
        });
        assertThat(executions.get(process.processInstanceId()).origin()).isEqualTo("TEST");
    }

    private void createAndPublish(String name, String key, String bpmn) {
        var workflow = definitions.create(new CreateWorkflowRequest(name, key, WorkflowType.MAIN, null), "test");
        definitions.saveDraft(workflow.definition().id(), new SaveDraftRequest(
                bpmn, workflow.draft().lockVersion()));
        definitions.publish(workflow.definition().id(), "test");
    }

    @Test
    void incidentDisplayUsesCaseOriginAndPinnedPublishedStepWithoutChangingHistory() {
        var workflow = definitions.create(new CreateWorkflowRequest("Incident display", "incidentDisplay",
                WorkflowType.MAIN, null), "test");
        definitions.saveDraft(workflow.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTask("incidentDisplay", "Original approval"), workflow.draft().lockVersion()));
        definitions.publish(workflow.definition().id(), "test");
        var process = executions.start(new StartProcessRequest("incidentDisplay", 1, "EM-202610-0000008",
                Map.of(), ExecutionOrigin.CASE, "8"));
        createdProcessIds.add(process.processInstanceId());
        var context = contextResolver.resolve(process.processInstanceId());
        var id = incidents.record(new IncidentInput(context, "approvalTask", null, null, "TASK_COMPLETION", "ERROR",
                "TEST_FAILURE", "A safe failure.", null, "test", null, "display:" + process.processInstanceId()));
        var draft = definitions.createDraft(workflow.definition().id(), "test");
        definitions.saveDraft(workflow.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTask("incidentDisplay", "New approval"), draft.lockVersion()));
        definitions.publish(workflow.definition().id(), "test");

        var detail = incidents.detail(id);
        assertThat(detail.incident().caseNumber()).isEqualTo("EM-202610-0000008");
        assertThat(detail.incident().activityName()).isEqualTo("Original approval");
        assertThat(detail.incident().activityType()).isEqualTo("User task");
        assertThat(detail.incident().activityId()).isEqualTo("approvalTask");
        assertThat(incidents.forProcesses(List.of(process.processInstanceId()), 0, 25).items())
                .singleElement().satisfies(item -> assertThat(item.caseNumber()).isEqualTo("EM-202610-0000008"));
        assertThat(incidents.global(null, null, null, 0, 100).items()).anySatisfy(item -> {
            assertThat(item.id()).isEqualTo(id);
            assertThat(item.activityName()).isEqualTo("Original approval");
        });
        assertThat(incidents.detail(id).events()).isEqualTo(detail.events());

        var failedStartContext = new com.uobkh.workflowplatform.executionhistory.ExecutionContext(
                null, null, workflow.definition().id(), "incidentDisplay", 1, "EM-202610-0000009");
        var failedStart = incidents.record(new IncidentInput(failedStartContext, null, null, null,
                "PROCESS_START", "ERROR", "TEST_START_FAILURE", "A safe start failure.", null,
                "test", null, "display-start:" + workflow.definition().id()), "CASE", "9");
        assertThat(incidents.detail(failedStart).incident().caseNumber()).isEqualTo("EM-202610-0000009");
    }
}
