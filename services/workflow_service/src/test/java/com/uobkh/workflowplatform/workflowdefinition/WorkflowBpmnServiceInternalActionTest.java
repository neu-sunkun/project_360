package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Internal activities: only known actions publish, and UPDATE_CASE_STATUS only with a status a workflow may set. */
class WorkflowBpmnServiceInternalActionTest {
    private final WorkflowBpmnService service = new WorkflowBpmnService(null, null, null);

    @Test
    void anUnknownActionFailsInsteadOfFallingThroughToTheDelegate() {
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn("app:action=\"SEND_FAX\"")))
                .hasMessageContaining("unsupported action SEND_FAX");
    }

    @Test
    void updateCaseStatusAcceptsReturnedAndRefusesSubmittedOrUnknownStatuses() {
        assertThat(service.prepareForDeployment(bpmn("app:action=\"UPDATE_CASE_STATUS\" app:caseStatus=\"RETURNED\""))
                .executableXml()).contains("flowable:delegateExpression=\"${internalActivityDelegate}\"");
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn("app:action=\"UPDATE_CASE_STATUS\" app:caseStatus=\"SUBMITTED\"")))
                .hasMessageContaining("cannot set: SUBMITTED");
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn("app:action=\"UPDATE_CASE_STATUS\" app:caseStatus=\"DONE\"")))
                .hasMessageContaining("cannot set: DONE");
    }

    @Test
    void anExternalTaskIsAsyncTriggerableAndNeedsATopic() {
        assertThat(service.prepareForDeployment(bpmn("app:action=\"EXTERNAL_TASK\" app:externalTopic=\"pif.send-order\" app:externalOutputVariables=\"result\""))
                .executableXml()).contains("${externalTaskDelegate}").contains("flowable:triggerable=\"true\"")
                .contains("flowable:async=\"true\"");
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn("app:action=\"EXTERNAL_TASK\"")))
                .hasMessageContaining("requires a topic");
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn(
                "app:action=\"EXTERNAL_TASK\" app:externalTopic=\"pif.send-order\" app:externalInputVariables=\"ok,not ok\" app:externalOutputVariables=\"result\"")))
                .hasMessageContaining("invalid input variable name");
    }

    private String bpmn(String attributes) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn"
                  xmlns:flowable="http://flowable.org/bpmn" targetNamespace="test">
                  <bpmn:process id="actionFlow" isExecutable="true">
                    <bpmn:startEvent id="start"><bpmn:outgoing>toStep</bpmn:outgoing></bpmn:startEvent>
                    <bpmn:serviceTask id="step" name="Step" app:activityType="INTERNAL" %s>
                      <bpmn:incoming>toStep</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing>
                    </bpmn:serviceTask>
                    <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
                    <bpmn:sequenceFlow id="toStep" sourceRef="start" targetRef="step" />
                    <bpmn:sequenceFlow id="toEnd" sourceRef="step" targetRef="end" />
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(attributes);
    }
}
