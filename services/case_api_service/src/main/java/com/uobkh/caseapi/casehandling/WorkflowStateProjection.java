package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.workflow.WorkflowServiceClient.CurrentActivitySnapshot;
import com.uobkh.caseapi.workflow.WorkflowServiceClient.TaskSnapshot;
import com.uobkh.caseapi.workflow.WorkflowServiceClient.WorkflowRuntime;

import java.util.List;

final class WorkflowStateProjection {
    private WorkflowStateProjection() { }

    static Projection from(String currentBusinessStatus, WorkflowRuntime runtime) {
        return from(currentBusinessStatus, runtime, LifecyclePolicy.defaults());
    }

    static Projection from(String currentBusinessStatus, WorkflowRuntime runtime, LifecyclePolicy policy) {
        boolean completed = "COMPLETED".equalsIgnoreCase(runtime.engineStatus() == null ? runtime.status() : runtime.engineStatus());
        boolean waitingForApproval = runtime.activeTasks().stream().anyMatch(task -> task.completionAction() == null || "APPROVAL".equals(task.completionAction()));
        String businessStatus;
        if (completed) {
            businessStatus = policy.terminal().contains(currentBusinessStatus) ? currentBusinessStatus : policy.completion();
        } else if (waitingForApproval) {
            businessStatus = policy.allowed().contains(currentBusinessStatus) && !policy.terminal().contains(currentBusinessStatus)
                    && !"SUBMITTED".equals(currentBusinessStatus) && !"IN_PROGRESS".equals(currentBusinessStatus)
                    ? currentBusinessStatus : policy.approval();
        } else if (!runtime.activeTasks().isEmpty()) {
            businessStatus = policy.allowed().contains(currentBusinessStatus) && !policy.terminal().contains(currentBusinessStatus)
                    && !"SUBMITTED".equals(currentBusinessStatus) ? currentBusinessStatus : policy.inProgress();
        } else {
            businessStatus = currentBusinessStatus;
        }

        String workflowStatus = "FAILED".equals(runtime.status()) ? "FAILED" : completed ? "COMPLETED"
                : "SUSPENDED".equals(runtime.status()) ? "SUSPENDED" : "RUNNING";
        String currentStep = !runtime.activeTasks().isEmpty() ? taskNames(runtime.activeTasks())
                : activityNames(runtime.currentActivities());
        if (completed) {
            currentStep = "FAILED".equals(workflowStatus) ? "Needs attention" : businessStatus;
        }
        String error = "FAILED".equals(workflowStatus)
                ? ("RETRY_QUEUED".equals(runtime.recoveryStatus()) ? "Retry queued. " : "")
                    + (runtime.failureMessage() == null ? "Workflow needs attention." : runtime.failureMessage()) : null;
        return new Projection(businessStatus, workflowStatus, currentStep, error);
    }

    private static String taskNames(List<TaskSnapshot> tasks) {
        return abbreviate(tasks.stream()
                .map(task -> value(task.name(), task.taskDefinitionKey()))
                .distinct().reduce((left, right) -> left + ", " + right).orElse("Approval"));
    }

    private static String activityNames(List<CurrentActivitySnapshot> activities) {
        return abbreviate(activities.stream()
                .map(activity -> value(activity.activityName(), activity.activityId()))
                .distinct().reduce((left, right) -> left + ", " + right).orElse(null));
    }

    private static String value(String preferred, String fallback) {
        return preferred == null || preferred.isBlank() ? fallback : preferred;
    }

    private static String abbreviate(String value) {
        if (value == null || value.length() <= 160) return value;
        return value.substring(0, 157) + "...";
    }

    record Projection(String businessStatus, String workflowStatus, String currentStep, String lastError) { }
}
