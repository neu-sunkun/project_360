package com.uobkh.caseapi.casehandling;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CaseDtos {
    private CaseDtos() { }

    public record CreateCaseRequest(
            @JsonAlias("requestType") @NotBlank @Size(max = 40) String requestTypeCode,
            @JsonAlias("data") Map<String, Object> payload
    ) { }

    /**
     * Workflow Service reporting an UPDATE_CASE_STATUS step on the private service route. {@code workflowInstanceId}
     * is required: it must be the case's bound process. {@code businessKey} (the case number the process was started
     * with) binds a case whose start response has not been recorded yet.
     */
    public record ServiceWorkflowStatusRequest(
            @NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,39}")
            String businessStatus,
            @NotBlank @Pattern(regexp = "RUNNING|SUSPENDED|COMPLETED|FAILED")
            String workflowStatus,
            @Size(max = 160) String currentStep,
            @NotBlank @Size(max = 128) String workflowInstanceId,
            @Size(max = 80) String businessKey
    ) { }

    /** A service-authenticated, idempotent case command. The source and creator come from verified credentials. */
    public record ExternalCaseRequest(
            @NotBlank @Size(max = 40) String requestTypeCode,
            @NotBlank @Size(max = 200) String externalReference,
            String applicationName,
            Map<String, Object> payload
    ) { }

    public record ExternalCaseResponse(long caseId, String caseNumber, String processInstanceId, String startError,
                                       boolean created) { }

    public record WorkflowAssociationResponse(
            String workflowDefinitionKey,
            Integer workflowDefinitionVersion,
            String workflowInstanceId,
            String status,
            String lastError,
            Instant startedAt
    ) { }

    public record CaseResponse(
            long id,
            String caseNumber,
            long requestTypeId,
            String requestTypeCode,
            String requestTypeName,
            long numberingSchemeId,
            int numberingSchemeVersion,
            String status,
            String currentStep,
            Map<String, Object> payload,
            WorkflowAssociationResponse workflow,
            String createdBy,
            Instant createdAt,
            Instant updatedAt
    ) { }

    public record CasePageResponse(
            List<CaseResponse> items,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean first,
            boolean last
    ) {
        public CasePageResponse {
            items = List.copyOf(items);
        }
    }
}
