package com.uobkh.workflowplatform.externaltask;

import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.Execution;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Applies a {@code workflow.task-result.v1} to the EXTERNAL_TASK step waiting for it: the result's variables are set on
 * the process and the step continues. A result that is not for the request the step is waiting for right now, because
 * the step already continued, the process ended or looped back with a new request, is stale and changes nothing, so a
 * duplicate or late reply is harmless.
 */
@Service
public class ExternalTaskResults {
    public enum Applied { CONTINUED, FAILED, STALE }

    /** A result that can never apply: rejected to the dead-letter queue rather than retried. */
    public static class InvalidResultException extends RuntimeException {
        public InvalidResultException(String message) {
            super(message);
        }
    }

    private static final Pattern VARIABLE_NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");
    private static final int MAX_VARIABLES = 50;
    private static final int MAX_TEXT = 4000;
    private static final Pattern ERROR_CODE = Pattern.compile("^[A-Z][A-Z0-9_]{0,63}$");
    private static final int MAX_ERROR_MESSAGE = 500;

    private final RuntimeService runtimeService;
    private final RepositoryService repositoryService;
    private final ExternalTaskRedispatch redispatch;

    public ExternalTaskResults(RuntimeService runtimeService, RepositoryService repositoryService,
                               ExternalTaskRedispatch redispatch) {
        this.runtimeService = runtimeService;
        this.repositoryService = repositoryService;
        this.redispatch = redispatch;
    }

    public Applied apply(ExternalTaskMessages.TaskResult result) {
        boolean failed = ExternalTaskMessages.FAILED.equals(result.outcome());
        if (!failed && !ExternalTaskMessages.COMPLETED.equals(result.outcome())) {
            throw new InvalidResultException("Unsupported outcome " + result.outcome());
        }
        if (failed && (result.errorCode() == null || !ERROR_CODE.matcher(result.errorCode()).matches())) {
            throw new InvalidResultException("A FAILED result needs an errorCode such as ORDER_LOCKED");
        }
        if (failed && result.errorMessage() != null && result.errorMessage().length() > MAX_ERROR_MESSAGE) {
            throw new InvalidResultException("A FAILED result's errorMessage is longer than " + MAX_ERROR_MESSAGE);
        }
        Execution execution = runtimeService.createExecutionQuery().executionId(result.taskId()).singleResult();
        if (execution == null) return Applied.STALE;
        Object waitingFor = runtimeService.getVariableLocal(execution.getId(), ExternalTaskDelegate.REQUEST_VARIABLE);
        FlowElement step = execution.getActivityId() == null ? null : repositoryService
                .getBpmnModel(processDefinitionId(execution)).getFlowElement(execution.getActivityId());
        boolean waiting = step != null && WorkflowBpmnService.EXTERNAL_TASK.equals(
                step.getAttributeValue(WorkflowBpmnService.APP_NS, "action"));
        if (!waiting || !result.requestId().equals(waitingFor)) return Applied.STALE;
        String topic = step.getAttributeValue(WorkflowBpmnService.APP_NS, "externalTopic");
        if (topic == null || !topic.strip().equals(result.topic())) {
            throw new InvalidResultException("The result's topic " + result.topic() + " is not the step's " + topic);
        }
        if (failed) {
            return redispatch.deadLetter(execution, processDefinitionId(execution), step, result.requestId(),
                    topic.strip(), result.errorCode(), result.errorMessage()) ? Applied.FAILED : Applied.STALE;
        }
        Map<String, Object> variables = checked(result.variables(), step);
        runtimeService.trigger(execution.getId(), variables);
        redispatch.clear(execution.getId(), result.requestId(), execution.getProcessInstanceId());
        return Applied.CONTINUED;
    }

    private String processDefinitionId(Execution execution) {
        return runtimeService.createProcessInstanceQuery().processInstanceId(execution.getProcessInstanceId())
                .singleResult().getProcessDefinitionId();
    }

    /** Only named JSON scalars reach the process: no objects, arrays or oversized text. */
    private static Map<String, Object> checked(Map<String, Object> variables, FlowElement step) {
        if (variables.size() > MAX_VARIABLES) throw new InvalidResultException("Too many result variables");
        String declared = step.getAttributeValue(WorkflowBpmnService.APP_NS, "externalOutputVariables");
        java.util.Set<String> allowed = declared == null ? java.util.Set.of() : java.util.Arrays.stream(declared.split(","))
                .map(String::strip).filter(value -> !value.isBlank()).collect(java.util.stream.Collectors.toSet());
        for (Map.Entry<String, Object> variable : variables.entrySet()) {
            if (!VARIABLE_NAME.matcher(variable.getKey()).matches()) {
                throw new InvalidResultException("Invalid result variable name " + variable.getKey());
            }
            if (!allowed.contains(variable.getKey()) || java.util.Set.of("caseId", "caseNumber", "requestType", "caseSource", "caseApplication",
                    "workflowInstanceId", "workflowStatus", "businessStatus", "externalTaskRequestId")
                    .contains(variable.getKey())) {
                throw new InvalidResultException("Result variable is not declared or is reserved: " + variable.getKey());
            }
            Object value = variable.getValue();
            boolean scalar = value == null || value instanceof Number || value instanceof Boolean
                    || (value instanceof String text && text.length() <= MAX_TEXT);
            if (!scalar) throw new InvalidResultException("Result variable " + variable.getKey() + " is not a scalar");
        }
        return variables;
    }
}
