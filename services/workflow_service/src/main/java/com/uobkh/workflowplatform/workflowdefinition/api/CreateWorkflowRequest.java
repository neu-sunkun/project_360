package com.uobkh.workflowplatform.workflowdefinition.api;

import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateWorkflowRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(min = 1, max = 120)
        @Pattern(regexp = "(?!(?i:"+com.uobkh.workflowplatform.executionhistory.ExecutionDefinitions.TEST_KEY_PREFIX+"))[A-Za-z][A-Za-z0-9_-]*", message = "must use a public workflow key, without the reserved authoring_test_ prefix")
        String key,
        @NotNull WorkflowType workflowType,
        @Size(max = 2000) String description
) {
}

