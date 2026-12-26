package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.workflow.WorkflowServiceClient.CurrentActivitySnapshot;
import com.uobkh.caseapi.workflow.WorkflowServiceClient.TaskSnapshot;
import com.uobkh.caseapi.workflow.WorkflowServiceClient.WorkflowRuntime;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowStateProjectionTest {
    @Test void projectsWorkflowErrorWithoutReplacingBusinessApprovalStateAndClearsAfterSuccess() {
        var task = new TaskSnapshot("task", "Approval", "approval", "child", "user", List.of());
        var failed = new WorkflowRuntime("FAILED", List.of(), List.of(task), Map.of(), "Reminder failed", "RETRY_QUEUED", "WAITING");
        var error = WorkflowStateProjection.from("PENDING_APPROVAL", failed);
        assertThat(error.businessStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(error.workflowStatus()).isEqualTo("FAILED");
        assertThat(error.lastError()).isEqualTo("Retry queued. Reminder failed");
        var recovered = WorkflowStateProjection.from(error.businessStatus(), new WorkflowRuntime("WAITING", List.of(), List.of(task), Map.of()));
        assertThat(recovered.businessStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(recovered.workflowStatus()).isEqualTo("RUNNING");
        assertThat(recovered.lastError()).isNull();
    }

    @Test void retainsErrorEvenWhenEngineCompletedUntilAllIncidentsAreResolved() {
        var failed = new WorkflowRuntime("FAILED", List.of(), List.of(), Map.of("approved", true), "Unresolved command", "OPEN", "COMPLETED");
        var projection = WorkflowStateProjection.from("APPROVED", failed);
        assertThat(projection.businessStatus()).isEqualTo("COMPLETED");
        assertThat(projection.workflowStatus()).isEqualTo("FAILED");
        assertThat(projection.lastError()).isEqualTo("Unresolved command");
        assertThat(projection.currentStep()).isEqualTo("Needs attention");
        var delivered = WorkflowStateProjection.from(projection.businessStatus(),
                new WorkflowRuntime("COMPLETED", List.of(), List.of(), Map.of("approved", true)));
        assertThat(delivered.workflowStatus()).isEqualTo("COMPLETED");
        assertThat(delivered.lastError()).isNull();
    }
    @Test void aReturnedCaseStaysReturnedWhenItsProcessEnds() {
        var running = WorkflowStateProjection.from("RETURNED", new WorkflowRuntime("RUNNING", List.of(), List.of(), Map.of()));
        assertThat(running.businessStatus()).isEqualTo("RETURNED");
        var ended = WorkflowStateProjection.from("RETURNED",
                new WorkflowRuntime("COMPLETED", List.of(), List.of(), Map.of("approved", false)));
        assertThat(ended.businessStatus()).isEqualTo("COMPLETED");
        assertThat(ended.workflowStatus()).isEqualTo("COMPLETED");
        assertThat(ended.currentStep()).isEqualTo("COMPLETED");
        // Any other finished case keeps today's mapping.
        assertThat(WorkflowStateProjection.from("IN_PROGRESS",
                new WorkflowRuntime("COMPLETED", List.of(), List.of(), Map.of())).businessStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void generalWorkRemainsInProgressWithoutApprovalStatus() {
        WorkflowRuntime runtime = new WorkflowRuntime("WAITING", List.of(), List.of(
                new TaskSnapshot("task", "Review documents", "review", "process", "user", List.of(), "REVIEW")), Map.of());
        var result = WorkflowStateProjection.from("SUBMITTED", runtime);
        assertThat(result.businessStatus()).isEqualTo("IN_PROGRESS");
        assertThat(result.currentStep()).isEqualTo("Review documents");
    }

    @Test
    void activeUserTaskProjectsPendingApprovalWithRunningWorkflowAndApproverStep() {
        WorkflowRuntime runtime = new WorkflowRuntime("WAITING", List.of(), List.of(
                new TaskSnapshot("task-1", "Manager Approval", "approvalTask", "process-1",
                        null, List.of("MANAGERS"))), Map.of());

        var result = WorkflowStateProjection.from("IN_PROGRESS", runtime);

        assertThat(result.businessStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(result.workflowStatus()).isEqualTo("RUNNING");
        assertThat(result.currentStep()).isEqualTo("Manager Approval");
    }

    @Test
    void approvedWorkflowContinuesWithApprovedStatus() {
        WorkflowRuntime runtime = new WorkflowRuntime("RUNNING",
                List.of(new CurrentActivitySnapshot("recordOutcome", "Record outcome", "SERVICE_TASK")),
                List.of(), Map.of("approved", true));

        var result = WorkflowStateProjection.from("PENDING_APPROVAL", runtime);

        assertThat(result.businessStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(result.workflowStatus()).isEqualTo("RUNNING");
        assertThat(result.currentStep()).isEqualTo("Record outcome");
    }

    @Test
    void rejectedCompletedWorkflowProjectsRejectedStatus() {
        WorkflowRuntime runtime = new WorkflowRuntime("COMPLETED", List.of(), List.of(),
                Map.of("approved", false));

        var result = WorkflowStateProjection.from("PENDING_APPROVAL", runtime);

        assertThat(result.businessStatus()).isEqualTo("COMPLETED");
        assertThat(result.workflowStatus()).isEqualTo("COMPLETED");
        assertThat(result.currentStep()).isEqualTo("COMPLETED");
    }
}
