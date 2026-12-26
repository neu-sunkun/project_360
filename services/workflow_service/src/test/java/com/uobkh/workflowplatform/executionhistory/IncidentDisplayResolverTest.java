package com.uobkh.workflowplatform.executionhistory;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionEntity;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowVersionRepository;
import org.flowable.bpmn.model.BoundaryEvent;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.ExtensionAttribute;
import org.flowable.bpmn.model.TimerEventDefinition;
import org.flowable.bpmn.model.UserTask;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class IncidentDisplayResolverTest {
    private final HistoryService history = mock(HistoryService.class);
    private final RepositoryService repository = mock(RepositoryService.class);
    private final WorkflowVersionRepository versions = mock(WorkflowVersionRepository.class);
    private final IncidentDisplayResolver resolver = new IncidentDisplayResolver(history, repository, versions);

    @Test
    void derivesChildCaseFromExplicitRootOriginAndCachesOnlyForOneRead() {
        var query = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
        var root = mock(HistoricProcessInstance.class);
        when(history.createHistoricProcessInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(root);
        when(root.getReferenceType()).thenReturn("CASE");
        when(root.getBusinessKey()).thenReturn("EM-202610-0000008");
        var scope = resolver.scope();
        assertThat(scope.caseNumber("root", "child", null, null)).isEqualTo("EM-202610-0000008");
        assertThat(scope.caseNumber("root", "other-child", null, "other")).isEqualTo("EM-202610-0000008");
        verify(query, times(1)).singleResult();
        verify(query).processInstanceId("root");
        when(root.getReferenceType()).thenReturn("API");
        assertThat(resolver.scope().caseNumber("root", "child", null, "EM-202610-0000008")).isNull();
        assertThat(scope.caseNumber(null, null, "CASE", "EM-202610-0000009")).isEqualTo("EM-202610-0000009");
        assertThat(scope.caseNumber(null, null, "TEST", "EM-202610-0000009")).isNull();
    }

    @Test
    void readsExactPublishedEventAndExplainsUnnamedTimerWithItsAttachedTask() {
        UUID definitionId = UUID.randomUUID();
        var version = new WorkflowVersionEntity(UUID.randomUUID(), definitionId, 1, "", "test", Instant.now());
        version.publish("deployment-v1", "definition-v1", "test", Instant.now());
        when(versions.findByWorkflowDefinitionIdAndVersion(definitionId, 1)).thenReturn(Optional.of(version));
        BpmnModel model = new BpmnModel();
        var process = new org.flowable.bpmn.model.Process();
        process.setId("process"); model.addProcess(process);
        var task = new UserTask(); task.setId("approval"); task.setName("Manager approval"); process.addFlowElement(task);
        var timer = new BoundaryEvent(); timer.setId("Event_16mkspt"); timer.setAttachedToRef(task);
        timer.getEventDefinitions().add(new TimerEventDefinition()); process.addFlowElement(timer);
        when(repository.getBpmnModel("definition-v1")).thenReturn(model);
        var scope = resolver.scope();
        assertThat(scope.activity(definitionId, 1, timer.getId()).name()).isEqualTo("Timer event — Manager approval");
        assertThat(scope.activity(definitionId, 1, timer.getId()).type()).isEqualTo("Timer event");
        verify(versions, times(1)).findByWorkflowDefinitionIdAndVersion(definitionId, 1);
        verify(repository, times(1)).getBpmnModel("definition-v1");

        var action = new ExtensionAttribute(); action.setName("action"); action.setValue("SEND_REMINDER");
        action.setNamespace("https://uobkh.example/workflow-platform/bpmn"); timer.addAttribute(action);
        timer.setName("Reminder");
        assertThat(scope.activity(definitionId, 1, timer.getId()).name()).isEqualTo("Reminder — Manager approval");
        assertThat(scope.activity(definitionId, 1, timer.getId()).type()).isEqualTo("Reminder notification");
        assertThat(scope.activity(definitionId, 1, "missing").name()).isNull();
        when(versions.findByWorkflowDefinitionIdAndVersion(definitionId, 2)).thenReturn(Optional.empty());
        assertThat(scope.activity(definitionId, 2, timer.getId()).name()).isNull();
        verifyNoMoreInteractions(repository);
    }
}
