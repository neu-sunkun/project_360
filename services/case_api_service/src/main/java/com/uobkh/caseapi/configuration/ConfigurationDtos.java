package com.uobkh.caseapi.configuration;

import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class ConfigurationDtos {
    private ConfigurationDtos() { }

    public record CreateRequestTypeRequest(
            @NotBlank @Pattern(regexp = "^[A-Z0-9_]{2,40}$") String code,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 1000) String description,
            @NotBlank @Size(max = 120) String workflowDefinitionKey,
            @NotBlank @Pattern(regexp = "^[A-Z0-9]{1,5}$") String prefix,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo,
            @Size(max = 500) String changeReason,
            List<String> payloadFields
    ) { }

    public record CreateSchemeVersionRequest(
            @NotBlank @Pattern(regexp = "^[A-Z0-9]{1,5}$") String prefix,
            @NotNull @FutureOrPresent LocalDate effectiveFrom,
            LocalDate effectiveTo,
            @Size(max = 500) String changeReason
    ) { }

    public record UpdateWorkflowRouteRequest(
            @NotBlank @Size(max = 120) String workflowDefinitionKey,
            @NotBlank @Size(max = 500) String changeReason
    ) { }

    public record NumberingSchemeResponse(long id, int version, String prefix, int sequenceLength,
                                          String resetFrequency, LocalDate effectiveFrom,
                                          LocalDate effectiveTo, Long previousVersionId,
                                          String changeReason, Instant createdAt) { }

    public record RequestTypeResponse(long id, String code, String name, String description,
                                      String workflowDefinitionKey, boolean active,
                                      List<NumberingSchemeResponse> numberingSchemes,
                                      Instant createdAt, Instant updatedAt, List<String> payloadFields) { }

    public record ConfigurationAuditEventResponse(
            long id,
            long requestTypeId,
            String entityType,
            long entityId,
            String action,
            String actor,
            Instant changedAt,
            String summary,
            Map<String, Object> details
    ) { }

    public record ConfigurationAuditPageResponse(
            List<ConfigurationAuditEventResponse> items,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean first,
            boolean last
    ) {
        public ConfigurationAuditPageResponse {
            items = List.copyOf(items);
        }
    }
}
