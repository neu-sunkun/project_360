package com.uobkh.workflowplatform.workflowexecution.api;

import java.util.List;

public record RuntimeDiagramResponse(
        String processInstanceId,
        String bpmnXml,
        List<String> completedActivityIds,
        List<String> activeActivityIds,
        List<ChildProcessResponse> childProcesses
) {
}

