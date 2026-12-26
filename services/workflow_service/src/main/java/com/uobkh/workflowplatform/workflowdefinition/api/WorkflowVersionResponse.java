package com.uobkh.workflowplatform.workflowdefinition.api;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowVersionStatus;

import java.time.Instant;
import java.util.UUID;

public record WorkflowVersionResponse(
        UUID id,
        UUID workflowDefinitionId,
        int version,
        String bpmnXml,
        WorkflowVersionStatus status,
        Instant createdAt,
        String createdBy,
        Instant publishedAt,
        String publishedBy,
        String flowableDeploymentId,
        String flowableProcessDefinitionId,
        long lockVersion
) {
}

