package com.uobkh.workflowplatform.externaltask;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

/** The external-task contracts: contracts/messaging/workflow.task.v1 and workflow.task-result.v1. */
public final class ExternalTaskMessages {
    public static final String REQUEST_TYPE = "workflow.task.v1";
    public static final String RESULT_TYPE = "workflow.task-result.v1";
    /** The work is done and its variables are set before the process continues. */
    public static final String COMPLETED = "COMPLETED";
    /** The worker cannot do the work and retrying will not help: the step keeps waiting and an operator decides. */
    public static final String FAILED = "FAILED";

    private ExternalTaskMessages() { }

    /**
     * {@code taskId} is the waiting Flowable execution, which the result triggers. Flowable reuses an execution when a
     * process loops back to a step, so {@code requestId} identifies this request: a reply naming another is stale.
     */
    public record TaskRequest(String requestId, String taskId, String topic, String processInstanceId,
                              String rootProcessInstanceId, String businessKey, String caseId, String caseNumber,
                              Map<String, Object> variables, String requestedAt) { }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record TaskResult(String requestId, String taskId, String topic, String outcome,
                             Map<String, Object> variables, String completedAt, String errorCode, String errorMessage) {
        public TaskResult {
            variables = variables == null ? Map.of() : variables;
        }

        public TaskResult(String requestId, String taskId, String topic, String outcome,
                          Map<String, Object> variables, String completedAt) {
            this(requestId, taskId, topic, outcome, variables, completedAt, null, null);
        }
    }
}
