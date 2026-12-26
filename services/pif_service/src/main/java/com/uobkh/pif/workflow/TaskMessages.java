package com.uobkh.pif.workflow;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.Map;

/** The external-task contract with Workflow Service (flowable-engine contracts/messaging). */
public final class TaskMessages {
    private TaskMessages() { }

    /**
     * {@code workflow.task.v1}. {@code taskId} is the waiting Flowable execution and is what the result triggers;
     * {@code requestId} is unique per request, so it is the idempotency key.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaskRequest(String requestId, String taskId, String topic, String processInstanceId,
                              String rootProcessInstanceId, String businessKey, String caseId, String caseNumber,
                              Map<String, Object> variables, Instant requestedAt) {
        public TaskRequest {
            variables = variables == null ? Map.of() : variables;
        }
    }

    /**
     * {@code workflow.task-result.v1}. COMPLETED: the variables are set on the process before it continues. FAILED:
     * this service cannot do the work and retrying will not help; {@code errorCode} is shown to operators in the
     * workflow incident, {@code errorMessage} (at most 500 characters, no client data) is kept with it.
     */
    public record TaskResult(String requestId, String taskId, String topic, String outcome,
                             Map<String, Object> variables, Instant completedAt, String errorCode, String errorMessage) {
        public static final String COMPLETED = "COMPLETED";
        public static final String FAILED = "FAILED";

        public static TaskResult completed(TaskRequest request, Map<String, Object> variables, Instant now) {
            return new TaskResult(request.requestId(), request.taskId(), request.topic(), COMPLETED, variables, now,
                    null, null);
        }

        public static TaskResult failed(TaskRequest request, String errorCode, String errorMessage, Instant now) {
            String message = errorMessage == null || errorMessage.length() <= 500 ? errorMessage : errorMessage.substring(0, 500);
            return new TaskResult(request.requestId(), request.taskId(), request.topic(), FAILED, Map.of(), now,
                    errorCode, message);
        }
    }
}
