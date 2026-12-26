package com.uobkh.workflowplatform.decisiondefinition.api;

import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditType;
import com.uobkh.workflowplatform.definitionaudit.api.DefinitionAuditPageResponse;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.decisiondefinition.application.DecisionDefinitionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/decision-definitions")
public class DecisionDefinitionController {
    @org.springframework.beans.factory.annotation.Autowired
    private com.uobkh.workflowplatform.authoring.LegacyDraftAdapter personal;
    private final DecisionDefinitionService service;
    private final DefinitionAuditService auditService;
    public DecisionDefinitionController(DecisionDefinitionService service, DefinitionAuditService auditService) {
        this.service = service; this.auditService = auditService;
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public DecisionDetailResponse create(@Valid @RequestBody CreateDecisionRequest request,
            @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) { return service.create(request, personal.decisionEditor()); }
    @GetMapping public List<DecisionDefinitionResponse> list() { return service.list(); }
    @GetMapping("/published-versions") public List<PublishedDecisionVersionResponse> publishedVersions() { return service.publishedVersions(); }
    @GetMapping("/{id}") public DecisionDetailResponse get(@PathVariable UUID id) {
        personal.decisionReader();
        return service.get(id);
    }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id,
            @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) { service.delete(id, personal.decisionEditor()); }
    @PostMapping("/{id}/drafts") public DecisionVersionResponse createDraft(@PathVariable UUID id,
            @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) { return personal.openDecision(id); }
    @PutMapping("/{id}/draft") public DecisionVersionResponse save(@PathVariable UUID id,
            @Valid @RequestBody SaveDecisionDraftRequest request,
            @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        return personal.saveDecision(id, request);
    }
    @PostMapping("/{id}/validate") public DecisionValidationResponse validate(@PathVariable UUID id) { return personal.validateDecision(id); }
    @PostMapping("/{id}/publish") public DecisionVersionResponse publish(@PathVariable UUID id,
            @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) { throw personal.decisionPublicationSelectionRequired(); }
    @GetMapping("/{id}/versions") public List<DecisionVersionResponse> versions(@PathVariable UUID id) {
        personal.decisionReader();
        return service.versions(id);
    }
    @GetMapping("/{id}/versions/{version}") public DecisionVersionResponse version(@PathVariable UUID id,
            @PathVariable @Positive int version) {
        personal.decisionReader();
        return service.versionResponse(id, version);
    }
    @GetMapping("/{id}/audit") public DefinitionAuditPageResponse audit(@PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        personal.decisionReader();
        return auditService.history(DefinitionAuditType.DECISION, id, page, size);
    }
}
