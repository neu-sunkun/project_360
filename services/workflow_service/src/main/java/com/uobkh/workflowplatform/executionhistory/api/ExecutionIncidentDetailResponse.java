package com.uobkh.workflowplatform.executionhistory.api;

import java.util.List;

public record ExecutionIncidentDetailResponse(
        ExecutionIncidentResponse incident,
        List<ExecutionIncidentEventResponse> events
) {
}
