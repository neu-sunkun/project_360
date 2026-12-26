package com.uobkh.workflowplatform.workflowdefinition.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CopyWorkflowRequest(
        @NotBlank @Size(max = 200) String name
) {
}
