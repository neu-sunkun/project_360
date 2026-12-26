package com.uobkh.workflowplatform.workflowdefinition.api;

import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditType;
import com.uobkh.workflowplatform.definitionaudit.api.DefinitionAuditPageResponse;
import com.uobkh.workflowplatform.definitionaudit.application.DefinitionAuditService;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDefinitionService;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowDependencyReview;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowStatus;
import com.uobkh.workflowplatform.workflowdefinition.domain.WorkflowType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workflow-definitions")
public class WorkflowDefinitionController {
    @org.springframework.beans.factory.annotation.Autowired
    private com.uobkh.workflowplatform.authoring.LegacyDraftAdapter personal;

    private final WorkflowDefinitionService service;
    private final DefinitionAuditService auditService;
    private final WorkflowDependencyReview review;

    public WorkflowDefinitionController(WorkflowDefinitionService service,
                                        DefinitionAuditService auditService, WorkflowDependencyReview review) {
        this.service = service;
        this.auditService = auditService;
        this.review = review;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WorkflowDetailResponse create(@Valid @RequestBody CreateWorkflowRequest request,
                                         @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        return service.create(request, personal.editor());
    }

    @PostMapping("/{id}/copies")
    @ResponseStatus(HttpStatus.CREATED)
    public WorkflowDetailResponse copy(@PathVariable UUID id,
                                       @Valid @RequestBody CopyWorkflowRequest request,
                                       @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        return service.copy(id, request, personal.editor());
    }

    @GetMapping
    public List<WorkflowDefinitionResponse> list(@RequestParam(required = false) WorkflowType type,
                                                @RequestParam(required = false) WorkflowStatus status) {
        return service.list(type, status);
    }

    @GetMapping("/reusable-versions")
    public List<PublishedReusableVersionResponse> publishedReusableVersions() {
        return service.publishedReusableVersions();
    }

    @GetMapping("/{id}")
    public WorkflowDetailResponse get(@PathVariable UUID id) {
        personal.reader();
        return service.get(id);
    }

    @PutMapping("/{id}")
    public WorkflowDefinitionResponse update(@PathVariable UUID id,
                                             @Valid @RequestBody UpdateWorkflowRequest request,
                                             @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        return service.update(id, request, personal.editor());
    }

    @PostMapping("/{id}/drafts")
    public WorkflowVersionResponse createDraft(@PathVariable UUID id,
                                               @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        return personal.openWorkflow(id);
    }

    @GetMapping("/{id}/draft")
    public WorkflowVersionResponse getDraft(@PathVariable UUID id) {
        return personal.getWorkflow(id);
    }

    @PutMapping("/{id}/draft")
    public WorkflowVersionResponse saveDraft(@PathVariable UUID id, @Valid @RequestBody SaveDraftRequest request,
                                             @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        return personal.saveWorkflow(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id,
                       @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        service.delete(id, personal.editor());
    }

    @PostMapping("/{id}/validate")
    public ValidationResponse validate(@PathVariable UUID id) {
        return personal.validateWorkflow(id);
    }

    @PostMapping("/{id}/publish")
    public WorkflowVersionResponse publish(@PathVariable UUID id,
                                           @Valid @RequestBody(required=false) WorkflowDependencyReview.PublishRequest expected,
                                           @RequestHeader(value = "X-Actor", defaultValue = "local-designer") String actor) {
        throw personal.publicationSelectionRequired();
    }

    @PostMapping("/{id}/draft/open")
    public WorkflowDependencyReview.Snapshot open(@PathVariable UUID id) { return personal.openReview(id); }

    @GetMapping("/{id}/dependency-review")
    public WorkflowDependencyReview.Snapshot review(@PathVariable UUID id) { return personal.review(id); }

    @PostMapping("/{id}/dependency-review")
    public WorkflowDependencyReview.Snapshot review(@PathVariable UUID id,
            @Valid @RequestBody WorkflowDependencyReview.ReviewRequest request,
            @RequestHeader(value="X-Actor",defaultValue="local-designer") String actor) {
        return personal.review(id,request);
    }

    @GetMapping("/{id}/versions")
    public List<WorkflowVersionResponse> versions(@PathVariable UUID id) {
        personal.reader();
        return service.versions(id);
    }

    @GetMapping("/{id}/versions/{version}")
    public WorkflowVersionResponse version(@PathVariable UUID id, @PathVariable @Positive int version) {
        personal.reader();
        return service.versionResponse(id, version);
    }

    @GetMapping("/{id}/audit")
    public DefinitionAuditPageResponse audit(@PathVariable UUID id,
                                             @RequestParam(defaultValue = "0") @Min(0) int page,
                                             @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        personal.reader();
        return auditService.history(DefinitionAuditType.WORKFLOW, id, page, size);
    }
}
