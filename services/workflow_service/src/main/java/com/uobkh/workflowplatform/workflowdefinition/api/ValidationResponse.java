package com.uobkh.workflowplatform.workflowdefinition.api;

import java.util.List;

public record ValidationResponse(boolean valid, List<ValidationIssueResponse> issues) {
}

