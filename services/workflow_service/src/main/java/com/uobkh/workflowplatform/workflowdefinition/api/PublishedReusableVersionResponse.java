package com.uobkh.workflowplatform.workflowdefinition.api;

import java.util.UUID;

public record PublishedReusableVersionResponse(
        UUID workflowDefinitionId,
        String workflowKey,
        String workflowName,
        int version,
        String flowableProcessDefinitionId
) {
}

