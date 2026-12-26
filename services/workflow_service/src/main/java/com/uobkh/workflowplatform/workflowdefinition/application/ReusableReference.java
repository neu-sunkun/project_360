package com.uobkh.workflowplatform.workflowdefinition.application;

import java.util.List;
import java.util.UUID;

public record ReusableReference(
        String callActivityElementId,
        UUID childWorkflowDefinitionId,
        int childWorkflowVersion,
        List<VariableMapping> inputMappings,
        List<VariableMapping> outputMappings
) {
}

