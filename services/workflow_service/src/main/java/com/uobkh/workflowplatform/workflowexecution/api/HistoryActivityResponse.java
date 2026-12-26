package com.uobkh.workflowplatform.workflowexecution.api;

import java.time.Instant;

public record HistoryActivityResponse(
        String activityId,
        String activityName,
        String activityType,
        String taskId,
        String assignee,
        String calledProcessInstanceId,
        Instant startedAt,
        Instant endedAt,
        Long durationMillis
) {
}

