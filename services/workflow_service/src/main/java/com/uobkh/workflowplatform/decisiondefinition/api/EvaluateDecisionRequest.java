package com.uobkh.workflowplatform.decisiondefinition.api;

import jakarta.validation.constraints.*;
import java.util.Map;

public record EvaluateDecisionRequest(@NotBlank String decisionKey, @Positive Integer decisionVersion,
        Map<String, Object> variables) {
    public EvaluateDecisionRequest { variables = variables == null ? Map.of() : Map.copyOf(variables); }
}
