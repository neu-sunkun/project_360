package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.casehandling.CaseDtos.CasePageResponse;
import com.uobkh.caseapi.casehandling.CaseDtos.CaseResponse;
import com.uobkh.caseapi.casehandling.CaseDtos.CreateCaseRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.time.LocalDate;

@Validated
@RestController
@RequestMapping("/api/v1/cases")
public class CaseController {
    private final CaseService service;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private CaseBrowseSnapshots snapshots;
    private final com.uobkh.caseapi.workflow.CaseRecoveryAuthorization recoveryAuthorization;

    public CaseController(CaseService service, com.uobkh.caseapi.workflow.CaseRecoveryAuthorization recoveryAuthorization) {
        this.service = service; this.recoveryAuthorization = recoveryAuthorization;
    }

    @GetMapping
    public List<CaseResponse> list() { return service.listAll(); }

    @GetMapping("/page")
    public Object listPage(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "") @Size(max=200) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
            @RequestParam(defaultValue="false") boolean stable,
            @RequestParam(required=false) java.util.UUID snapshot,
            jakarta.servlet.http.HttpServletResponse response) {
        if(stable&&snapshots!=null) {
            var result=snapshots.page(page,size,search,createdFrom,createdTo,snapshot);
            response.setHeader("X-Case-Revision",result.get("snapshotRevision").toString());
            response.setHeader("Cache-Control","no-store");return result;
        }
        return service.list(page, size, search, createdFrom, createdTo);
    }

    @GetMapping("/{id}")
    public CaseResponse get(@PathVariable long id) { return service.getVisible(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CaseResponse create(@Valid @RequestBody CreateCaseRequest request,
                               @RequestHeader(value = "X-Actor", defaultValue = "local-user") String actor) {
        return service.create(request, actor);
    }

    @PostMapping("/{id}/workflow/retry")
    public CaseResponse retry(@PathVariable long id,
                              @RequestParam(required=false) java.util.UUID failureId,
                              @RequestHeader(value="X-Execution-Recovery-Key", required=false) String key,
                              @RequestHeader(value="X-User-Roles", required=false) String roles,
                              @RequestHeader(value = "X-Actor", defaultValue = "local-user") String actor) {
        service.requireCommandVisibility(id);
        recoveryAuthorization.requireOperator(key, roles);
        return failureId == null ? service.retryWorkflow(id, actor) : service.retryFailedExecution(id, failureId, actor, recoveryAuthorization.caseCredential());
    }

    @PostMapping("/{id}/workflow/sync")
    public CaseResponse synchronizeWorkflow(@PathVariable long id,
                                            @RequestHeader(value = "X-Actor", defaultValue = "local-user") String actor) {
        return service.synchronizeVisibleWorkflow(id, actor);
    }
}
