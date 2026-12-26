package com.uobkh.workflowplatform.workflowexecution.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.Map;

public record StartProcessRequest(
        @NotBlank @Size(max = 120) String workflowKey,
        @Positive Integer workflowVersion,
        @Size(max = 255) String businessKey,
        Map<String, Object> variables,
        ExecutionOrigin origin,
        @Size(max = 255) String originReference
) {
    public StartProcessRequest {
        variables = variables == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(variables));
        origin = origin == null ? ExecutionOrigin.API : origin;
        originReference = originReference == null || originReference.isBlank() ? null : originReference.trim();
    }

    public StartProcessRequest(String workflowKey, Integer workflowVersion, String businessKey,
                               Map<String, Object> variables) {
        this(workflowKey, workflowVersion, businessKey, variables, ExecutionOrigin.API, null);
    }
}

