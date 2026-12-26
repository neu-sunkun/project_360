package com.uobkh.workflowplatform.workflowexecution.application;

import com.uobkh.workflowplatform.common.api.ApiException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ManagementService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** Paged recovery records; native Flowable APIs determine whether the job can be resumed. */
@Service
public class DeadLetterJobQuery {
    private final JdbcTemplate jdbc;
    private final ManagementService management;
    private final RuntimeService runtime;
    private final HistoryService history;
    private final RepositoryService repository;

    public DeadLetterJobQuery(JdbcTemplate jdbc, ManagementService management, RuntimeService runtime,
                             HistoryService history, RepositoryService repository) {
        this.jdbc = jdbc; this.management = management; this.runtime = runtime;
        this.history = history; this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Page list(String status, int page, int size) {
        if (!List.of("ACTIVE", "ALL", "RESOLVED").contains(status))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DLQ_STATUS", "status must be ACTIVE, ALL or RESOLVED");
        // Event membership preserves the record when a subsequent failed attempt becomes ASYNC_JOB.
        String where = " WHERE EXISTS (SELECT 1 FROM application.execution_incident_event e WHERE e.incident_id=i.id AND e.action='DEAD_LETTERED')";
        if ("ACTIVE".equals(status)) where += " AND i.status<>'RESOLVED'";
        if ("RESOLVED".equals(status)) where += " AND i.status='RESOLVED'";
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM application.execution_incident i" + where, Long.class);
        List<Item> items = jdbc.query("""
                SELECT i.*, d.name workflow_name FROM application.execution_incident i
                LEFT JOIN application.workflow_definition d ON d.id=i.workflow_definition_id
                """ + where + " ORDER BY i.last_occurred_at DESC, i.id DESC LIMIT ? OFFSET ?", (rs, row) -> {
            String processId = rs.getString("process_instance_id");
            String rootId = rs.getString("root_process_instance_id");
            var root = rootId == null ? null : history.createHistoricProcessInstanceQuery().processInstanceId(rootId).singleResult();
            var process = processId == null ? null : runtime.createProcessInstanceQuery().processInstanceId(processId).singleResult();
            var job = management.createDeadLetterJobQuery().jobId(rs.getString("job_id")).singleResult();
            String state = rs.getString("status");
            String recovery = "RESOLVED".equals(state) ? "RESOLVED" : job != null ? "AWAITING_RETRY"
                    : "RETRY_QUEUED".equals(state) ? "RETRY_QUEUED" : "UNAVAILABLE";
            String step = rs.getString("activity_id");
            var recorded = processId == null ? null : history.createHistoricProcessInstanceQuery().processInstanceId(processId).singleResult();
            if (recorded != null && step != null) {
                var element = repository.getBpmnModel(recorded.getProcessDefinitionId()).getFlowElement(step);
                if (element != null && element.getName() != null && !element.getName().isBlank()) step = element.getName();
            }
            return new Item(rs.getString("id"), rootId, processId, rs.getString("workflow_definition_id"),
                    rs.getString("workflow_name"), rs.getString("workflow_key"), rs.getInt("workflow_version"),
                    root == null ? rs.getString("business_key") : root.getBusinessKey(),
                    root == null ? "UNKNOWN" : root.getReferenceType(), root == null ? null : root.getReferenceId(),
                    step, rs.getString("safe_message"), rs.getInt("attempt_count"),
                    rs.getTimestamp("last_occurred_at").toInstant(), rs.getTimestamp("resolved_at") == null ? null
                    : rs.getTimestamp("resolved_at").toInstant(), recovery,
                    !"RESOLVED".equals(state) && job != null && process != null && !process.isSuspended());
        }, size, (long) page * size);
        return new Page(List.copyOf(items), page, size, total, (int) ((total + size - 1) / size));
    }

    public record Page(List<Item> items, int page, int size, long totalElements, int totalPages) { }
    public record Item(String failureId, String rootProcessInstanceId, String processInstanceId,
                       String workflowDefinitionId, String workflowName, String workflowKey, int workflowVersion,
                       String businessKey, String origin, String originReference, String failedStep,
                       String failureMessage, int failureCount, Instant lastOccurredAt, Instant resolvedAt,
                       String recoveryStatus, boolean canRetry) { }
}
