package com.uobkh.workflowplatform.executionhistory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.executionhistory.api.ExecutionTimelineEventResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Map;

@Service
public class ExecutionAuditService {
    public static final String VERIFIED_PUBLISHED_TEST = "VERIFIED_PUBLISHED_TEST";

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.live.WorkflowChanges changes;

    public ExecutionAuditService(JdbcTemplate jdbc, ObjectMapper objectMapper, Clock clock) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public void record(ExecutionContext context, String eventType, String activityId, String taskId,
                       String actor, String source, String outcome, String traceId,
                       String summary, Map<String, ?> details) {
        jdbc.update("""
                INSERT INTO application.execution_audit_event(
                    root_process_instance_id, process_instance_id, workflow_definition_id,
                    workflow_key, workflow_version, business_key, event_type, activity_id,
                    task_id, actor, source, outcome, occurred_at, trace_id, summary, details)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, context.rootProcessInstanceId(), context.processInstanceId(), context.workflowDefinitionId(),
                context.workflowKey(), context.workflowVersion(), context.businessKey(), eventType,
                activityId, taskId, safeActor(actor), source, outcome, Timestamp.from(clock.instant()),
                blankToNull(traceId), summary, json(details));
        if(changes!=null)changes.capture(eventType,context.rootProcessInstanceId(),actor,null);
    }

    /** Test authority comes from the immutable start event, never process variables. */
    public boolean startedBy(String process, String actor) {
        return actor.equals(starter(process));
    }

    public String starter(String process) {
        var actors=jdbc.queryForList("SELECT DISTINCT actor FROM application.execution_audit_event WHERE process_instance_id=? AND event_type='PROCESS_STARTED'", String.class, process);
        return actors.size()==1 ? actors.getFirst() : null;
    }

    public boolean startedByVerifiedPublisher(String process, String actor) {
        var actors = jdbc.queryForList("""
                SELECT DISTINCT actor FROM application.execution_audit_event
                WHERE process_instance_id=? AND event_type='PROCESS_STARTED' AND source=?
                """, String.class, process, VERIFIED_PUBLISHED_TEST);
        return actors.size() == 1 && actor.equals(actors.getFirst());
    }

    public long count(List<String> processInstanceIds) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_audit_event WHERE "
                + inClause(processInstanceIds), Long.class, processInstanceIds.toArray());
        return count == null ? 0 : count;
    }

    public List<ExecutionTimelineEventResponse> timeline(List<String> processInstanceIds, int limit) {
        java.util.ArrayList<Object> args = new java.util.ArrayList<>(processInstanceIds);
        args.add(limit);
        return jdbc.query(("""
                SELECT id, process_instance_id, workflow_key, workflow_version, event_type,
                    activity_id, task_id, actor, outcome, occurred_at, trace_id, summary, details
                FROM application.execution_audit_event
                WHERE %s
                ORDER BY occurred_at DESC, id DESC
                LIMIT ?
                """).formatted(inClause(processInstanceIds)), (rs, row) -> new ExecutionTimelineEventResponse(
                "audit-" + rs.getLong("id"), "AUDIT", rs.getString("event_type"),
                rs.getString("process_instance_id"), rs.getString("workflow_key"),
                rs.getInt("workflow_version"), rs.getString("activity_id"), rs.getString("task_id"),
                rs.getString("actor"), rs.getString("outcome"), rs.getTimestamp("occurred_at").toInstant(),
                rs.getString("trace_id"), null, null, rs.getString("summary"), readJson(rs.getString("details"))),
                args.toArray());
    }

    private String json(Map<String, ?> details) {
        try {
            return objectMapper.writeValueAsString(details == null ? Map.of() : details);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize execution audit details", exception);
        }
    }

    private Map<String, Object> readJson(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored execution audit details are invalid", exception);
        }
    }

    static String safeActor(String actor) {
        return actor == null || actor.isBlank() ? "system" : truncate(actor, 120);
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    static String truncate(String value, int length) {
        if (value == null || value.length() <= length) return value;
        return value.substring(0, length);
    }

    private static String inClause(List<String> processInstanceIds) {
        if (processInstanceIds.isEmpty()) return "1=0";
        return "process_instance_id IN (" + String.join(",", java.util.Collections.nCopies(
                processInstanceIds.size(), "?")) + ")";
    }
}
