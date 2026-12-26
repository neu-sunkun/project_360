package com.uobkh.workflowplatform.decisiondefinition.api;

import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionVersionStatus;
import java.time.Instant;
import java.util.UUID;

public record DecisionVersionResponse(UUID id, UUID decisionDefinitionId, int version, String dmnXml,
        DecisionVersionStatus status, Instant createdAt, String createdBy, Instant publishedAt, String publishedBy,
        String flowableDeploymentId, String flowableDecisionId, String flowableDecisionKey, long lockVersion) { }
