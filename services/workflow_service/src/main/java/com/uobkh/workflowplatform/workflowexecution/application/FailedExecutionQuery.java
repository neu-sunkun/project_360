package com.uobkh.workflowplatform.workflowexecution.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionOrigin;
import com.uobkh.workflowplatform.workflowexecution.api.ExecutionSummaryResponse;
import org.flowable.engine.ManagementService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Application incidents supplement native history when a failed start was rolled back. */
@Component
public class FailedExecutionQuery {
    private final JdbcTemplate jdbc;
    private final ManagementService management;
    public FailedExecutionQuery(JdbcTemplate jdbc, ManagementService management) { this.jdbc = jdbc; this.management = management; }

    public StartPage starts(String workflowKey, String businessKey, String status, ExecutionOrigin origin, Instant from, Instant to, int limit) {
        return starts(workflowKey, businessKey, status, origin, from, to, null, limit);
    }

    public StartPage starts(String workflowKey, String businessKey, String status, ExecutionOrigin origin,
                            Instant from, Instant to, UUID incidentId, int limit) {
        if (status != null && !status.isBlank() && !"FAILED".equalsIgnoreCase(status)) return new StartPage(List.of(), 0);
        StringBuilder where = new StringBuilder(" WHERE i.category='PROCESS_START' AND i.process_instance_id IS NULL AND i.status<>'RESOLVED'");
        List<Object> args = new ArrayList<>();
        if (incidentId != null) { where.append(" AND i.id=?"); args.add(incidentId); }
        if (workflowKey != null && !workflowKey.isBlank()) { where.append(" AND i.workflow_key=?"); args.add(workflowKey.trim()); }
        if (businessKey != null && !businessKey.isBlank()) {
            where.append(" AND LOWER(i.business_key) LIKE ? ESCAPE '!'");
            args.add("%" + businessKey.trim().toLowerCase(java.util.Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        if (origin != null) { where.append(" AND i.start_origin=?"); args.add(origin.name()); }
        if (from != null) { where.append(" AND i.last_occurred_at>=?"); args.add(Timestamp.from(from)); }
        if (to != null) { where.append(" AND i.last_occurred_at<?"); args.add(Timestamp.from(to)); }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_incident i" + where, Long.class, args.toArray());
        args.add(limit);
        var items = jdbc.query("""
                SELECT i.*, d.name workflow_name FROM application.execution_incident i
                LEFT JOIN application.workflow_definition d ON d.id=i.workflow_definition_id
                """ + where + " ORDER BY i.last_occurred_at DESC, i.id DESC LIMIT ?", (rs, row) -> {
            String startOrigin = rs.getString("start_origin");
            return new ExecutionSummaryResponse(null, rs.getString("workflow_definition_id"), rs.getString("workflow_key"),
                    rs.getString("workflow_name") == null ? rs.getString("workflow_key") : rs.getString("workflow_name"),
                    rs.getInt("workflow_version"), rs.getString("business_key"), startOrigin == null ? "UNKNOWN" : startOrigin,
                    rs.getString("start_origin_reference"), "FAILED", "Start failed", rs.getTimestamp("last_occurred_at").toInstant(),
                    null, null, 1, rs.getString("severity"), rs.getString("id"), rs.getString("safe_message"),
                    "CASE".equals(startOrigin) ? "CASE_START" : startOrigin == null ? "LEGACY_START" : "START", rs.getString("status"));
        }, args.toArray());
        return new StartPage(items, total);
    }

    public Failure forRoot(String rootId) {
        var items = jdbc.query("""
                SELECT i.id, i.safe_message, i.job_id, i.status, i.category, o.delivery_recovery_action
                FROM application.execution_incident i LEFT JOIN application.notification_outbox o ON o.delivery_incident_id=i.id
                WHERE i.root_process_instance_id=? AND i.status<>'RESOLVED'
                ORDER BY CASE WHEN i.category='DEAD_LETTER_JOB' THEN 0 WHEN i.category='NOTIFICATION' THEN 2 ELSE 1 END,
                    i.last_occurred_at DESC, i.id DESC LIMIT 1
                """, (rs, row) -> new Failure(rs.getObject("id", UUID.class), rs.getString("safe_message"),
                    "NOTIFICATION".equals(rs.getString("category")) ? (rs.getString("delivery_recovery_action") == null ? "NOTIFICATION_DELIVERY" : rs.getString("delivery_recovery_action")) : rs.getString("job_id"), rs.getString("status")), rootId);
        if (items.isEmpty()) return null;
        var item = items.getFirst();
        if ("NOTIFICATION_DLQ".equals(item.action()) || "NOTIFICATION_DELIVERY".equals(item.action())) return item;
        boolean restartable = item.action() != null && management.createDeadLetterJobQuery().jobId(item.action()).count() > 0;
        return new Failure(item.id(), item.message(), restartable ? "JOB" : "TASK_OR_RUNNING_JOB", item.status());
    }

    /** A rolled-back start has no engine ID; its persisted incident ID remains its exact reference. */
    public String rootForIncident(UUID id) {
        var roots = jdbc.query("""
                SELECT COALESCE(recovery_process_instance_id, root_process_instance_id, process_instance_id)
                FROM application.execution_incident WHERE id=?
                """, (rs, row) -> rs.getString(1), id);
        if (roots.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND,
                "EXECUTION_INCIDENT_NOT_FOUND", "Execution incident was not found");
        return roots.getFirst();
    }

    public RecoveryContext lock(UUID id) {
        var items = jdbc.query("SELECT * FROM application.execution_incident WHERE id=? FOR UPDATE", (rs, row) ->
                new RecoveryContext(id, rs.getString("status"), rs.getString("category"), rs.getString("workflow_key"),
                        rs.getInt("workflow_version"), rs.getString("business_key"), rs.getString("start_origin"),
                        rs.getString("start_origin_reference"), rs.getString("process_instance_id"), rs.getString("root_process_instance_id"),
                        rs.getString("job_id"), rs.getString("recovery_process_instance_id")), id);
        if (items.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "EXECUTION_FAILURE_NOT_FOUND", "Execution failure was not found");
        return items.getFirst();
    }

    public record Failure(UUID id, String message, String action, String status) { }
    public record StartPage(List<ExecutionSummaryResponse> items, long total) { }
    public record RecoveryContext(UUID id, String status, String category, String workflowKey, int version, String businessKey,
                                  String origin, String originReference, String processId, String rootId, String jobId, String recoveredProcessId) { }
}
