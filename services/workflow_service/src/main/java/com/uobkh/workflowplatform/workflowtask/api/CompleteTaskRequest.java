package com.uobkh.workflowplatform.workflowtask.api;

import java.util.Map;

public record CompleteTaskRequest(Map<String, Object> variables) {
    public CompleteTaskRequest {
        variables = variables == null ? Map.of() : Map.copyOf(variables);
    }
}

