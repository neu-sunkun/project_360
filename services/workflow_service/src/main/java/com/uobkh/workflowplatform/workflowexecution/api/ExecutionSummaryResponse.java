package com.uobkh.workflowplatform.workflowexecution.api;

import java.time.Instant;

public record ExecutionSummaryResponse(
        String processInstanceId,
        String workflowDefinitionId,
        String workflowKey,
        String workflowName,
        int workflowVersion,
        String businessKey,
        String origin,
        String originReference,
        String status,
        String currentStep,
        Instant startedAt,
        Instant endedAt,
        Long durationMillis,
        long activeIncidentCount,
        String highestIncidentSeverity,
        String failureId,
        String failureMessage,
        String recoveryAction,
        String recoveryStatus
) {
}
