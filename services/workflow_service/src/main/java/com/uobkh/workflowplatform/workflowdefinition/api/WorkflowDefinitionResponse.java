package com.uobkh.workflowplatform.workflowdefinition.api;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowStatus;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;

import java.time.Instant;
import java.util.UUID;

public record WorkflowDefinitionResponse(
        UUID id,
        String key,
        String name,
        String description,
        WorkflowType workflowType,
        WorkflowStatus status,
        Integer latestDraftVersion,
        Integer latestPublishedVersion,
        Instant createdAt,
        Instant updatedAt,
        long lockVersion,
        boolean needsReview
) {
}

