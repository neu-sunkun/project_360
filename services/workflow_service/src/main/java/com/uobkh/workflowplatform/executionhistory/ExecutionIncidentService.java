package com.uobkh.workflowplatform.executionhistory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentDetailResponse;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentEventResponse;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentPageResponse;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionIncidentResponse;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionTimelineEventResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ExecutionIncidentService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final IncidentDisplayResolver displayResolver;

    public ExecutionIncidentService(JdbcTemplate jdbc, ObjectMapper objectMapper, Clock clock,
                                    IncidentDisplayResolver displayResolver) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.displayResolver = displayResolver;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID record(IncidentInput input) {
        return record(input, null, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID record(IncidentInput input, String origin, String originReference) {
        String eventKey = ExecutionAuditService.truncate(required(input.sourceEventKey(), UUID.randomUUID().toString()), 255);
        List<UUID> existingEvent = jdbc.query(
                "SELECT incident_id FROM application.execution_incident_event WHERE source_event_key=?",
                (rs, row) -> rs.getObject(1, UUID.class), eventKey);
        if (!existingEvent.isEmpty()) return existingEvent.getFirst();

        ExecutionContext context = input.context();
        String fingerprintSource = input.jobId() == null
                ? String.join("|", safe(input.category()), safe(context == null ? null : context.processInstanceId()),
                    safe(context == null || context.workflowDefinitionId() == null
                            ? null : context.workflowDefinitionId().toString()),
                    safe(context == null ? null : context.workflowKey()),
                    safe(context == null ? null : String.valueOf(context.workflowVersion())),
                    safe(context == null ? null : context.businessKey()), safe(input.activityId()),
                    safe(input.taskId()), safe(input.errorCode()))
                : String.join("|", "FLOWABLE_JOB", safe(context == null ? null : context.processInstanceId()),
                    safe(input.activityId()), safe(input.jobId()));
        String fingerprint = sha256(origin == null ? fingerprintSource : fingerprintSource + "|" + origin + "|" + safe(originReference));
        List<IncidentState> existing = jdbc.query("""
                SELECT id, attempt_count, status FROM application.execution_incident WHERE fingerprint=?
                """, (rs, row) -> new IncidentState(rs.getObject("id", UUID.class),
                rs.getInt("attempt_count"), rs.getString("status")), fingerprint);

        Instant now = clock.instant();
        UUID incidentId;
        int attempt;
        String action;
        boolean deadLetter = "DEAD_LETTER_JOB".equals(input.category());
        if (existing.isEmpty()) {
            incidentId = UUID.randomUUID();
            attempt = 1;
            action = deadLetter ? "DEAD_LETTERED" : "OPENED";
            jdbc.update("""
                    INSERT INTO application.execution_incident(
                        id, fingerprint, root_process_instance_id, process_instance_id,
                        workflow_definition_id, workflow_key, workflow_version, business_key,
                        activity_id, task_id, job_id, category, severity, error_code,
                        safe_message, exception_class, status, attempt_count, first_occurred_at,
                        last_occurred_at, last_trace_id, resolved_at, resolved_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, NULL, NULL)
                    """, incidentId, fingerprint, value(context, ExecutionContext::rootProcessInstanceId),
                    value(context, ExecutionContext::processInstanceId),
                    value(context, ExecutionContext::workflowDefinitionId),
                    value(context, ExecutionContext::workflowKey),
                    context == null ? null : context.workflowVersion(),
                    value(context, ExecutionContext::businessKey), input.activityId(), input.taskId(), input.jobId(),
                    required(input.category(), "EXECUTION_FAILURE"), required(input.severity(), "ERROR"),
                    required(input.errorCode(), "EXECUTION_FAILED"), safeMessage(input.safeMessage()),
                    ExecutionAuditService.truncate(input.exceptionClass(), 255),
                    deadLetter ? "DEAD_LETTERED" : "OPEN", Timestamp.from(now),
                    Timestamp.from(now), ExecutionAuditService.blankToNull(input.traceId()));
        } else {
            IncidentState state = existing.getFirst();
            incidentId = state.id();
            attempt = state.attemptCount() + 1;
            action = deadLetter ? "DEAD_LETTERED" : "RECURRED";
            jdbc.update("""
                    UPDATE application.execution_incident
                    SET status=?, attempt_count=?, last_occurred_at=?, last_trace_id=?,
                        category=?, severity=?, error_code=?, safe_message=?, exception_class=?,
                        resolved_at=NULL, resolved_by=NULL
                    WHERE id=?
                    """, deadLetter ? "DEAD_LETTERED" : "RETRY_QUEUED".equals(state.status()) ? "RETRY_QUEUED" : "OPEN", attempt, Timestamp.from(now),
                    ExecutionAuditService.blankToNull(input.traceId()),
                    required(input.category(), "EXECUTION_FAILURE"), required(input.severity(), "ERROR"),
                    required(input.errorCode(), "EXECUTION_FAILED"), safeMessage(input.safeMessage()),
                    ExecutionAuditService.truncate(input.exceptionClass(), 255), incidentId);
        }
        jdbc.update("""
                INSERT INTO application.execution_incident_event(
                    incident_id, source_event_key, action, attempt, actor, occurred_at,
                    trace_id, summary, details)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, incidentId, eventKey, action, attempt, ExecutionAuditService.safeActor(input.actor()),
                Timestamp.from(now), ExecutionAuditService.blankToNull(input.traceId()),
                switch (action) {
                    case "OPENED" -> "Execution incident opened";
                    case "DEAD_LETTERED" -> "Execution incident moved to dead letter";
                    default -> "Execution incident recurred";
                },
                json(Map.of("errorCode", required(input.errorCode(), "EXECUTION_FAILED"),
                        "category", required(input.category(), "EXECUTION_FAILURE"))));
        if (origin != null) jdbc.update("UPDATE application.execution_incident SET start_origin=?, start_origin_reference=? WHERE id=?",
                origin, originReference, incidentId);
        if ("CASE".equals(origin) && originReference != null) ensureCaseRecoveryLock(originReference);
        return incidentId;
    }

    public void ensureCaseRecoveryLock(String reference) {
        boolean postgres = Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>)
                connection -> connection.getMetaData().getDatabaseProductName().equals("PostgreSQL")));
        jdbc.update(postgres ? "INSERT INTO application.execution_recovery_case_lock(case_reference) VALUES (?) ON CONFLICT DO NOTHING"
                : "MERGE INTO application.execution_recovery_case_lock(case_reference) KEY(case_reference) VALUES (?)", reference);
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void recoveryFailed(UUID id, RuntimeException error, String actor, String traceId) {
        ApiException controlled = ApiException.findCause(error);
        if (controlled != null && (controlled.getCode().startsWith("EXECUTION_RECOVERY_")
                || controlled.getCode().equals("EXECUTION_RESTART_NOT_AVAILABLE"))) return;
        String code = controlled == null ? "EXECUTION_RECOVERY_FAILED" : controlled.getCode();
        String message = controlled == null ? "The execution could not be recovered. Check the workflow configuration and retry." : controlled.getMessage();
        jdbc.update("UPDATE application.execution_incident SET attempt_count=attempt_count+1, last_occurred_at=?, last_trace_id=?, error_code=?, safe_message=? WHERE id=? AND status<>'RESOLVED'",
                Timestamp.from(clock.instant()), traceId, code, safeMessage(message), id);
        jdbc.update("""
                INSERT INTO application.execution_incident_event(incident_id, source_event_key, action, attempt, actor, occurred_at, trace_id, summary, details)
                SELECT id, ?, 'RECURRED', attempt_count, ?, ?, ?, 'Execution recovery failed', ?
                FROM application.execution_incident WHERE id=? AND status<>'RESOLVED'
                """, "recovery-failure:" + UUID.randomUUID(), ExecutionAuditService.safeActor(actor), Timestamp.from(clock.instant()), traceId,
                json(Map.of("errorCode", code)), id);
    }

    @Transactional
    public void recovered(UUID id, String processId, String actor, String traceId, String summary) {
        jdbc.update("UPDATE application.execution_incident SET status='RESOLVED', resolved_at=?, resolved_by=?, recovery_process_instance_id=? WHERE id=?",
                Timestamp.from(clock.instant()), ExecutionAuditService.safeActor(actor), processId, id);
        jdbc.update("""
                INSERT INTO application.execution_incident_event(incident_id, source_event_key, action, attempt, actor,
                    occurred_at, trace_id, summary, details)
                SELECT id, ?, 'RESOLVED', attempt_count, ?, ?, ?, ?, ? FROM application.execution_incident WHERE id=?
                """, "recovery:" + UUID.randomUUID(), ExecutionAuditService.safeActor(actor), Timestamp.from(clock.instant()),
                traceId, summary, json(Map.of("recoveryProcessInstanceId", processId)), id);
    }

    @Transactional
    public void resolveJob(String jobId, String processId) {
        jdbc.query("SELECT id FROM application.execution_incident WHERE job_id=? AND status<>'RESOLVED'",
                (rs, row) -> rs.getObject(1, UUID.class), jobId).forEach(id ->
                recovered(id, processId, "flowable-engine", null, "Workflow job completed successfully after failure"));
    }

    @Transactional
    public void resolveNotification(UUID id, String processId, String deliveryStatus) {
        if (!List.of("SENT", "SUPPRESSED").contains(deliveryStatus)) return;
        var pending = jdbc.queryForList("SELECT id FROM application.execution_incident WHERE id=? AND category='NOTIFICATION' AND status<>'RESOLVED' FOR UPDATE", UUID.class, id);
        if (!pending.isEmpty()) recovered(id, processId, "notification-outcome-reconciler", null,
                "Notification delivery confirmed " + deliveryStatus.toLowerCase() + "; workflow status recalculated.");
    }

    @Transactional
    public void retryQueued(UUID id, String actor, String traceId) {
        jdbc.update("UPDATE application.execution_incident SET status='RETRY_QUEUED' WHERE id=? AND status<>'RESOLVED'", id);
        jdbc.update("""
                INSERT INTO application.execution_incident_event(incident_id, source_event_key, action, attempt,
                    actor, occurred_at, trace_id, summary, details)
                SELECT id, ?, 'RETRY_REQUESTED', attempt_count, ?, ?, ?, 'Workflow job queued for retry', '{}'
                FROM application.execution_incident WHERE id=?
                """, "job-retry:" + UUID.randomUUID(), ExecutionAuditService.safeActor(actor),
                Timestamp.from(clock.instant()), traceId, id);
    }

    @Transactional
    public void resolveTaskIncidents(String processInstanceId, String taskId, String actor, String traceId) {
        List<IncidentState> incidents = jdbc.query("""
                SELECT id, attempt_count, status FROM application.execution_incident
                WHERE process_instance_id=? AND task_id=? AND status='OPEN'
                """, (rs, row) -> new IncidentState(rs.getObject("id", UUID.class),
                rs.getInt("attempt_count"), rs.getString("status")), processInstanceId, taskId);
        Instant now = clock.instant();
        for (IncidentState incident : incidents) {
            jdbc.update("""
                    UPDATE application.execution_incident
                    SET status='RESOLVED', resolved_at=?, resolved_by=? WHERE id=?
                    """, Timestamp.from(now), ExecutionAuditService.safeActor(actor), incident.id());
            jdbc.update("""
                    INSERT INTO application.execution_incident_event(
                        incident_id, source_event_key, action, attempt, actor, occurred_at,
                        trace_id, summary, details)
                    VALUES (?, ?, 'RESOLVED', ?, ?, ?, ?, 'Execution incident resolved by successful retry', '{}')
                    """, incident.id(), ExecutionAuditService.truncate(
                    "resolve:" + incident.id() + ":" + required(traceId, UUID.randomUUID().toString()), 255),
                    incident.attemptCount(), ExecutionAuditService.safeActor(actor), Timestamp.from(now),
                    ExecutionAuditService.blankToNull(traceId));
        }
    }

    @Transactional(readOnly = true)
    public ExecutionIncidentPageResponse forProcesses(List<String> processInstanceIds, int page, int size) {
        return page(" WHERE " + inClause("process_instance_id", processInstanceIds), processInstanceIds, page, size);
    }

    @Transactional(readOnly = true)
    public boolean hasRecordedDeadLetter(String jobId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_incident WHERE job_id=? AND status='DEAD_LETTERED'", Long.class, jobId) > 0;
    }

    @Transactional(readOnly = true)
    public ExecutionIncidentPageResponse global(String status, String severity, String category, int page, int size) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        java.util.ArrayList<Object> args = new java.util.ArrayList<>();
        if (status != null && !status.isBlank()) {
            where.append(" AND status=?");
            args.add(status.toUpperCase());
        }
        if (category != null && !category.isBlank()) {
            where.append(" AND category=?");
            args.add(category.toUpperCase());
        }
        if (severity != null && !severity.isBlank()) {
            where.append(" AND severity=?");
            args.add(severity.toUpperCase());
        }
        return page(where.toString(), args, page, size);
    }

    @Transactional(readOnly = true)
    public ExecutionIncidentDetailResponse detail(UUID id) {
        var display = displayResolver.scope();
        List<ExecutionIncidentResponse> incidents = jdbc.query(INCIDENT_SELECT + " WHERE id=?",
                (rs, row) -> incident(rs, display), id);
        if (incidents.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EXECUTION_INCIDENT_NOT_FOUND",
                    "Execution incident " + id + " was not found");
        }
        List<ExecutionIncidentEventResponse> events = jdbc.query("""
                SELECT id, action, attempt, actor, occurred_at, trace_id, summary, details
                FROM application.execution_incident_event
                WHERE incident_id=? ORDER BY occurred_at DESC, id DESC
                """, (rs, row) -> incidentEvent(rs), id);
        return new ExecutionIncidentDetailResponse(incidents.getFirst(), events);
    }

    @Transactional(readOnly = true)
    public Set<String> rootProcessIdsWithActiveIncidents() {
        return new LinkedHashSet<>(jdbc.query("""
                SELECT DISTINCT root_process_instance_id
                FROM application.execution_incident
                WHERE status <> 'RESOLVED' AND root_process_instance_id IS NOT NULL
                """, (rs, row) -> rs.getString(1)));
    }

    @Transactional(readOnly = true)
    public Map<String, IncidentSummary> activeSummaries(List<String> rootProcessInstanceIds) {
        if (rootProcessInstanceIds.isEmpty()) return Map.of();
        Map<String, IncidentSummary> summaries = new HashMap<>();
        jdbc.query(("""
                SELECT root_process_instance_id, severity
                FROM application.execution_incident
                WHERE status <> 'RESOLVED' AND %s
                """).formatted(inClause("root_process_instance_id", rootProcessInstanceIds)), rs -> {
            String rootId = rs.getString("root_process_instance_id");
            String severity = rs.getString("severity");
            IncidentSummary current = summaries.get(rootId);
            summaries.put(rootId, new IncidentSummary(current == null ? 1 : current.count() + 1,
                    current == null ? severity : higherSeverity(current.highestSeverity(), severity)));
        }, rootProcessInstanceIds.toArray());
        return Map.copyOf(summaries);
    }

    public long timelineEventCount(List<String> processInstanceIds) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM application.execution_incident_event e
                JOIN application.execution_incident i ON i.id=e.incident_id
                WHERE %s
                """.formatted(inClause("i.process_instance_id", processInstanceIds)), Long.class,
                processInstanceIds.toArray());
        return count == null ? 0 : count;
    }

    public List<ExecutionTimelineEventResponse> timelineEvents(List<String> processInstanceIds, int limit) {
        java.util.ArrayList<Object> args = new java.util.ArrayList<>(processInstanceIds);
        args.add(limit);
        return jdbc.query("""
                SELECT e.id, e.action, e.attempt, e.actor, e.occurred_at, e.trace_id,
                    e.summary, e.details, i.process_instance_id, i.workflow_key,
                    i.workflow_version, i.activity_id, i.task_id, i.severity, i.error_code
                FROM application.execution_incident_event e
                JOIN application.execution_incident i ON i.id=e.incident_id
                WHERE %s
                ORDER BY e.occurred_at DESC, e.id DESC LIMIT ?
                """.formatted(inClause("i.process_instance_id", processInstanceIds)), (rs, row) -> new ExecutionTimelineEventResponse(
                "incident-event-" + rs.getLong("id"), "INCIDENT", "INCIDENT_" + rs.getString("action"),
                rs.getString("process_instance_id"), rs.getString("workflow_key"),
                nullableInteger(rs.getObject("workflow_version")), rs.getString("activity_id"),
                rs.getString("task_id"), rs.getString("actor"), rs.getString("severity"),
                rs.getTimestamp("occurred_at").toInstant(), rs.getString("trace_id"), null, null, rs.getString("summary"),
                readJson(rs.getString("details"))), args.toArray());
    }

    private ExecutionIncidentPageResponse page(String where, List<?> args, int page, int size) {
        Object[] countArgs = args.toArray();
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_incident" + where,
                Long.class, countArgs);
        long totalElements = total == null ? 0 : total;
        long offset = Math.multiplyExact((long) page, size);
        java.util.ArrayList<Object> queryArgs = new java.util.ArrayList<>(args);
        queryArgs.add(size);
        queryArgs.add(offset);
        var display = displayResolver.scope();
        List<ExecutionIncidentResponse> items = jdbc.query(INCIDENT_SELECT + where
                        + " ORDER BY last_occurred_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, row) -> incident(rs, display), queryArgs.toArray());
        int totalPages = totalElements == 0 ? 0 : Math.toIntExact(((totalElements - 1) / size) + 1);
        return new ExecutionIncidentPageResponse(items, page, size, totalElements, totalPages,
                page == 0, totalPages == 0 || page >= totalPages - 1);
    }

    private ExecutionIncidentResponse incident(ResultSet rs, IncidentDisplayResolver.Scope display) throws SQLException {
        var activity = display.activity(rs.getObject("workflow_definition_id", UUID.class),
                nullableInteger(rs.getObject("workflow_version")), rs.getString("activity_id"));
        return new ExecutionIncidentResponse(rs.getObject("id", UUID.class),
                rs.getString("root_process_instance_id"), rs.getString("process_instance_id"),
                rs.getObject("workflow_definition_id", UUID.class), rs.getString("workflow_key"),
                nullableInteger(rs.getObject("workflow_version")), rs.getString("business_key"),
                rs.getString("activity_id"), rs.getString("task_id"), rs.getString("job_id"),
                rs.getString("category"), rs.getString("severity"), rs.getString("error_code"),
                rs.getString("safe_message"), rs.getString("exception_class"), rs.getString("status"),
                rs.getInt("attempt_count"), rs.getTimestamp("first_occurred_at").toInstant(),
                rs.getTimestamp("last_occurred_at").toInstant(), rs.getString("last_trace_id"),
                instant(rs.getTimestamp("resolved_at")), rs.getString("resolved_by"),
                display.caseNumber(rs.getString("root_process_instance_id"), rs.getString("process_instance_id"),
                        rs.getString("start_origin"), rs.getString("business_key")), activity.name(), activity.type());
    }

    private ExecutionIncidentEventResponse incidentEvent(ResultSet rs) throws SQLException {
        return new ExecutionIncidentEventResponse(rs.getLong("id"), rs.getString("action"),
                rs.getInt("attempt"), rs.getString("actor"), rs.getTimestamp("occurred_at").toInstant(),
                rs.getString("trace_id"), rs.getString("summary"), readJson(rs.getString("details")));
    }

    private String json(Map<String, ?> details) {
        try {
            return objectMapper.writeValueAsString(details);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize incident details", exception);
        }
    }

    private Map<String, Object> readJson(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored incident details are invalid", exception);
        }
    }

    private static String safeMessage(String message) {
        String value = required(message, "Execution command failed").replace('\r', ' ').replace('\n', ' ');
        return ExecutionAuditService.truncate(value, 500);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static <T> T value(ExecutionContext context, java.util.function.Function<ExecutionContext, T> getter) {
        return context == null ? null : getter.apply(context);
    }

    private static String safe(String value) { return value == null ? "" : value; }
    private static String higherSeverity(String first, String second) {
        return severityRank(second) > severityRank(first) ? second : first;
    }
    private static int severityRank(String severity) {
        return switch (severity) {
            case "CRITICAL" -> 3;
            case "ERROR" -> 2;
            default -> 1;
        };
    }
    private static String required(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
    private static Integer nullableInteger(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }
    private static Instant instant(Timestamp value) { return value == null ? null : value.toInstant(); }

    private static String inClause(String column, List<String> values) {
        if (values.isEmpty()) return "1=0";
        return column + " IN (" + String.join(",", java.util.Collections.nCopies(values.size(), "?")) + ")";
    }

    private record IncidentState(UUID id, int attemptCount, String status) { }

    public record IncidentSummary(long count, String highestSeverity) { }

    private static final String INCIDENT_SELECT = """
            SELECT id, root_process_instance_id, process_instance_id, workflow_definition_id,
                workflow_key, workflow_version, business_key, activity_id, task_id, job_id,
                category, severity, error_code, safe_message, exception_class, status,
                attempt_count, first_occurred_at, last_occurred_at, last_trace_id,
                resolved_at, resolved_by, start_origin
            FROM application.execution_incident
            """;
}
