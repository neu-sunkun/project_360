package com.uobkh.workflowplatform.decisiondefinition.api;

import java.util.Map;

public record DecisionEvaluationResponse(String decisionKey, int decisionVersion, Map<String, Object> outputs) { }
