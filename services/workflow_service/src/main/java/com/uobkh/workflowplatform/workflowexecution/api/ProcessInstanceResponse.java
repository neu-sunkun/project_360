package com.uobkh.workflowplatform.workflowexecution.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ProcessInstanceResponse(
        String processInstanceId,
        String workflowDefinitionId,
        String workflowKey,
        int workflowVersion,
        String businessKey,
        String origin,
        String originReference,
        String status,
        List<CurrentActivityResponse> currentActivities,
        String parentProcessInstanceId,
        List<ChildProcessResponse> childProcesses,
        Map<String, Object> variables,
        Instant startedAt,
        Instant endedAt,
        String failureId,
        String failureMessage,
        String recoveryAction,
        String recoveryStatus,
        String engineStatus
) {
}
