package com.uobkh.workflowplatform.decisiondefinition.api;

import java.util.List;

public record DecisionValidationResponse(boolean valid, List<String> issues) { }
