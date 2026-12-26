package com.uobkh.caseapi.configuration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.casehandling.CasePayloadFields;
import com.uobkh.caseapi.common.ApiException;
import com.uobkh.caseapi.configuration.ConfigurationDtos.CreateRequestTypeRequest;
import com.uobkh.caseapi.configuration.ConfigurationDtos.CreateSchemeVersionRequest;
import com.uobkh.caseapi.configuration.ConfigurationDtos.ConfigurationAuditEventResponse;
import com.uobkh.caseapi.configuration.ConfigurationDtos.ConfigurationAuditPageResponse;
import com.uobkh.caseapi.configuration.ConfigurationDtos.NumberingSchemeResponse;
import com.uobkh.caseapi.configuration.ConfigurationDtos.RequestTypeResponse;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Service
public class ConfigurationService {
    private final JdbcTemplate jdbc;
    private final WorkflowServiceClient workflows;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ConfigurationService(JdbcTemplate jdbc, WorkflowServiceClient workflows,
                                ObjectMapper objectMapper, Clock clock) {
        this.jdbc = jdbc;
        this.workflows = workflows;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Applies an already validated independent publication inside the authoring transaction. */
    @Transactional
    public RequestTypeResponse applyApproved(ConfigurationAuthoringDtos.Content content, String actor, String reason) {
        requirePublishedWorkflow(content.workflowDefinitionKey());
        List<Long> ids = jdbc.queryForList("SELECT id FROM request_type WHERE code=?", Long.class, content.code());
        var scheme = content.numberingScheme();
        if (ids.isEmpty()) {
            return createValidated(new CreateRequestTypeRequest(content.code(), content.name(), content.description(),
                    content.workflowDefinitionKey(), scheme.prefix(), scheme.effectiveFrom(), scheme.effectiveTo(), reason,
                    content.payloadFields()), actor);
        }
        long id = ids.getFirst();
        RequestTypeResponse current = get(id);
        if (!Objects.equals(current.workflowDefinitionKey(), content.workflowDefinitionKey())) {
            updateWorkflowRoute(current, content.workflowDefinitionKey(), reason, actor);
        }
        NumberingSchemeResponse previous = current.numberingSchemes().isEmpty() ? null : current.numberingSchemes().getFirst();
        if (previous == null || !Objects.equals(previous.prefix(), scheme.prefix())
                || !Objects.equals(previous.effectiveFrom(), scheme.effectiveFrom())
                || !Objects.equals(previous.effectiveTo(), scheme.effectiveTo())) {
            addSchemeVersion(id, new CreateSchemeVersionRequest(scheme.prefix(), scheme.effectiveFrom(), scheme.effectiveTo(), reason), actor);
        }
        jdbc.update("UPDATE request_type SET name=?, description=?, updated_by=?, updated_at=? WHERE id=?",
                content.name(), content.description(), actor, Timestamp.from(clock.instant()), id);
        if (content.payloadFields() != null && !content.payloadFields().equals(current.payloadFields())) {
            jdbc.update("UPDATE request_type SET payload_fields=CAST(? AS jsonb) WHERE id=?",
                    writePayloadFields(content.payloadFields()), id);
            audit(id, "REQUEST_TYPE", id, "PAYLOAD_FIELDS_CHANGED", actor, Map.of(
                    "previousPayloadFields", current.payloadFields(), "newPayloadFields", content.payloadFields(), "reason", reason));
        }
        audit(id, "REQUEST_TYPE", id, "CONFIGURATION_PUBLISHED", actor,
                Map.of("code", content.code(), "reason", reason));
        return get(id);
    }

    @Transactional
    public RequestTypeResponse create(CreateRequestTypeRequest request, String actor) {
        requirePublishedWorkflow(request.workflowDefinitionKey());
        return createValidated(request, actor);
    }

    private RequestTypeResponse createValidated(CreateRequestTypeRequest request, String actor) {
        validateDates(request.effectiveFrom(), request.effectiveTo());
        List<String> fields = request.payloadFields() == null ? List.of() : request.payloadFields();
        Instant now = clock.instant();
        Long id = jdbc.queryForObject("""
                INSERT INTO request_type(code, name, description, workflow_definition_key, active,
                    created_by, created_at, updated_by, updated_at, payload_fields)
                VALUES (?, ?, ?, ?, TRUE, ?, ?, ?, ?, CAST(? AS jsonb)) RETURNING id
                """, Long.class, request.code(), request.name(), request.description(),
                request.workflowDefinitionKey(), actor, Timestamp.from(now), actor, Timestamp.from(now),
                writePayloadFields(fields));
        Long schemeId = insertScheme(id, 1, request.prefix(), request.effectiveFrom(),
                request.effectiveTo(), null, request.changeReason(), actor, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("code", request.code());
        details.put("workflowDefinitionKey", request.workflowDefinitionKey());
        details.put("numberingSchemeId", schemeId);
        details.put("version", 1);
        details.put("newPrefix", request.prefix());
        details.put("effectiveFrom", request.effectiveFrom().toString());
        details.put("payloadFields", fields);
        putIfPresent(details, "reason", request.changeReason());
        audit(id, "REQUEST_TYPE", id, "CREATED", actor, details);
        return get(id);
    }

    private String writePayloadFields(List<String> fields) {
        var errors = CasePayloadFields.errors(fields);
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CASE_FIELDS", String.join("; ", errors));
        }
        try {
            return objectMapper.writeValueAsString(fields);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize case data fields", exception);
        }
    }

    @Transactional
    public RequestTypeResponse addSchemeVersion(long requestTypeId, CreateSchemeVersionRequest request, String actor) {
        requireRequestType(requestTypeId);
        validateDates(request.effectiveFrom(), request.effectiveTo());
        List<SchemeVersion> latest = jdbc.query("""
                SELECT id, version_number, prefix, effective_from, effective_to
                FROM numbering_scheme WHERE request_type_id=? ORDER BY version_number DESC LIMIT 1
                """, (rs, row) -> new SchemeVersion(rs.getLong("id"), rs.getInt("version_number"),
                rs.getString("prefix"), rs.getObject("effective_from", LocalDate.class),
                rs.getObject("effective_to", LocalDate.class)), requestTypeId);
        SchemeVersion previous = latest.isEmpty() ? null : latest.getFirst();
        if (previous != null && !request.effectiveFrom().isAfter(previous.effectiveFrom())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NUMBERING_SCHEME_VERSION_DATE_INVALID",
                    "A new numbering version must start after the previous version");
        }
        LocalDate previousEnd = request.effectiveFrom().minusDays(1);
        if (previous != null && (previous.effectiveTo() == null || !previous.effectiveTo().isBefore(request.effectiveFrom()))) {
            jdbc.update("UPDATE numbering_scheme SET effective_to=? WHERE id=?",
                    Date.valueOf(previousEnd), previous.id());
        }
        int version = previous == null ? 1 : previous.version() + 1;
        Long id = insertScheme(requestTypeId, version, request.prefix(), request.effectiveFrom(),
                request.effectiveTo(), previous == null ? null : previous.id(), request.changeReason(), actor, clock.instant());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", version);
        if (previous != null) {
            details.put("previousVersion", previous.version());
            details.put("oldPrefix", previous.prefix());
        }
        details.put("newPrefix", request.prefix());
        details.put("effectiveFrom", request.effectiveFrom().toString());
        putIfPresent(details, "reason", request.changeReason());
        audit(requestTypeId, "NUMBERING_SCHEME", id, "VERSION_CREATED", actor, details);
        return get(requestTypeId);
    }

    private void updateWorkflowRoute(RequestTypeResponse current, String workflowKey,
                                     String changeReason, String actor) {
        long requestTypeId = current.id();
        Instant now = clock.instant();
        jdbc.update("UPDATE request_type SET workflow_definition_key=?, updated_by=?, updated_at=? WHERE id=?",
                workflowKey, actor, Timestamp.from(now), requestTypeId);
        audit(requestTypeId, "REQUEST_TYPE", requestTypeId, "WORKFLOW_ROUTE_CHANGED", actor,
                Map.of("from", current.workflowDefinitionKey(), "to", workflowKey, "reason", changeReason));
    }

    @Transactional(readOnly = true)
    public List<RequestTypeResponse> list() {
        return jdbc.query("SELECT * FROM request_type ORDER BY name", (rs, row) -> mapRequestType(rs));
    }

    @Transactional(readOnly = true)
    public RequestTypeResponse get(long id) {
        List<RequestTypeResponse> result = jdbc.query("SELECT * FROM request_type WHERE id=?",
                (rs, row) -> mapRequestType(rs), id);
        if (result.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "REQUEST_TYPE_NOT_FOUND", "Request type was not found");
        return result.getFirst();
    }

    @Transactional(readOnly = true)
    public ConfigurationAuditPageResponse auditHistory(long requestTypeId, int page, int size) {
        requireRequestType(requestTypeId);
        long totalElements = Objects.requireNonNullElse(jdbc.queryForObject(
                "SELECT COUNT(*) FROM configuration_audit WHERE request_type_id=?",
                Long.class, requestTypeId), 0L);
        long offset = Math.multiplyExact((long) page, size);
        List<ConfigurationAuditEventResponse> items = jdbc.query("""
                SELECT id, request_type_id, entity_type, entity_id, action, actor, changed_at, details::text
                FROM configuration_audit
                WHERE request_type_id=?
                ORDER BY changed_at DESC, id DESC
                LIMIT ? OFFSET ?
                """, (rs, row) -> new ConfigurationAuditEventResponse(
                rs.getLong("id"), rs.getLong("request_type_id"), rs.getString("entity_type"),
                rs.getLong("entity_id"), rs.getString("action"), rs.getString("actor"),
                rs.getTimestamp("changed_at").toInstant(), auditSummary(rs.getString("action")),
                readAuditDetails(rs.getString("details"))), requestTypeId, size, offset);
        int totalPages = totalElements == 0 ? 0 : Math.toIntExact(((totalElements - 1) / size) + 1);
        return new ConfigurationAuditPageResponse(items, page, size, totalElements, totalPages,
                page == 0, totalPages == 0 || page >= totalPages - 1);
    }

    private RequestTypeResponse mapRequestType(ResultSet rs) throws SQLException {
        long id = rs.getLong("id");
        List<NumberingSchemeResponse> schemes = jdbc.query(
                "SELECT * FROM numbering_scheme WHERE request_type_id=? ORDER BY version_number DESC",
                (schemeRs, row) -> new NumberingSchemeResponse(
                        schemeRs.getLong("id"), schemeRs.getInt("version_number"), schemeRs.getString("prefix"),
                        schemeRs.getInt("sequence_length"), schemeRs.getString("reset_frequency"),
                        schemeRs.getObject("effective_from", LocalDate.class),
                        schemeRs.getObject("effective_to", LocalDate.class),
                        nullableLong(schemeRs, "previous_version_id"), schemeRs.getString("change_reason"),
                        schemeRs.getTimestamp("created_at").toInstant()), id);
        return new RequestTypeResponse(id, rs.getString("code"), rs.getString("name"),
                rs.getString("description"), rs.getString("workflow_definition_key"), rs.getBoolean("active"),
                schemes, rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
                CasePayloadFields.read(objectMapper, rs.getString("payload_fields")));
    }

    private Long insertScheme(long requestTypeId, int version, String prefix, LocalDate from, LocalDate to,
                              Long previous, String reason, String actor, Instant now) {
        requireNoOverlap(requestTypeId, from, to);
        return jdbc.queryForObject("""
                INSERT INTO numbering_scheme(request_type_id, version_number, prefix, sequence_length,
                    reset_frequency, effective_from, effective_to, previous_version_id, change_reason,
                    created_by, created_at)
                VALUES (?, ?, ?, 7, 'YEARLY', ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, requestTypeId, version, prefix, Date.valueOf(from),
                to == null ? null : Date.valueOf(to), previous, reason, actor, Timestamp.from(now));
    }

    private void requireNoOverlap(long requestTypeId, LocalDate from, LocalDate to) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM numbering_scheme
                WHERE request_type_id=?
                  AND effective_from <= COALESCE(?, DATE '9999-12-31')
                  AND COALESCE(effective_to, DATE '9999-12-31') >= ?
                """, Integer.class, requestTypeId, to == null ? null : Date.valueOf(to), Date.valueOf(from));
        if (count != null && count > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "NUMBERING_SCHEME_DATES_OVERLAP",
                    "Numbering scheme effective dates must not overlap");
        }
    }

    private void requirePublishedWorkflow(String workflowKey) {
        boolean present = workflows.publishedMainWorkflows().stream()
                .anyMatch(item -> item.workflowKey().equals(workflowKey));
        if (!present) throw new ApiException(HttpStatus.BAD_REQUEST, "WORKFLOW_ROUTE_INVALID",
                "The selected workflow is not a published MAIN workflow");
    }

    private void requireRequestType(long id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM request_type WHERE id=?", Integer.class, id);
        if (count == null || count == 0) throw new ApiException(HttpStatus.NOT_FOUND, "REQUEST_TYPE_NOT_FOUND", "Request type was not found");
    }

    private void validateDates(LocalDate from, LocalDate to) {
        if (to != null && to.isBefore(from)) throw new ApiException(HttpStatus.BAD_REQUEST,
                "INVALID_EFFECTIVE_DATES", "Effective-to must be on or after effective-from");
    }

    private void audit(long requestTypeId, String type, long id, String action, String actor,
                       Map<String, ?> details) {
        try {
            jdbc.update("""
                    INSERT INTO configuration_audit(request_type_id, entity_type, entity_id, action,
                        actor, changed_at, details)
                    VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                    """, requestTypeId, type, id, action, actor, Timestamp.from(clock.instant()),
                    objectMapper.writeValueAsString(details));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize audit details", exception);
        }
    }

    private Map<String, Object> readAuditDetails(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored configuration audit details are invalid", exception);
        }
    }

    private static String auditSummary(String action) {
        return switch (action) {
            case "CREATED" -> "Request type created";
            case "VERSION_CREATED" -> "Prefix version created";
            case "WORKFLOW_ROUTE_CHANGED" -> "Workflow route changed";
            case "CONFIGURATION_PUBLISHED" -> "Configuration published";
            case "PAYLOAD_FIELDS_CHANGED" -> "Case data fields changed";
            default -> "Configuration changed";
        };
    }

    private static void putIfPresent(Map<String, Object> details, String key, String value) {
        if (value != null && !value.isBlank()) details.put(key, value);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private record SchemeVersion(long id, int version, String prefix,
                                 LocalDate effectiveFrom, LocalDate effectiveTo) { }
}
