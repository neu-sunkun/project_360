package com.uobkh.workflowplatform.workflowexecution.api;

public record ChildProcessResponse(
        String callActivityId,
        String processInstanceId,
        String workflowKey,
        Integer workflowVersion,
        String status
) {
}

