package com.uobkh.workflowplatform.executionhistory.api;

import java.time.Instant;
import java.util.Map;

public record ExecutionIncidentEventResponse(
        long id,
        String action,
        int attempt,
        String actor,
        Instant occurredAt,
        String traceId,
        String summary,
        Map<String, Object> details
) {
}
