package com.uobkh.workflowplatform.workflowdefinition.api;

import java.util.UUID;

public record WorkflowCatalogItemResponse(
        UUID workflowDefinitionId,
        String workflowKey,
        String workflowName,
        int version
) {
}
