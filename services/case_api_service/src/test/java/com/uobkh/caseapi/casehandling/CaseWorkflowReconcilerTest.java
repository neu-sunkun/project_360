package com.uobkh.caseapi.casehandling;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import java.util.List;
import java.time.Instant;
import java.util.Map;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CaseWorkflowReconcilerTest {
    @Test @SuppressWarnings("unchecked")
    void sweepsBoundedPagesAndContinuesAfterUnavailableWorkflow() {
        var jdbc = mock(JdbcTemplate.class);
        var cases = mock(CaseService.class);
        var workflows = mock(WorkflowServiceClient.class);
        when(workflows.failedCaseExecutions(anyInt())).thenReturn(new WorkflowServiceClient.FailedCasePage(List.of(), 0));
        when(jdbc.query(contains("LIMIT 5"), any(RowMapper.class), anyLong())).thenReturn(List.of());
        when(jdbc.query(contains("LIMIT 10"), any(RowMapper.class), eq(0L))).thenReturn(List.of(1L, 2L));
        when(jdbc.query(contains("LIMIT 10"), any(RowMapper.class), eq(2L))).thenReturn(List.of());
        when(cases.synchronizeWorkflow(1L, "workflow-status-reconciler")).thenThrow(new RuntimeException("unavailable"));
        var reconciler = new CaseWorkflowReconciler(jdbc, cases, workflows);
        reconciler.reconcile(); reconciler.reconcile(); reconciler.reconcile();
        verify(cases, times(2)).synchronizeWorkflow(2L, "workflow-status-reconciler");
        verify(jdbc, times(2)).query(contains("ORDER BY c.id LIMIT 10"), any(RowMapper.class), eq(0L));
        verify(jdbc, times(2)).query(contains("w.workflow_status IN ('RUNNING', 'SUSPENDED', 'FAILED') OR w.last_error IS NOT NULL"),
                any(RowMapper.class), eq(0L));
    }

    @Test @SuppressWarnings("unchecked")
    void prioritizesAuthoritativeFailuresAndStoredErrorsWithoutUsingOldAssociations() {
        var jdbc = mock(JdbcTemplate.class);
        var cases = mock(CaseService.class);
        var workflows = mock(WorkflowServiceClient.class);
        when(workflows.failedCaseExecutions(0)).thenReturn(new WorkflowServiceClient.FailedCasePage(List.of(
                new WorkflowServiceClient.FailedCaseExecution("current", "CASE", "7000"),
                new WorkflowServiceClient.FailedCaseExecution("old", "CASE", "7001"),
                new WorkflowServiceClient.FailedCaseExecution(null, "CASE", "7002")), 2));
        when(workflows.failedCaseExecutions(1)).thenReturn(new WorkflowServiceClient.FailedCasePage(List.of(), 2));
        for (long id : List.of(7000L, 7001L)) {
            when(cases.get(id)).thenReturn(new CaseDtos.CaseResponse(id, "CA-"+id, 1, "CONTRACT", "Contract", 1, 1,
                    "IN_PROGRESS", "Work", Map.of(), new CaseDtos.WorkflowAssociationResponse("flow", 1, "current", "RUNNING", null, Instant.EPOCH), "test", Instant.EPOCH, Instant.EPOCH));
        }
        when(jdbc.query(contains("LIMIT 5"), any(RowMapper.class), eq(0L))).thenReturn(List.of(7000L, 7003L));
        when(jdbc.query(contains("LIMIT 5"), any(RowMapper.class), eq(7003L))).thenReturn(List.of());
        when(jdbc.query(contains("LIMIT 10"), any(RowMapper.class), anyLong())).thenReturn(List.of());
        var reconciler = new CaseWorkflowReconciler(jdbc, cases, workflows);
        reconciler.reconcile(); reconciler.reconcile();
        verify(cases).synchronizeWorkflow(7000L, "workflow-status-reconciler");
        verify(cases).synchronizeWorkflow(7003L, "workflow-status-reconciler");
        verify(cases, never()).synchronizeWorkflow(eq(7001L), anyString());
        verify(workflows).failedCaseExecutions(1);
    }
}
