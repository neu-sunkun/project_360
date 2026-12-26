package com.uobkh.caseapi.access;

import com.uobkh.caseapi.casehandling.CaseDtos;
import com.uobkh.caseapi.casehandling.CasePayloadFields;
import com.uobkh.caseapi.casehandling.CaseService;
import com.uobkh.caseapi.workflow.CaseRecoveryAuthorization;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Private service-to-service case routes. */
@RestController
public class InternalCaseController {
    final CaseService cases;
    final CaseRecoveryAuthorization trust;
    final InternalServiceTrust services;
    final Validator validator;
    public InternalCaseController(CaseService cases,CaseRecoveryAuthorization trust,InternalServiceTrust services,
                                  Validator validator){
        this.cases=cases;this.trust=trust;this.services=services;this.validator=validator;
    }
    @org.springframework.beans.factory.annotation.Autowired
    private CaseParticipants participants;
    @org.springframework.beans.factory.annotation.Autowired
    private WorkbenchRbac rbac;

    @GetMapping("/api/v1/internal/cases/{id}")
    public Object creator(@PathVariable long id,@RequestHeader(name="X-Case-Service-Key",required=false)String key,
                          @RequestParam(required=false) String viewer, @RequestParam(required=false) String process){
        trust.requireCaseService(key);
        var item=cases.get(id);
        if (process != null) {
            boolean bound=participants.bound(id,process);
            boolean current=bound && process.equals(item.workflow().workflowInstanceId());
            boolean allowed=bound && viewer!=null && (viewer.equals(item.createdBy())
                    || (CaseParticipants.isActor(viewer) && participants.contains(id,rbac.context(viewer))));
            return Map.of("caseNumber",item.caseNumber(),"createdBy",item.createdBy(),
                    "requestTypeCode",item.requestTypeCode(),
                    "boundWorkflow",bound,"currentWorkflow",current,"participantView",allowed);
        }
        return Map.of("caseNumber",item.caseNumber(),"createdBy",item.createdBy(),"requestTypeCode",item.requestTypeCode());
    }

    @GetMapping("/api/v1/internal/cases/{id}/origin")
    public CaseService.ExternalOrigin origin(@PathVariable long id,
            @RequestHeader(name="X-Case-Service-Key",required=false) String key) {
        trust.requireCaseService(key);
        return cases.externalOrigin(id);
    }

    private static final com.fasterxml.jackson.databind.ObjectReader PARTICIPANT_READER =
            new com.fasterxml.jackson.databind.ObjectMapper().reader()
                    .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                          com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @GetMapping("/api/v1/internal/case-participant-protocol/v4")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void participantProtocol(HttpServletRequest request) {
        services.requireWorkflowParticipants(request);
    }

    @PostMapping(value={"/api/v1/internal/cases/{id}/participants","/api/v1/internal/cases/{id}/participants/v4"},
            consumes="application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void participants(@PathVariable long id, @RequestBody(required=false) byte[] body,
                             HttpServletRequest request) {
        services.requireWorkflowParticipants(request);
        try {
            participants.apply(id, body == null ? null : PARTICIPANT_READER.readTree(body));
        } catch (java.io.IOException invalid) {
            throw new com.uobkh.caseapi.common.ApiException(HttpStatus.BAD_REQUEST,"INVALID_PARTICIPANT_EVENT",
                    "Invalid case participant event");
        }
    }

    /** Generic background case creation. Source and creator are derived from the verified service credential. */
    @PostMapping("/api/v1/internal/cases")
    public ResponseEntity<CaseDtos.ExternalCaseResponse> createExternal(
            @RequestBody(required=false) CaseDtos.ExternalCaseRequest body, HttpServletRequest request) {
        String creator = services.requireCaseCreate(request, body == null ? "" : body.requestTypeCode());
        String applicationName = body == null || body.applicationName() == null ? "" : body.applicationName().trim();
        if (!applicationName.matches("[A-Za-z0-9 _-]{1,40}")) {
            throw new com.uobkh.caseapi.common.ApiException(HttpStatus.BAD_REQUEST, "INVALID_APPLICATION_NAME",
                    "Application name must contain 1 to 40 letters, digits, spaces, underscores or hyphens");
        }
        valid(body);
        Map<String, Object> payload = body.payload() == null ? Map.of() : body.payload();
        if (payload.keySet().stream().anyMatch(CasePayloadFields::reservedVariable)) {
            throw new com.uobkh.caseapi.common.ApiException(HttpStatus.BAD_REQUEST, "RESERVED_CASE_VARIABLE",
                    "Platform-owned variables cannot be supplied by a background caller");
        }
        var result = cases.createForExternal(creator.substring("service:".length()), body.externalReference().trim(),
                applicationName,
                new CaseDtos.CreateCaseRequest(body.requestTypeCode().trim(), payload), creator);
        var item = result.item();
        var response = new CaseDtos.ExternalCaseResponse(item.id(), item.caseNumber(),
                item.workflow().workflowInstanceId(), item.workflow().lastError(), result.created());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(response);
    }

    /** Workflow Service's UPDATE_CASE_STATUS: bound process only, permitted transitions only, repeats acknowledged. */
    @PatchMapping("/api/v1/internal/cases/{id}/workflow-status")
    public CaseDtos.CaseResponse workflowStatus(@PathVariable long id,
                                                @RequestBody(required=false) CaseDtos.ServiceWorkflowStatusRequest body,
                                                HttpServletRequest request) {
        String actor = services.requireWorkflowStatus(request);
        valid(body);
        return cases.updateWorkflowStatusFromWorkflow(id, body, actor);
    }

    /** Validated only once the caller is trusted, so an untrusted caller learns nothing about the contract. */
    private <T> void valid(T body) {
        if (body == null) throw new ConstraintViolationException("Request body is required", Set.of());
        var violations = validator.validate(body);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
    }
}
