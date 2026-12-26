package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.decisiondefinition.api.CreateDecisionRequest;
import com.uobkh.workflowplatform.decisiondefinition.api.SaveDecisionDraftRequest;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.api.CreateWorkflowRequest;
import com.uobkh.workflowplatform.workflowdefinition.api.SaveDraftRequest;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class DefinitionDeletionAcceptanceTest {

    @Autowired
    private WorkflowDefinitionService workflows;

    @Autowired
    private DecisionDefinitionService decisions;

    @Test
    void deletesDraftOnlyWorkflowAndDecisionDefinitions() {
        var workflow = workflows.create(new CreateWorkflowRequest(
                "Delete Draft Workflow", "deleteDraftWorkflow", WorkflowType.MAIN, null), "test");
        workflows.delete(workflow.definition().id());
        assertThatThrownBy(() -> workflows.get(workflow.definition().id()))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getCode())
                .isEqualTo("WORKFLOW_NOT_FOUND");

        var decision = decisions.create(new CreateDecisionRequest(
                "Delete Draft Decision", "deleteDraftDecision", null), "test");
        decisions.delete(decision.definition().id());
        assertThatThrownBy(() -> decisions.get(decision.definition().id()))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getCode())
                .isEqualTo("DECISION_NOT_FOUND");
    }

    @Test
    void protectsPublishedDefinitionsFromDeletion() {
        var workflow = workflows.create(new CreateWorkflowRequest(
                "Protected Workflow", "protectedWorkflow", WorkflowType.REUSABLE, null), "test");
        workflows.saveDraft(workflow.definition().id(), new SaveDraftRequest(
                BpmnFixtures.reusableUserTask("protectedWorkflow", "Approval"), workflow.draft().lockVersion()));
        workflows.publish(workflow.definition().id(), "test");
        assertThatThrownBy(() -> workflows.delete(workflow.definition().id()))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getCode())
                .isEqualTo("PUBLISHED_WORKFLOW_DELETE_NOT_ALLOWED");

        var decision = decisions.create(new CreateDecisionRequest(
                "Protected Decision", "protectedDecision", null), "test");
        decisions.saveDraft(decision.definition().id(), new SaveDecisionDraftRequest(
                DmnFixtures.approvalRouting(), decision.draft().lockVersion()));
        decisions.publish(decision.definition().id(), "test");
        assertThatThrownBy(() -> decisions.delete(decision.definition().id()))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getCode())
                .isEqualTo("PUBLISHED_DECISION_DELETE_NOT_ALLOWED");
    }
}
