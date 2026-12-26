package com.uobkh.workflowplatform.decisiondefinition.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;

public record SaveDecisionDraftRequest(@NotBlank String dmnXml, @PositiveOrZero long lockVersion) { }
