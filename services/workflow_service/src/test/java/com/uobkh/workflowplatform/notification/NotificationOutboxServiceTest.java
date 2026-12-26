package com.uobkh.workflowplatform.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.bpmn.model.FlowElement;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationOutboxServiceTest {
    @Test
    void appliesInvocationRecipientsTemplateAndDataWithoutMutatingTheElement() {
        var repository = mock(NotificationOutboxRepository.class);
        var execution = mock(DelegateExecution.class);
        var configuration = mock(FlowElement.class);
        when(configuration.getId()).thenReturn("notify");
        when(execution.getVariable(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.VARIABLE))
                .thenReturn(java.util.Map.of("notify", java.util.Map.of("notificationTo", "credit@example.test",
                        "notificationTemplateKey", "credit.reminder", "notificationTemplateVersion", "4",
                        "notificationDataMappings", "[{\"source\":\"${reference}\",\"target\":\"reference\"}]")));
        when(execution.getVariable("reference")).thenReturn("REF-7");
        when(execution.getProcessInstanceId()).thenReturn("child");
        new NotificationOutboxService(repository, new ObjectMapper().findAndRegisterModules(), "legacy", 1).enqueue(execution, configuration);
        var payload = ArgumentCaptor.forClass(String.class);
        verify(repository).add(org.mockito.ArgumentMatchers.any(), eq("notification.send.v1"), eq(1), eq("child"), payload.capture());
        assertThat(payload.getValue()).contains("credit@example.test", "credit.reminder", "\"version\":4", "REF-7");
        verify(configuration, org.mockito.Mockito.never()).setName(org.mockito.ArgumentMatchers.any());
    }
    @Test
    void createsSharedTemplateCommandWithMappedProcessValues() {
        NotificationOutboxRepository repository = mock(NotificationOutboxRepository.class);
        DelegateExecution execution = mock(DelegateExecution.class);
        FlowElement configuration = mock(FlowElement.class);
        when(execution.getVariable("approverEmail")).thenReturn("approver@example.test");
        when(execution.getVariable("caseNumber")).thenReturn("CA-202609-0000001");
        when(execution.getProcessInstanceId()).thenReturn("process-1");
        when(execution.getCurrentActivityId()).thenReturn("notify-1");
        when(execution.getProcessInstanceBusinessKey()).thenReturn("CA-202609-0000001");
        when(configuration.getAttributeValue("https://uobkh.example/workflow-platform/bpmn", "notificationTemplateKey"))
                .thenReturn("workflow.approval-reminder");
        when(configuration.getAttributeValue("https://uobkh.example/workflow-platform/bpmn", "notificationTemplateVersion"))
                .thenReturn("3");
        when(configuration.getAttributeValue("https://uobkh.example/workflow-platform/bpmn", "notificationTo"))
                .thenReturn("${approverEmail}");
        when(configuration.getAttributeValue("https://uobkh.example/workflow-platform/bpmn", "notificationDataMappings"))
                .thenReturn("[{\"source\":\"${caseNumber}\",\"target\":\"caseNumber\"}]");

        NotificationOutboxService service = new NotificationOutboxService(
                repository,
                new ObjectMapper().findAndRegisterModules(),
                "workflow.legacy-inline", 1);

        String notificationId = service.enqueue(execution, configuration);

        ArgumentCaptor<UUID> id = ArgumentCaptor.forClass(UUID.class);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(repository).add(id.capture(), eq("notification.send.v1"), eq(1),
                eq("process-1"), payload.capture());
        assertThat(notificationId).isEqualTo("workflow:" + id.getValue());
        assertThat(payload.getValue()).contains("workflow.approval-reminder", "CA-202609-0000001",
                "approver@example.test", "\"version\":3");
    }
}
