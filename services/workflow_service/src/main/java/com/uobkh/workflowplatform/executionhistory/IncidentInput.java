package com.uobkh.workflowplatform.executionhistory;

public record IncidentInput(
        ExecutionContext context,
        String activityId,
        String taskId,
        String jobId,
        String category,
        String severity,
        String errorCode,
        String safeMessage,
        String exceptionClass,
        String actor,
        String traceId,
        String sourceEventKey
) {
}
