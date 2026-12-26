package com.uobkh.workflowplatform.executionhistory;

import java.util.UUID;

public record ExecutionContext(
        String rootProcessInstanceId,
        String processInstanceId,
        UUID workflowDefinitionId,
        String workflowKey,
        int workflowVersion,
        String businessKey
) {
}
