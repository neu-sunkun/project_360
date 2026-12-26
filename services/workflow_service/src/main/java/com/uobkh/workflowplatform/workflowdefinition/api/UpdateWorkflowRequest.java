package com.uobkh.workflowplatform.workflowdefinition.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateWorkflowRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 2000) String description
) {
}

