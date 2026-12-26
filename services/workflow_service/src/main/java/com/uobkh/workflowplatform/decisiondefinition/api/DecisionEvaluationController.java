package com.uobkh.workflowplatform.decisiondefinition.api;

import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/decision-evaluations")
public class DecisionEvaluationController {
    private final DecisionDefinitionService service;
    public DecisionEvaluationController(DecisionDefinitionService service) { this.service = service; }
    @PostMapping public DecisionEvaluationResponse evaluate(@Valid @RequestBody EvaluateDecisionRequest request) { return service.evaluate(request); }
}
