package com.uobkh.workflowplatform.workflowdefinition;

import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowBpmnServiceReminderTest {
    private final WorkflowBpmnService service = new WorkflowBpmnService(null, null, null);

    @Test
    void rejectsTestingWhenBackendIsDisabledAndInvalidSecondsWhenEnabled() {
        String settings = "app:reminderTesting=\"true\" app:reminderDelaySeconds=\"10\" app:notificationTo=\"a@example.test\" app:notificationTemplateKey=\"reminder\" app:notificationTemplateVersion=\"1\"";
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn(settings))).hasMessageContaining("disabled");
        org.springframework.test.util.ReflectionTestUtils.setField(service, "testSecondsEnabled", true);
        assertThat(service.prepareForDeployment(bpmn(settings)).executableXml()).contains("businessCalendarReminder.resolve");
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn(settings.replace("=\"10\"", "=\"0\"")))).hasMessageContaining("seconds");
    }

    @Test
    void convertsReminderMetadataToNativeNonInterruptingTimerAndListeners() {
        String executable = service.prepareForDeployment(bpmn("""
                app:reminderCalendarId="7" app:reminderCalendarCode="CAL-000007"
                app:reminderBusinessDays="3" app:reminderLocalTime="09:00"
                app:notificationTo="${approverEmail}"
                app:notificationTemplateKey="workflow.approval-reminder"
                app:notificationTemplateVersion="3"
                """)).executableXml();

        assertThat(executable)
                .contains("cancelActivity=\"false\"")
                .contains("${businessCalendarReminder.resolve(execution, 'reminder')}")
                .contains("delegateExpression=\"${reminderNotificationListener}\"")
                .contains("delegateExpression=\"${reminderCancellationListener}\"")
                .contains("app:reminderBoundaryIds=\"reminder\"");
    }

    @Test
    void rejectsReminderWithoutPublishedCalendarSelection() {
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn("""
                app:reminderBusinessDays="3" app:reminderLocalTime="09:00"
                app:notificationTo="approver@example.test"
                app:notificationTemplateKey="workflow.approval-reminder" app:notificationTemplateVersion="3"
                """)))
                .hasMessageContaining("requires a published Business Calendar");
    }

    @Test
    void rejectsUnboundedCountsAndCombinedHorizons() {
        String settings = "app:reminderCalendarId=\"7\" app:reminderBusinessDays=\"3\" app:reminderLocalTime=\"09:00\" app:notificationTo=\"a@example.test\" app:notificationTemplateKey=\"reminder\" app:notificationTemplateVersion=\"1\" app:reminderEndAction=\"REJECT\" ";
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn(settings + "app:reminderMaxCount=\"101\" app:reminderRepeatDays=\"1\"")))
                .hasMessageContaining("count");
        assertThatThrownBy(() -> service.prepareForDeployment(bpmn(settings + "app:reminderMaxCount=\"2\" app:reminderRepeatDays=\"6000\"")))
                .hasMessageContaining("horizon");
    }

    private String bpmn(String reminderAttributes) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:app="https://uobkh.example/workflow-platform/bpmn"
                  xmlns:flowable="http://flowable.org/bpmn" targetNamespace="test">
                  <bpmn:process id="reminderFlow" isExecutable="true">
                    <bpmn:startEvent id="start"><bpmn:outgoing>toTask</bpmn:outgoing></bpmn:startEvent>
                    <bpmn:userTask id="approval" name="Manager approval">
                      <bpmn:incoming>toTask</bpmn:incoming><bpmn:outgoing>toEnd</bpmn:outgoing>
                    </bpmn:userTask>
                    <bpmn:boundaryEvent id="reminder" name="Reminder" attachedToRef="approval"
                      cancelActivity="false" app:activityType="REMINDER" app:action="SEND_REMINDER" %s>
                      <bpmn:outgoing>reminderDone</bpmn:outgoing>
                      <bpmn:timerEventDefinition />
                    </bpmn:boundaryEvent>
                    <bpmn:endEvent id="end"><bpmn:incoming>toEnd</bpmn:incoming></bpmn:endEvent>
                    <bpmn:endEvent id="reminderEnd"><bpmn:incoming>reminderDone</bpmn:incoming></bpmn:endEvent>
                    <bpmn:sequenceFlow id="toTask" sourceRef="start" targetRef="approval" />
                    <bpmn:sequenceFlow id="toEnd" sourceRef="approval" targetRef="end" />
                    <bpmn:sequenceFlow id="reminderDone" sourceRef="reminder" targetRef="reminderEnd" />
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(reminderAttributes);
    }
}
