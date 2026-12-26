package com.uobkh.workflowplatform.decisiondefinition.api;

import jakarta.validation.constraints.*;

public record CreateDecisionRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(min = 1, max = 120)
        @Pattern(regexp = "[A-Za-z][A-Za-z0-9_-]*", message = "must start with a letter and contain only letters, digits, _ or -") String key,
        @Size(max = 2000) String description) { }
