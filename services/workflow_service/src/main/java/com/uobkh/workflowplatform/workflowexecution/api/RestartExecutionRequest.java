package com.uobkh.workflowplatform.workflowexecution.api;

import java.util.Map;

public record RestartExecutionRequest(Map<String, Object> variables, String caseId, String workflowKey,
                                      String businessKey, Boolean confirmLegacyTestApi) {
    public RestartExecutionRequest {
        variables = variables == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(variables));
        confirmLegacyTestApi = Boolean.TRUE.equals(confirmLegacyTestApi);
    }
}
