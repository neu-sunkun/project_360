package com.uobkh.workflowplatform.decisiondefinition.api;

import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionStatus;
import java.time.Instant;
import java.util.UUID;

public record DecisionDefinitionResponse(UUID id, String key, String name, String description,
        DecisionStatus status, Integer latestDraftVersion, Integer latestPublishedVersion,
        Instant createdAt, Instant updatedAt, long lockVersion) { }
