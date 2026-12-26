package com.uobkh.workflowplatform.workflowtask.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ClaimTaskRequest(@NotBlank @Size(max = 120) String assignee) {
}

