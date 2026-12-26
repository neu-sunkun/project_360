package com.uobkh.workflowplatform.executionhistory.api;

import java.time.Instant;
import java.util.UUID;

public record ExecutionIncidentResponse(
        UUID id,
        String rootProcessInstanceId,
        String processInstanceId,
        UUID workflowDefinitionId,
        String workflowKey,
        Integer workflowVersion,
        String businessKey,
        String activityId,
        String taskId,
        String jobId,
        String category,
        String severity,
        String errorCode,
        String safeMessage,
        String exceptionClass,
        String status,
        int attemptCount,
        Instant firstOccurredAt,
        Instant lastOccurredAt,
        String lastTraceId,
        Instant resolvedAt,
        String resolvedBy,
        String caseNumber,
        String activityName,
        String activityType
) {
}
