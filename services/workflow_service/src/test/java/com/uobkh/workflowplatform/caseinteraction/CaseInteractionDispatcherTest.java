package com.uobkh.workflowplatform.caseinteraction;

import org.flowable.engine.*;
import org.flowable.engine.history.*;
import org.flowable.task.api.Task;
import org.flowable.bpmn.model.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class CaseInteractionDispatcherTest {
    TaskService tasks = mock(TaskService.class);
    HistoryService history = mock(HistoryService.class);
    org.flowable.task.api.TaskQuery taskQuery = mock(org.flowable.task.api.TaskQuery.class, RETURNS_SELF);
    HistoricProcessInstanceQuery childQuery = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
    HistoricProcessInstanceQuery rootQuery = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
    RepositoryService definitions = mock(RepositoryService.class);
    CaseInteractionOutbox outbox = mock(CaseInteractionOutbox.class);
    CaseNotificationRecipients recipients = mock(CaseNotificationRecipients.class);
    CaseNotificationPublisher publisher = mock(CaseNotificationPublisher.class);
    CaseInteractionDispatcher dispatcher = new CaseInteractionDispatcher(tasks,history,definitions,outbox,recipients,publisher);
    CaseInteractionOutbox.Message message = new CaseInteractionOutbox.Message(UUID.randomUUID(),"task",1,0);
    Task task = mock(Task.class);
    HistoricProcessInstance root = mock(HistoricProcessInstance.class);
    @BeforeEach void setup() {
        when(tasks.createTaskQuery()).thenReturn(taskQuery);
        when(history.createHistoricProcessInstanceQuery()).thenReturn(childQuery,rootQuery);
        when(tasks.createTaskQuery().taskId("task").active().singleResult()).thenReturn(task);
        when(task.getId()).thenReturn("task"); when(task.getProcessInstanceId()).thenReturn("child");
        when(task.getProcessDefinitionId()).thenReturn("definition"); when(task.getTaskDefinitionKey()).thenReturn("approval");
        when(task.getAssignee()).thenReturn("assigned"); when(task.getName()).thenReturn("Manager approval");
        var child=mock(HistoricProcessInstance.class); when(child.getSuperProcessInstanceId()).thenReturn("root");
        when(history.createHistoricProcessInstanceQuery().processInstanceId("child").singleResult()).thenReturn(child);
        when(history.createHistoricProcessInstanceQuery().processInstanceId("root").singleResult()).thenReturn(root);
        when(root.getReferenceType()).thenReturn("CASE"); when(root.getReferenceId()).thenReturn("123");
        when(root.getBusinessKey()).thenReturn("CASE-123");
        when(tasks.getIdentityLinksForTask("task")).thenReturn(List.of());
        when(recipients.resolve("assigned",List.of())).thenReturn(List.of(new CaseNotificationRecipients.Recipient("keycloak","alice",null)));
        BpmnModel model=new BpmnModel(); var process=new org.flowable.bpmn.model.Process(); process.setId("main");
        var element=new UserTask(); element.setId("approval"); process.addFlowElement(element); model.addProcess(process);
        when(definitions.getBpmnModel("definition")).thenReturn(model);
    }
    @Test void reusableChildRoutesToItsOwningCase() throws Exception {
        dispatcher.dispatch(message);
        var capture=org.mockito.ArgumentCaptor.forClass(CaseNotificationPublisher.Publication.class);
        verify(publisher).publish(capture.capture());
        assertThat(capture.getValue().caseId()).isEqualTo("123");
        assertThat(capture.getValue().completionAction()).isEqualTo("APPROVAL");
        verify(outbox).settle(message,true);
    }
    @Test void missingCompletedOrSupersededTasksCannotNotify() {
        when(outbox.superseded(message)).thenReturn(true);
        dispatcher.dispatch(message); verifyNoInteractions(publisher); verify(outbox).settle(message,false);
    }
    @Test void designerTestExecutionsCannotCreateCaseAlerts() {
        when(root.getReferenceType()).thenReturn("TEST");
        dispatcher.dispatch(message); verifyNoInteractions(publisher); verify(outbox).settle(message,false);
    }
    @Test void outagesRetainTheEventForRetryWithOnlyASafeCode() throws Exception {
        doThrow(new IllegalStateException("secret must not be stored")).when(publisher).publish(any());
        dispatcher.dispatch(message);
        verify(outbox).retry(message,"CASE_NOTIFICATION_DELIVERY_UNAVAILABLE");
        verify(outbox,never()).settle(any(),anyBoolean());
    }
    @Test void completionDuringDirectoryExpansionSkipsTheAlert() {
        when(tasks.createTaskQuery().taskId("task").active().singleResult()).thenReturn(task,null);
        dispatcher.dispatch(message); verifyNoInteractions(publisher); verify(outbox).settle(message,false);
    }
    @Test void backfillDoesNotFloodTheInboxQueueWithDesignerExecutions() {
        when(publisher.configured()).thenReturn(true);
        when(taskQuery.listPage(0,100)).thenReturn(List.of(task));
        when(root.getReferenceType()).thenReturn("TEST");
        dispatcher.tick();
        verify(outbox,never()).capture(anyString());
    }
}
