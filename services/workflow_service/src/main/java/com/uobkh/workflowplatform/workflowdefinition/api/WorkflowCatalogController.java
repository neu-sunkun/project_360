package com.uobkh.workflowplatform.workflowdefinition.api;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

@RestController
@RequestMapping("/api/v1/workflow-catalog")
public class WorkflowCatalogController {

    private final WorkflowDefinitionRepository definitions;

    public WorkflowCatalogController(WorkflowDefinitionRepository definitions) {
        this.definitions = definitions;
    }

    @GetMapping("/main")
    public List<WorkflowCatalogItemResponse> publishedMainWorkflows() {
        return definitions.findAllByWorkflowType(WorkflowType.MAIN).stream()
                .filter(definition -> definition.getLatestPublishedVersion() != null)
                .map(definition -> new WorkflowCatalogItemResponse(
                        definition.getId(), definition.getKey(), definition.getName(),
                        definition.getLatestPublishedVersion()))
                .sorted(Comparator.comparing(WorkflowCatalogItemResponse::workflowName))
                .toList();
    }
}
