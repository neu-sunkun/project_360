package com.uobkh.caseapi.casehandling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import java.util.HashSet;
import java.util.Set;

/** Bounded keyset sweep reconciles persisted cases even when no browser is open. */
@Component
@ConditionalOnProperty(name="case.workflow-sync.enabled", havingValue="true", matchIfMissing=true)
public class CaseWorkflowReconciler {
    private static final Logger log = LoggerFactory.getLogger(CaseWorkflowReconciler.class);
    private final JdbcTemplate jdbc;
    private final CaseService cases;
    private final WorkflowServiceClient workflows;
    private long cursor;
    private long errorCursor;
    private int failurePage;

    public CaseWorkflowReconciler(JdbcTemplate jdbc, CaseService cases, WorkflowServiceClient workflows) {
        this.jdbc = jdbc; this.cases = cases; this.workflows = workflows;
    }

    @Scheduled(fixedDelayString="${case.workflow-sync.delay-ms:60000}", initialDelayString="${case.workflow-sync.delay-ms:60000}")
    public void reconcile() {
        Set<Long> visited = new HashSet<>();
        // Prioritize authoritative failures, including old cases, without scanning every active execution.
        try {
            var failures = workflows.failedCaseExecutions(failurePage);
            failurePage = failurePage + 1 < failures.totalPages() ? failurePage + 1 : 0;
            if (failures.items() != null) for (var failure : failures.items()) {
                if (!"CASE".equals(failure.origin()) || failure.processInstanceId() == null
                        || failure.originReference() == null || !failure.originReference().matches("[1-9][0-9]{0,17}")) continue;
                long id = Long.parseLong(failure.originReference());
                try {
                    var current = cases.get(id);
                    // An old association must not project an incident onto a replacement execution.
                    if (failure.processInstanceId().equals(current.workflow().workflowInstanceId())) sync(id, visited);
                } catch (RuntimeException unavailable) { log.warn("Could not reconcile failed workflow for case {}; a later sweep will retry", id); }
            }
        } catch (RuntimeException unavailable) { log.warn("Could not read failed Case executions; a later sweep will retry"); }
        // Successful recoveries disappear from the failed feed; revisit stored errors separately.
        var errors = jdbc.query("""
                SELECT c.id FROM business_case c
                JOIN case_workflow w ON w.id=(SELECT MAX(latest.id) FROM case_workflow latest WHERE latest.case_id=c.id)
                WHERE c.id>? AND w.workflow_instance_id IS NOT NULL
                  AND (w.workflow_status='FAILED' OR w.last_error IS NOT NULL)
                ORDER BY c.id LIMIT 5
                """, (rs, row) -> rs.getLong(1), errorCursor);
        for (long id : errors) { sync(id, visited); errorCursor = id; }
        if (errors.isEmpty()) errorCursor = 0;
        var ids = jdbc.query("""
                SELECT c.id FROM business_case c
                JOIN case_workflow w ON w.id=(SELECT MAX(latest.id) FROM case_workflow latest WHERE latest.case_id=c.id)
                WHERE c.id>? AND w.workflow_instance_id IS NOT NULL
                  AND (w.workflow_status IN ('RUNNING', 'SUSPENDED', 'FAILED') OR w.last_error IS NOT NULL)
                ORDER BY c.id LIMIT 10
                """, (rs, row) -> rs.getLong(1), cursor);
        if (ids.isEmpty()) { cursor = 0; return; }
        for (long id : ids) {
            sync(id, visited);
            cursor = id;
        }
    }

    private void sync(long id, Set<Long> visited) {
        if (!visited.add(id)) return;
        try { cases.synchronizeWorkflow(id, "workflow-status-reconciler"); }
        catch (RuntimeException unavailable) { log.warn("Could not reconcile workflow status for case {}; a later sweep will retry", id); }
    }
}
