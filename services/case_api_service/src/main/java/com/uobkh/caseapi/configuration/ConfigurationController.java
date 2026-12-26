package com.uobkh.caseapi.configuration;

import com.uobkh.caseapi.configuration.ConfigurationDtos.CreateRequestTypeRequest;
import com.uobkh.caseapi.configuration.ConfigurationDtos.CreateSchemeVersionRequest;
import com.uobkh.caseapi.configuration.ConfigurationDtos.ConfigurationAuditPageResponse;
import com.uobkh.caseapi.configuration.ConfigurationDtos.RequestTypeResponse;
import com.uobkh.caseapi.configuration.ConfigurationDtos.UpdateWorkflowRouteRequest;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import jakarta.servlet.http.HttpServletRequest;
import com.uobkh.caseapi.common.ApiException;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1")
public class ConfigurationController {
    private final ConfigurationService service;
    private final WorkflowServiceClient workflows;
    private final ConfigurationAuthoringAccess authoring;

    public ConfigurationController(ConfigurationService service, WorkflowServiceClient workflows, ConfigurationAuthoringAccess authoring) {
        this.service = service;
        this.workflows = workflows;
        this.authoring = authoring;
    }

    @GetMapping("/request-types")
    public List<RequestTypeResponse> list() { return service.list(); }

    @GetMapping("/request-types/{id}")
    public RequestTypeResponse get(@PathVariable long id) { return service.get(id); }

    @GetMapping("/request-types/{id}/audit")
    public ConfigurationAuditPageResponse audit(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return service.auditHistory(id, page, size);
    }

    @PostMapping("/request-types")
    @ResponseStatus(HttpStatus.CREATED)
    public RequestTypeResponse create(@Valid @RequestBody CreateRequestTypeRequest request,
                                      HttpServletRequest http) {
        throw publicationRequired(http);
    }

    @PostMapping("/request-types/{id}/numbering-schemes")
    @ResponseStatus(HttpStatus.CREATED)
    public RequestTypeResponse addScheme(@PathVariable long id,
                                         @Valid @RequestBody CreateSchemeVersionRequest request,
                                         HttpServletRequest http) {
        throw publicationRequired(http);
    }

    @PutMapping("/request-types/{id}/workflow-route")
    public RequestTypeResponse updateRoute(@PathVariable long id,
                                           @Valid @RequestBody UpdateWorkflowRouteRequest request,
                                           HttpServletRequest http) {
        throw publicationRequired(http);
    }

    @GetMapping("/workflow-catalog/main")
    public List<WorkflowServiceClient.WorkflowCatalogItem> workflowCatalog() {
        return workflows.publishedMainWorkflows();
    }

    private ApiException publicationRequired(HttpServletRequest request) {
        authoring.current(request).requireEditor();
        return new ApiException(HttpStatus.CONFLICT, "CONFIGURATION_PUBLICATION_SELECTION_REQUIRED",
                "Save and submit a personal configuration draft, then have an independent Publisher publish its selected revision");
    }
}
