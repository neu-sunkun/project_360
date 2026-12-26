package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowBpmnServiceNotificationTest {
    private final WorkflowBpmnService service = new WorkflowBpmnService(null, null, null);

    @Test
    void preparesConfiguredNotificationActivityForThePlatformDelegate() {
        String executable = service.prepareForDeployment(bpmn(
                "app:notificationTo=\"${approverEmail}\" "
                        + "app:notificationTemplateKey=\"workflow.approval-reminder\" "
                        + "app:notificationTemplateVersion=\"3\" "
                        + "app:notificationDataMappings=\"[{&quot;source&quot;:&quot;${caseNumber}&quot;,&quot;target&quot;:&quot;caseNumber&quot;}]\""))
                .executableXml();

        assertThat(executable)
                .contains("flowable:delegateExpression=\"${internalActivityDelegate}\"")
                .contains("app:action=\"SEND_NOTIFICATION\"")
                .contains("app:notificationTo=\"${approverEmail}\"");
    }

    @Test
    void rejectsIncompleteNotificationActivity() {
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn(
                "app:notificationTo=\"approver@example.test\"")))
                .hasMessageContaining("requires a shared notification template");
    }

    private String bpmn(String notificationAttributes) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn"
                  xmlns:flowable="http://flowable.org/bpmn" targetNamespace="test">
                  <bpmn:process id="notificationFlow" isExecutable="true">
                    <bpmn:startEvent id="start"><bpmn:outgoing>toNotify</bpmn:outgoing></bpmn:startEvent>
                    <bpmn:serviceTask id="notify" name="Notify" app:activityType="INTERNAL"
                      app:action="SEND_NOTIFICATION" %s>
                      <bpmn:incoming>toNotify</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing>
                    </bpmn:serviceTask>
                    <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
                    <bpmn:sequenceFlow id="toNotify" sourceRef="start" targetRef="notify" />
                    <bpmn:sequenceFlow id="toEnd" sourceRef="notify" targetRef="end" />
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(notificationAttributes);
    }
}
