package com.uobkh.workflowplatform.executionhistory;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowDefinitionEntity;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.runtime.ProcessInstance;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ExecutionContextResolver {

    private final HistoryService historyService;
    private final RuntimeService runtimeService;
    private final ExecutionDefinitions executionDefinitions;
    private final WorkflowDefinitionRepository definitionRepository;

    public ExecutionContextResolver(HistoryService historyService,
                                    RuntimeService runtimeService,
                                    ExecutionDefinitions executionDefinitions,
                                    WorkflowDefinitionRepository definitionRepository) {
        this.historyService = historyService;
        this.runtimeService = runtimeService;
        this.executionDefinitions = executionDefinitions;
        this.definitionRepository = definitionRepository;
    }

    public ExecutionContext resolve(String processInstanceId) {
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId).singleResult();
        if (historic != null) {
            return fromProcessDefinition(rootId(historic), historic.getId(), historic.getProcessDefinitionId(),
                    historic.getBusinessKey());
        }
        ProcessInstance active = runtimeService.createProcessInstanceQuery()
                .processInstanceId(processInstanceId).singleResult();
        if (active == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROCESS_INSTANCE_NOT_FOUND",
                    "Process instance " + processInstanceId + " was not found");
        }
        return fromProcessDefinition(processInstanceId, processInstanceId, active.getProcessDefinitionId(),
                active.getBusinessKey());
    }

    public ExecutionContext fromProcessDefinition(String rootProcessInstanceId, String processInstanceId,
                                                   String processDefinitionId, String businessKey) {
        var version = executionDefinitions.require(processDefinitionId);
        WorkflowDefinitionEntity definition = definitionRepository.findById(version.definitionId())
                .orElseThrow();
        return new ExecutionContext(rootProcessInstanceId, processInstanceId, definition.getId(),
                definition.getKey(), version.version(), businessKey);
    }

    private String rootId(HistoricProcessInstance process) {
        HistoricProcessInstance current = process;
        while (current.getSuperProcessInstanceId() != null) {
            HistoricProcessInstance parent = historyService.createHistoricProcessInstanceQuery()
                    .processInstanceId(current.getSuperProcessInstanceId()).singleResult();
            if (parent == null) {
                return current.getSuperProcessInstanceId();
            }
            current = parent;
        }
        return current.getId();
    }
}
