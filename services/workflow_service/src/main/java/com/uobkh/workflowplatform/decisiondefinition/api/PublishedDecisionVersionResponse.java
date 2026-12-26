package com.uobkh.workflowplatform.decisiondefinition.api;

import java.util.UUID;

public record PublishedDecisionVersionResponse(UUID decisionDefinitionId, String decisionKey,
        String decisionName, int version) { }
