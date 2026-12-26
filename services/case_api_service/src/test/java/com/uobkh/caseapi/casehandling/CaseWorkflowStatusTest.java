package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CaseWorkflowStatusTest {
    @Test @SuppressWarnings("unchecked")
    void persistsWorkflowErrorAndClearsItOnSuccessfulSynchronization() {
        var jdbc = mock(JdbcTemplate.class);
        var workflows = mock(WorkflowServiceClient.class);
        var transactions = mock(TransactionTemplate.class);
        doAnswer(call -> { ((Consumer<TransactionStatus>) call.getArgument(0)).accept(mock(TransactionStatus.class)); return null; })
                .when(transactions).executeWithoutResult(any());
        Instant now = Instant.parse("2026-10-06T00:00:00Z");
        var current = new CaseDtos.CaseResponse(7, "CA-7", 1, "CONTRACT", "Contract", 1, 1,
                "IN_PROGRESS", "Work", Map.of(), new CaseDtos.WorkflowAssociationResponse("flow", 1, "process", "RUNNING", null, now), "test", now, now);
        var cases = spy(new CaseService(jdbc, null, workflows, null, Clock.systemUTC(), transactions));
        doReturn(current).when(cases).get(7L);
        when(jdbc.queryForObject(anyString(), any(RowMapper.class), eq(7L))).thenReturn(now);
        when(workflows.runtime("process")).thenReturn(new WorkflowServiceClient.WorkflowRuntime("FAILED", List.of(), List.of(), Map.of(), "Reminder failed", "DEAD_LETTERED", "WAITING"));
        cases.synchronizeWorkflow(7, "test");
        verify(jdbc).update(contains("UPDATE case_workflow SET"), eq("FAILED"), eq("Reminder failed"), eq("FAILED"), any(Timestamp.class), any(Timestamp.class), eq(7L));
        var failed = new CaseDtos.CaseResponse(7, "CA-7", 1, "CONTRACT", "Contract", 1, 1,
                "IN_PROGRESS", null, Map.of(), new CaseDtos.WorkflowAssociationResponse("flow", 1, "process", "FAILED", "Reminder failed", now), "test", now, now);
        doReturn(failed).when(cases).get(7L);
        when(workflows.runtime("process")).thenReturn(new WorkflowServiceClient.WorkflowRuntime("WAITING", List.of(), List.of(), Map.of()));
        cases.synchronizeWorkflow(7, "test");
        verify(jdbc).update(contains("UPDATE case_workflow SET"), eq("RUNNING"), isNull(), eq("RUNNING"), any(Timestamp.class), any(Timestamp.class), eq(7L));
    }
}
