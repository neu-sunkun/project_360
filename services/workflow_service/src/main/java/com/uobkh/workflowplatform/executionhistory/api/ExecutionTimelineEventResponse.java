package com.uobkh.workflowplatform.executionhistory.api;

import java.time.Instant;
import java.util.Map;

public record ExecutionTimelineEventResponse(
        String id,
        String kind,
        String eventType,
        String processInstanceId,
        String workflowKey,
        Integer workflowVersion,
        String activityId,
        String taskId,
        String actor,
        String outcome,
        Instant occurredAt,
        String traceId,
        Instant completedAt,
        Long durationMillis,
        String summary,
        Map<String, Object> details
) {
}
