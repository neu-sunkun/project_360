package com.uobkh.workflowplatform.workflowexecution.api;

import com.uobkh.workflowplatform.authoring.AuthoringAccess;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowexecution.application.WorkflowExecutionService;
import com.uobkh.workflowplatform.executionhistory.ExecutionHistoryQueryService;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentController;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentPageResponse;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionTimelinePageResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/process-instances")
public class WorkflowExecutionController {

    private final WorkflowExecutionService service;
    private final ExecutionHistoryQueryService historyQueryService;
    private final com.uobkh.workflowplatform.workflowexecution.application.ExecutionRecoveryService recovery;
    private final com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService incidentService;
    private final AuthoringAccess authoringAccess;

    public WorkflowExecutionController(WorkflowExecutionService service,
                                       ExecutionHistoryQueryService historyQueryService,
                                       com.uobkh.workflowplatform.workflowexecution.application.ExecutionRecoveryService recovery,
                                       com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService incidentService,
                                       AuthoringAccess authoringAccess) {
        this.service = service;
        this.historyQueryService = historyQueryService;
        this.recovery = recovery;
        this.incidentService = incidentService;
        this.authoringAccess = authoringAccess;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProcessInstanceResponse start(@Valid @RequestBody StartProcessRequest request,
                                         HttpServletRequest servletRequest) {
        if (request.origin() != ExecutionOrigin.TEST) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROCESS_ORIGIN_FORBIDDEN",
                    "This route only starts test runs of published workflows");
        }
        if (request.originReference() != null && request.originReference().regionMatches(true, 0, "draft:", 0, 6)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PROCESS_ORIGIN_FORBIDDEN",
                    "This execution origin requires its dedicated internal or draft-test start route");
        }
        var actor = authoringAccess.testPublisher(servletRequest);
        com.uobkh.workflowplatform.serviceoperation.CaseOrigin.rejectVariables(request.variables());
        return service.startPublishedTest(request, actor.id(), traceId(servletRequest));
    }

    @GetMapping
    public ExecutionPageResponse list(@RequestParam(required = false) String workflowKey,
                                      @RequestParam(required = false) String incidentId,
                                      @RequestParam(required = false) String businessKey,
                                      @RequestParam(required = false) String status,
                                      @RequestParam(required = false) ExecutionOrigin origin,
                                      @RequestParam(required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startedFrom,
                                      @RequestParam(required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startedTo,
                                      @RequestParam(defaultValue = "false") boolean hasActiveIncident,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "25") int size) {
        ExecutionIncidentController.validatePage(page, size);
        if (startedFrom != null && startedTo != null && startedFrom.isAfter(startedTo)) {
            throw new com.uobkh.workflowplatform.common.api.ApiException(HttpStatus.BAD_REQUEST,
                    "INVALID_STARTED_RANGE", "startedFrom must be before startedTo");
        }
        java.util.UUID incidentUuid = null;
        if (incidentId != null) {
            try {
                incidentUuid = java.util.UUID.fromString(incidentId);
                if (!incidentUuid.toString().equalsIgnoreCase(incidentId)) throw new IllegalArgumentException();
            } catch (IllegalArgumentException invalid) {
                throw new com.uobkh.workflowplatform.common.api.ApiException(HttpStatus.BAD_REQUEST,
                        "INVALID_INCIDENT_ID", "incidentId must be a UUID");
            }
        }
        return service.list(workflowKey, businessKey, status, origin, startedFrom, startedTo,
                hasActiveIncident, incidentUuid, page, size);
    }

    @GetMapping("/{id}")
    public ProcessInstanceResponse get(@PathVariable String id) {
        return service.get(id);
    }

    @PostMapping("/failures/{id}/restart")
    public ProcessInstanceResponse restart(@PathVariable java.util.UUID id, @RequestBody RestartExecutionRequest body,
            @RequestHeader(name="X-Execution-Recovery-Key", required=false) String key,
            @RequestHeader(name="X-User-Roles", required=false) String roles,
            @RequestHeader(name="X-Actor", defaultValue="system") String actor, HttpServletRequest request) {
        return recover(id, body, actor, traceId(request), key, roles, false);
    }

    public ProcessInstanceResponse restartCase(java.util.UUID id, RestartExecutionRequest body, String key,
                                                   String actor, HttpServletRequest request) {
        return recover(id, body, actor, traceId(request), key, null, true);
    }

    private ProcessInstanceResponse recover(java.util.UUID id, RestartExecutionRequest body, String actor, String trace,
                                             String key, String roles, boolean fromCaseApi) {
        try { return recovery.restart(id, body, actor, trace, key, roles, fromCaseApi); }
        catch (RuntimeException error) {
            incidentService.recoveryFailed(id, error, actor, trace);
            throw error;
        }
    }

    @GetMapping("/{id}/history")
    public ProcessHistoryResponse history(@PathVariable String id) {
        return service.history(id);
    }

    @GetMapping("/{id}/diagram")
    public RuntimeDiagramResponse diagram(@PathVariable String id) {
        return service.diagram(id);
    }

    @GetMapping("/{id}/timeline")
    public ExecutionTimelinePageResponse timeline(@PathVariable String id,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "50") int size,
                                                  @RequestParam(defaultValue = "true") boolean includeChildren) {
        ExecutionIncidentController.validatePage(page, size);
        return historyQueryService.timeline(id, includeChildren, page, size);
    }

    @GetMapping("/{id}/incidents")
    public ExecutionIncidentPageResponse incidents(@PathVariable String id,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "25") int size,
                                                   @RequestParam(defaultValue = "true") boolean includeChildren) {
        ExecutionIncidentController.validatePage(page, size);
        return historyQueryService.incidents(id, includeChildren, page, size);
    }

    private static String traceId(HttpServletRequest request) {
        Object traceId = request.getAttribute("traceId");
        return traceId == null ? null : traceId.toString();
    }
}

