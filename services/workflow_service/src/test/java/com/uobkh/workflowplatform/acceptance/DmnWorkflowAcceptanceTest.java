package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.decisiondefinition.api.*;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.api.*;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowexecution.api.StartProcessRequest;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DmnWorkflowAcceptanceTest {
    @Autowired DecisionDefinitionService decisions;
    @Autowired WorkflowDefinitionService workflows;
    @Autowired WorkflowExecutionService executions;
    @Autowired WorkflowTaskService workflowTasks;
    @Autowired TaskService taskService;

    @Test
    void createsPublishesEvaluatesAndInvokesVersionedDecisionFromBpmn() {
        DecisionDetailResponse decision = decisions.create(new CreateDecisionRequest(
                "Approval Routing", "approvalRouting", "Reusable approval routing rules"), "test");
        decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(
                DmnFixtures.approvalRouting(), decision.draft().lockVersion()));
        assertThat(decisions.validate(decision.definition().id()).valid()).isTrue();
        DecisionVersionResponse publishedDecision = decisions.publish(decision.definition().id(), "test");
        assertThat(publishedDecision.flowableDecisionKey()).isEqualTo("approvalRouting__v1");
        assertThat(decisions.evaluate(new EvaluateDecisionRequest("approvalRouting", 1,
                Map.of("amount", 15000, "riskLevel", "LOW", "customerType", "STANDARD"))).outputs())
                .containsEntry("approvalType", "MANAGER")
                .containsEntry("approverGroup", "MANAGERS");
        assertThat(decisions.evaluate(new EvaluateDecisionRequest("approvalRouting", 1,
                Map.of("amount", 5000, "riskLevel", "LOW", "customerType", "STANDARD"))).outputs())
                .containsEntry("approvalType", "NONE");
        assertThat(decisions.evaluate(new EvaluateDecisionRequest("approvalRouting", 1,
                Map.of("amount", 5000, "riskLevel", "HIGH", "customerType", "STANDARD"))).outputs())
                .containsEntry("approvalType", "COMPLIANCE");

        WorkflowDetailResponse approval = workflows.create(new CreateWorkflowRequest(
                "Manager Approval", "dmnManagerApproval", WorkflowType.REUSABLE, null), "test");
        workflows.saveDraft(approval.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTaskWithCandidateGroup("dmnManagerApproval", "Manager Approval"),
                approval.draft().lockVersion()));
        workflows.publish(approval.definition().id(), "test");

        WorkflowDetailResponse main = workflows.create(new CreateWorkflowRequest(
                "DMN Approval Process", "dmnApprovalProcess", WorkflowType.MAIN, null), "test");
        workflows.saveDraft(main.definition().id(), new SaveDraftRequest(
                DmnFixtures.approvalProcess("dmnApprovalProcess", decision.definition().id(), 1, approval.definition().id(), 1),
                main.draft().lockVersion()));
        workflows.publish(main.definition().id(), "test");

        var instance = executions.start(new StartProcessRequest("dmnApprovalProcess", 1, "DMN-CASE-1",
                Map.of("amount", 15000, "riskLevel", "LOW", "customerType", "STANDARD", "requestId", "REQ-DMN")));
        assertThat(executions.get(instance.processInstanceId()).variables()).containsEntry("approvalType", "MANAGER");
        var task = taskService.createTaskQuery().processInstanceBusinessKey("DMN-CASE-1").singleResult();
        assertThat(task).isNotNull();
        assertThat(task.getAssignee()).isNull();
        assertThat(taskService.createTaskQuery().taskCandidateGroup("MANAGERS").taskId(task.getId()).singleResult())
                .isNotNull();
        assertThat(workflowTasks.get(task.getId()).candidateGroups())
                .containsExactly("MANAGERS");
        taskService.complete(task.getId(), Map.of("approved", true));
        assertThat(executions.get(instance.processInstanceId()).status()).isEqualTo("COMPLETED");
    }
}
