package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowDetailResponse;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowVersionResponse;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.application.DependencyPublicationWorker;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDependencyReview;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.ProcessInstanceResponse;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ReusableWorkflowAcceptanceTest {

    @Autowired
    private WorkflowDefinitionService definitions;
    @Autowired private WorkflowDependencyReview dependencyReview;
    @Autowired private DependencyPublicationWorker dependencyWorker;
    @Autowired private JdbcClient jdbc;

    @Autowired
    private WorkflowExecutionService executions;

    @Autowired
    private TaskService taskService;

    @Autowired
    private HistoryService historyService;
    @Autowired private org.flowable.engine.RuntimeService runtimeService;
    @Autowired private com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService taskCommands;
    @Autowired private com.uobkh.workflowplatform.executionhistory.ExecutionHistoryQueryService executionHistory;

    @Test
    void reusableWaitStateShowsTheSuppliedNameInCurrentActivitiesAndHistory() {
        var child = create("Reusable wait", "overrideWait", WorkflowType.REUSABLE);
        save(child, BpmnFixtures.reusableUserTask("overrideWait", "Default wait").replace("bpmn:userTask", "bpmn:receiveTask"));
        definitions.publish(child.definition().id(), "test");
        var parent = create("Wait caller", "overrideWaitCaller", WorkflowType.MAIN);
        String override = "[{\"elementId\":\"approvalTask\",\"property\":\"name\",\"value\":\"Credit response pending\"}]";
        save(parent, BpmnFixtures.parent("overrideWaitCaller", "call", child.definition().id(), 1)
                .replace("<bpmn:callActivity ", "<bpmn:callActivity app:elementOverrides=\"" + override.replace("\"", "&quot;") + "\" "));
        definitions.publish(parent.definition().id(), "test");
        var started = executions.start(new StartProcessRequest("overrideWaitCaller", 1, "WAIT-OVERRIDE", Map.of("requestId", "wait")));
        String id = childProcess(started.processInstanceId()).getId();
        assertThat(executions.get(id).currentActivities()).anyMatch(activity -> "Credit response pending".equals(activity.activityName()));
        runtimeService.trigger(runtimeService.createExecutionQuery().processInstanceId(id).activityId("approvalTask").singleResult().getId());
        assertThat(executions.history(id).activities()).anyMatch(activity -> "Credit response pending".equals(activity.activityName()));
    }

    @Test
    void anElementOverrideDoesNotChangeOtherTasksUsingTheSameInputVariable() {
        var child = create("Shared assignment", "sharedOverrideChild", WorkflowType.REUSABLE);
        String xml = BpmnFixtures.reusableUserTask("sharedOverrideChild", "First work")
                .replace("name=\"First work\"", "name=\"First work\" app:assignee=\"${worker}\"")
                .replace("sourceRef=\"approvalTask\" targetRef=\"end\"", "sourceRef=\"approvalTask\" targetRef=\"other\"")
                .replace("</bpmn:process>", "<bpmn:userTask id=\"other\" name=\"Other work\" app:assignee=\"${worker}\"/><bpmn:sequenceFlow id=\"finish\" sourceRef=\"other\" targetRef=\"end\"/></bpmn:process>");
        save(child, xml); definitions.publish(child.definition().id(), "test");
        var parent = create("Shared caller", "sharedOverrideParent", WorkflowType.MAIN);
        String override = "[{\"elementId\":\"approvalTask\",\"property\":\"assignee\",\"value\":\"specific-user\"}]";
        save(parent, BpmnFixtures.parent("sharedOverrideParent", "call", child.definition().id(), 1)
                .replace("<bpmn:callActivity ", "<bpmn:callActivity app:elementOverrides=\"" + override.replace("\"", "&quot;") + "\" ")
                .replace("app:inputMappings=\"[{&quot;source&quot;:&quot;requestId&quot;,&quot;target&quot;:&quot;requestId&quot;}]\"",
                        "app:inputMappings=\"[{&quot;source&quot;:&quot;worker&quot;,&quot;target&quot;:&quot;worker&quot;}]\""));
        definitions.publish(parent.definition().id(), "test");
        var execution = executions.start(new StartProcessRequest("sharedOverrideParent", 1, "SHARED-OVERRIDE", Map.of("worker", "default-user")));
        String id = childProcess(execution.processInstanceId()).getId();
        Task first = taskService.createTaskQuery().processInstanceId(id).singleResult();
        assertThat(first.getAssignee()).isEqualTo("specific-user");
        taskService.complete(first.getId());
        Task second = taskService.createTaskQuery().processInstanceId(id).singleResult();
        assertThat(second.getAssignee()).isEqualTo("default-user");
        taskService.complete(second.getId());
    }

    @Test
    void completionProtectsPinnedReusableAssignmentInputsAndOutputs() {
        var child = create("Approval child", "assignmentGuardChild", WorkflowType.REUSABLE);
        String childXml = BpmnFixtures.reusableUserTask("assignmentGuardChild", "Child approval")
                .replace("name=\"Child approval\"", "name=\"Child approval\" app:assignee=\"${approver}\"");
        save(child, childXml);
        definitions.publish(child.definition().id(), "test");

        var parent = create("Approval caller", "assignmentGuardParent", WorkflowType.MAIN);
        String input = """
                [{"source":"senderEntraId","target":"approver"},{"source":"outputSeed","target":"childOutput"}]
                """;
        String overrides = """
                [{"elementId":"approvalTask","property":"assignee","value":"${overrideApprover}"}]
                """;
        String parentXml = BpmnFixtures.parent("assignmentGuardParent", "call", child.definition().id(), 1)
                .replace("<bpmn:callActivity ", "<bpmn:callActivity app:elementOverrides=\"" + xmlQuotes(overrides) + "\" ")
                .replace("[{&quot;source&quot;:&quot;requestId&quot;,&quot;target&quot;:&quot;requestId&quot;}]", xmlQuotes(input))
                .replace("&quot;approvalComment&quot;,&quot;target&quot;:&quot;comment&quot;", "&quot;childOutput&quot;,&quot;target&quot;:&quot;parentApprover&quot;")
                .replace("sourceRef=\"start\" targetRef=\"call\"", "sourceRef=\"start\" targetRef=\"earlier\"")
                .replace("sourceRef=\"call\" targetRef=\"end\"", "sourceRef=\"call\" targetRef=\"later\"")
                .replace("</bpmn:process>", """
                        <bpmn:userTask id="earlier" name="Prepare order" app:userTaskAction="COMPLETE" app:assignee="operator"/>
                        <bpmn:sequenceFlow id="enterCall" sourceRef="earlier" targetRef="call"/>
                        <bpmn:userTask id="later" name="Parent approval" app:assignee="${parentApprover}"/>
                        <bpmn:sequenceFlow id="finish" sourceRef="later" targetRef="end"/>
                        </bpmn:process>
                        """);
        save(parent, parentXml);
        var publishedParent = definitions.publish(parent.definition().id(), "test");
        var nextDraft = definitions.createDraft(child.definition().id(), "test");
        definitions.saveDraft(child.definition().id(), new SaveDraftRequest(
                childXml.replace("${approver}", "new-default"), nextDraft.lockVersion()));
        definitions.publish(child.definition().id(), "test");

        assertThat(definitions.caseVersion(publishedParent.flowableProcessDefinitionId(), child.definition().id(), 1)
                .bpmnXml()).isEqualTo(childXml);
        assertThatThrownBy(() -> definitions.caseVersion(publishedParent.flowableProcessDefinitionId(), child.definition().id(), 2))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getCode()).isEqualTo("WORKFLOW_VERSION_NOT_FOUND"));

        String actor = CaseParticipantEventsTest.BOB;
        var started = executions.start(new StartProcessRequest("assignmentGuardParent", 1, "PINNED-ASSIGNMENT",
                Map.of("senderEntraId", actor, "outputSeed", actor)));
        var earlier = taskService.createTaskQuery().processInstanceId(started.processInstanceId()).singleResult();
        rejectsAssignmentChange(earlier, "operator", "senderEntraId");
        rejectsAssignmentChange(earlier, "operator", "outputSeed");
        rejectsAssignmentChange(earlier, "operator", "overrideApprover");
        taskCommands.complete(earlier.getId(), Map.of("notes", "clear"), "operator", null, null, "");

        var approval = taskService.createTaskQuery().processInstanceId(childProcess(started.processInstanceId()).getId()).singleResult();
        assertThat(approval.getAssignee()).isEqualTo(actor);
        rejectsAssignmentChange(approval, actor, "childOutput");
        rejectsAssignmentChange(approval, actor, "parentApprover");
        taskCommands.complete(approval.getId(), Map.of("approved", true), actor, null, null, "");
        Task later = taskService.createTaskQuery().processInstanceId(started.processInstanceId()).singleResult();
        assertThat(later.getAssignee()).isEqualTo(actor);
        taskService.complete(later.getId());
    }

    private void rejectsAssignmentChange(Task task, String actor, String variable) {
        assertThatThrownBy(() -> taskCommands.complete(task.getId(), Map.of(variable, "different"), actor, null, null, ""))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getStatus().value()).isEqualTo(400);
                    assertThat(error.getCode()).isEqualTo("ASSIGNEE_VARIABLE_PROTECTED");
                });
    }

    private static String xmlQuotes(String json) {
        return json.strip().replace("\"", "&quot;");
    }

    @Test
    void perCallOverridesChangeGeneralTasksAndEventsWithoutChangingThePinnedTemplate() {
        WorkflowDetailResponse child = create("Reusable work", "overrideChild", WorkflowType.REUSABLE);
        String childXml = BpmnFixtures.reusableUserTask("overrideChild", "Default work")
                .replace("name=\"Default work\"", "name=\"Default work\" app:userTaskAction=\"COMPLETE\" app:assignee=\"${worker}\"");
        save(child, childXml);
        definitions.publish(child.definition().id(), "test");
        var parent = create("Override caller", "overrideParent", WorkflowType.MAIN);
        String overrides = """
                [{"elementId":"approvalTask","property":"name","value":"${stepName}"},
                 {"elementId":"approvalTask","property":"assignee","value":"${person}"},
                 {"elementId":"end","property":"name","value":"Credit work completed"},
                 {"elementId":"start","property":"name","value":"Credit work started"}]
                """;
        save(parent, BpmnFixtures.parent("overrideParent", "reuse", child.definition().id(), 1)
                .replace("<bpmn:callActivity ", "<bpmn:callActivity app:elementOverrides=\"" + overrides.replace("\"", "&quot;") + "\" "));
        definitions.publish(parent.definition().id(), "test");
        var first = executions.start(new StartProcessRequest("overrideParent", 1, "OVERRIDE-1",
                Map.of("requestId", "1", "stepName", "Credit processing", "person", "credit-user")));
        String firstChild = childProcess(first.processInstanceId()).getId();
        Task task = taskService.createTaskQuery().processInstanceId(firstChild).singleResult();
        assertThat(task.getName()).isEqualTo("Credit processing");
        assertThat(task.getAssignee()).isEqualTo("credit-user");
        runtimeService.setVariable(first.processInstanceId(), "stepName", "Changed parent value");
        assertThat(executions.diagram(firstChild).bpmnXml()).contains("Credit processing", "Credit work completed");
        taskService.complete(task.getId(), Map.of("approved", true, "approvalComment", "done"));
        assertThat(executions.diagram(firstChild).bpmnXml()).contains("Credit processing");
        assertThat(executionHistory.timeline(firstChild, false, 0, 100).items())
                .anyMatch(event -> event.summary().equals("Credit work completed completed"));

        var second = executions.start(new StartProcessRequest("overrideParent", 1, "OVERRIDE-2",
                Map.of("requestId", "2", "stepName", "Margin processing", "person", "margin-user")));
        Task other = taskService.createTaskQuery().processInstanceId(childProcess(second.processInstanceId()).getId()).singleResult();
        assertThat(other.getName()).isEqualTo("Margin processing");
        assertThat(other.getAssignee()).isEqualTo("margin-user");
        taskService.complete(other.getId(), Map.of("approved", true, "approvalComment", "done"));
        assertThat(definitions.versionResponse(child.definition().id(), 1).bpmnXml()).isEqualTo(childXml);
    }

    @Test
    void executesNativeCallActivityWithMappingsReuseAndPinnedVersions() {
        WorkflowDetailResponse child = create("Manager Approval", "managerApproval", WorkflowType.REUSABLE);
        save(child, BpmnFixtures.reusableUserTask("managerApproval", "Manager Approval v1"));
        WorkflowVersionResponse childV1 = definitions.publish(child.definition().id(), "test");

        WorkflowDetailResponse onboarding = create("Customer Onboarding", "customerOnboarding", WorkflowType.MAIN);
        save(onboarding, BpmnFixtures.parent("customerOnboarding", "managerApprovalCall",
                child.definition().id(), 1));
        WorkflowVersionResponse onboardingV1 = definitions.publish(onboarding.definition().id(), "test");

        WorkflowDetailResponse maintenance = create("Account Maintenance", "accountMaintenance", WorkflowType.MAIN);
        save(maintenance, BpmnFixtures.parent("accountMaintenance", "sharedApprovalCall",
                child.definition().id(), 1));
        definitions.publish(maintenance.definition().id(), "test");

        ProcessInstanceResponse firstParent = executions.start(new StartProcessRequest(
                "customerOnboarding", 1, "CASE-10001", Map.of("requestId", "REQ-1")));
        Task childTask = taskService.createTaskQuery().singleResult();
        assertThat(childTask).isNotNull();
        HistoricProcessInstance firstChild = childProcess(firstParent.processInstanceId());
        assertThat(firstChild.getProcessDefinitionId()).isEqualTo(childV1.flowableProcessDefinitionId());
        assertThat(executions.get(firstParent.processInstanceId()).status()).isEqualTo("WAITING");
        taskService.complete(childTask.getId(), Map.of("approved", true, "approvalComment", "Approved v1"));
        ProcessInstanceResponse completed = executions.get(firstParent.processInstanceId());
        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(completed.variables()).containsEntry("approved", true).containsEntry("comment", "Approved v1");

        ProcessInstanceResponse reusedParent = executions.start(new StartProcessRequest(
                "accountMaintenance", null, "CASE-20001", Map.of("requestId", "REQ-2")));
        assertThat(childProcess(reusedParent.processInstanceId()).getProcessDefinitionId())
                .isEqualTo(childV1.flowableProcessDefinitionId());
        taskService.complete(taskService.createTaskQuery().processInstanceBusinessKey("CASE-20001").singleResult().getId(),
                Map.of("approved", false, "approvalComment", "Rejected"));

        WorkflowVersionResponse childDraftV2 = definitions.createDraft(child.definition().id(), "test");
        definitions.saveDraft(child.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTask("managerApproval", "Manager Approval v2"), childDraftV2.lockVersion()));
        WorkflowVersionResponse childV2 = definitions.publish(child.definition().id(), "test");
        DependencyPublicationTestSupport.drain(dependencyWorker, jdbc);

        ProcessInstanceResponse pinnedParent = executions.start(new StartProcessRequest(
                "customerOnboarding", 1, "CASE-10002", Map.of("requestId", "REQ-3")));
        assertThat(childProcess(pinnedParent.processInstanceId()).getProcessDefinitionId())
                .isEqualTo(childV1.flowableProcessDefinitionId());
        taskService.complete(taskService.createTaskQuery().processInstanceBusinessKey("CASE-10002").singleResult().getId(),
                Map.of("approved", true, "approvalComment", "Still v1"));

        WorkflowVersionResponse onboardingDraftV2 = definitions.createDraft(onboarding.definition().id(), "test");
        definitions.saveDraft(onboarding.definition().id(), new SaveDraftRequest(
                BpmnFixtures.parent("customerOnboarding", "managerApprovalCall", child.definition().id(), 2),
                onboardingDraftV2.lockVersion()));
        assertThatThrownBy(() -> definitions.publish(onboarding.definition().id(), "test"))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getCode())
                .isEqualTo("DEPENDENCY_REVIEW_CHANGED");
        var pendingReview = dependencyReview.open(onboarding.definition().id());
        assertThat(pendingReview.updates()).hasSize(1);
        var reviewed = dependencyReview.review(onboarding.definition().id(),
                new WorkflowDependencyReview.ReviewRequest(
                        pendingReview.draft().bpmnXml(), pendingReview.draft().lockVersion(), pendingReview.revision(), true), "test");
        assertThat(reviewed.updates()).isEmpty();
        WorkflowVersionResponse onboardingV2 = definitions.publish(onboarding.definition().id(), "test",
                new WorkflowDependencyReview.PublishRequest(
                        reviewed.draft().lockVersion(), reviewed.revision()));
        ProcessInstanceResponse upgradedParent = executions.start(new StartProcessRequest(
                "customerOnboarding", null, "CASE-10003", Map.of("requestId", "REQ-4")));
        assertThat(upgradedParent.workflowVersion()).isEqualTo(2);
        assertThat(childProcess(upgradedParent.processInstanceId()).getProcessDefinitionId())
                .isEqualTo(childV2.flowableProcessDefinitionId());
        assertThat(onboardingV1.flowableProcessDefinitionId()).isNotEqualTo(onboardingV2.flowableProcessDefinitionId());
    }

    @Test
    void rejectsDirectAndIndirectReusableWorkflowCycles() {
        WorkflowDetailResponse b = reusable("Cycle B", "cycleB");
        WorkflowDetailResponse a = reusable("Cycle A", "cycleA");
        publishReference(a, b, "aCallsB");
        WorkflowVersionResponse bV2 = definitions.createDraft(b.definition().id(), "test");
        definitions.saveDraft(b.definition().id(), new SaveDraftRequest(
                BpmnFixtures.parent("cycleB", "bCallsA", a.definition().id(), 1), bV2.lockVersion()));
        assertCycle(b.definition().id());

        WorkflowDetailResponse y = reusable("Cycle Y", "cycleY");
        WorkflowDetailResponse x = reusable("Cycle X", "cycleX");
        publishReference(x, y, "xCallsY");
        WorkflowDetailResponse z = reusable("Cycle Z", "cycleZ");
        WorkflowVersionResponse zDraft = definitions.createDraft(z.definition().id(), "test");
        definitions.saveDraft(z.definition().id(), new SaveDraftRequest(
                BpmnFixtures.parent("cycleZ", "zCallsX", x.definition().id(), 1), zDraft.lockVersion()));
        var review = dependencyReview.open(z.definition().id());
        dependencyReview.review(z.definition().id(), new com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDependencyReview.ReviewRequest(
                review.draft().bpmnXml(), review.draft().lockVersion(), review.revision(), false), "test");
        definitions.publish(z.definition().id(), "test");
        WorkflowVersionResponse yV2 = definitions.createDraft(y.definition().id(), "test");
        definitions.saveDraft(y.definition().id(), new SaveDraftRequest(
                BpmnFixtures.parent("cycleY", "yCallsZ", z.definition().id(), 2), yV2.lockVersion()));
        assertCycle(y.definition().id());
    }

    private WorkflowDetailResponse reusable(String name, String key) {
        WorkflowDetailResponse workflow = create(name, key, WorkflowType.REUSABLE);
        save(workflow, BpmnFixtures.reusableUserTask(key, name + " base"));
        definitions.publish(workflow.definition().id(), "test");
        return workflow;
    }

    private void publishReference(WorkflowDetailResponse parent, WorkflowDetailResponse child, String callId) {
        WorkflowVersionResponse draft = definitions.createDraft(parent.definition().id(), "test");
        definitions.saveDraft(parent.definition().id(), new SaveDraftRequest(
                BpmnFixtures.parent(parent.definition().key(), callId, child.definition().id(), 1),
                draft.lockVersion()));
        definitions.publish(parent.definition().id(), "test");
    }

    private void assertCycle(java.util.UUID id) {
        assertThatThrownBy(() -> definitions.publish(id, "test"))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getCode())
                .isEqualTo("WORKFLOW_VALIDATION_FAILED");
        assertThat(definitions.validate(id).issues()).anyMatch(issue -> issue.code().equals("REUSABLE_WORKFLOW_CYCLE"));
    }

    private WorkflowDetailResponse create(String name, String key, WorkflowType type) {
        return definitions.create(new CreateWorkflowRequest(name, key, type, null), "test");
    }

    private void save(WorkflowDetailResponse workflow, String xml) {
        definitions.saveDraft(workflow.definition().id(), new SaveDraftRequest(xml, workflow.draft().lockVersion()));
    }

    private HistoricProcessInstance childProcess(String parentId) {
        List<HistoricActivityInstance> activities = historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(parentId).list();
        String childId = activities.stream().map(HistoricActivityInstance::getCalledProcessInstanceId)
                .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
        return historyService.createHistoricProcessInstanceQuery().processInstanceId(childId).singleResult();
    }
}
