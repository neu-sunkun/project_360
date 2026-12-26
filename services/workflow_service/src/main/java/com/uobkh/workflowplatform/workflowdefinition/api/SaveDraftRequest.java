package com.uobkh.workflowplatform.workflowdefinition.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;

public record SaveDraftRequest(
        @NotBlank String bpmnXml,
        @PositiveOrZero long lockVersion
) {
}

