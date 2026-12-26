package com.uobkh.workflowplatform.workflowdefinition.api;

public record WorkflowDetailResponse(
        WorkflowDefinitionResponse definition,
        WorkflowVersionResponse draft
) {
}

