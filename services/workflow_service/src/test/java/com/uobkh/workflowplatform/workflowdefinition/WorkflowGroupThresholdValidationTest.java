package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.groupvoting.ApprovalGroups;
import com.uobkh.workflowplatform.workflowdefinition.application.*;
import com.uobkh.workflowplatform.workflowdefinition.domain.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkflowGroupThresholdValidationTest {
    final ApprovalGroups groups = mock(ApprovalGroups.class);
    final FlowableWorkflowAdapter flowable = mock(FlowableWorkflowAdapter.class);
    final WorkflowValidationService validation = new WorkflowValidationService(
            new WorkflowBpmnService(null, null, null), mock(ReusableDependencyValidator.class), flowable, groups);

    WorkflowValidationService.ValidationResult validate(int approvals, int rejections) {
        String xml = """
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
              xmlns:app="https://uobkh.example/workflow-platform/bpmn" targetNamespace="fixture">
              <process id="threshold_fixture" isExecutable="true">
                <startEvent id="start"/><userTask id="approve" name="Finance approval"
                  app:approvalMode="GROUP_VOTING" app:approvalGroupId="local-fixture"
                  app:approvalsRequired="%d" app:rejectionsRequired="%d"/>
                <endEvent id="end"/>
                <sequenceFlow id="one" sourceRef="start" targetRef="approve"/>
                <sequenceFlow id="two" sourceRef="approve" targetRef="end"/>
              </process>
            </definitions>
            """.formatted(approvals, rejections);
        UUID id = UUID.randomUUID();
        var definition = new WorkflowDefinitionEntity(id, "threshold_fixture", "Fixture", null,
                WorkflowType.MAIN, "fixture", Instant.now());
        var draft = new WorkflowVersionEntity(UUID.randomUUID(), id, 1, xml, "fixture", Instant.now());
        return validation.validate(definition, draft);
    }

    @Test void rejectsEitherThresholdAboveCurrentGroupMembership() {
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture", "Approvers", List.of("one", "two")));
        assertThat(validate(3, 1).issues()).anySatisfy(issue -> {
            assertThat(issue.code()).isEqualTo("GROUP_VOTING_THRESHOLD_MEMBERS");
            assertThat(issue.message()).contains("Approvals required", "2 members");
            assertThat(issue.elementId()).isEqualTo("approve");
        });
        assertThat(validate(1, 3).issues()).anySatisfy(issue -> assertThat(issue.message()).contains("Rejections required", "2 members"));
        verifyNoInteractions(flowable);
    }

    @Test void allowsBoundaryAndRechecksMembershipAtEachValidation() {
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture", "Approvers", List.of("one", "two")));
        assertThat(validate(2, 1).issues()).isEmpty();
        when(groups.require("local-fixture")).thenReturn(new ApprovalGroups.Group("local-fixture", "Approvers", List.of("one")));
        assertThat(validate(2, 1).issues()).anySatisfy(issue -> assertThat(issue.message()).contains("1 member"));
    }

    @Test void unavailableMembershipFailsClosedWithoutEngineValidation() {
        when(groups.require("local-fixture")).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "RBAC_UNAVAILABLE", "Approval group data unavailable"));
        assertThat(validate(1, 1).issues()).anySatisfy(issue -> assertThat(issue.code()).isEqualTo("RBAC_UNAVAILABLE"));
        verifyNoInteractions(flowable);
    }
}
