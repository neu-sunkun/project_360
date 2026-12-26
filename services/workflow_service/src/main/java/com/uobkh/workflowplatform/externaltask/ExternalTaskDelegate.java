package com.uobkh.workflowplatform.externaltask;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.workflowdefinition.application.WorkflowBpmnService;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Runs an EXTERNAL_TASK step (async and triggerable, see WorkflowBpmnService): it writes a {@code workflow.task.v1}
 * request to {@code external_task_outbox} in the step's own transaction and returns. The execution then waits, holding
 * no thread, until {@link ExternalTaskResults} triggers it with the other service's {@code workflow.task-result.v1}.
 */
@Component("externalTaskDelegate")
public class ExternalTaskDelegate implements JavaDelegate {
    /** Execution-local: the request this step is waiting for. A reply naming any other is stale. */
    public static final String REQUEST_VARIABLE = "externalTaskRequestId";

    private final ExternalTaskOutboxRepository outbox;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ExternalTaskDelegate(ExternalTaskOutboxRepository outbox, ObjectMapper objectMapper, Clock clock) {
        this.outbox = outbox;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public void execute(DelegateExecution execution) {
        FlowElement step = execution.getCurrentFlowElement();
        String topic = attribute(step, "externalTopic");
        if (topic == null || !WorkflowBpmnService.EXTERNAL_TOPIC.matcher(topic).matches()) {
            throw new IllegalStateException("External task " + step.getId() + " has no valid topic");
        }
        UUID requestId = UUID.randomUUID();
        ExternalTaskMessages.TaskRequest request = new ExternalTaskMessages.TaskRequest(requestId.toString(),
                execution.getId(), topic, execution.getProcessInstanceId(), execution.getRootProcessInstanceId(),
                execution.getProcessInstanceBusinessKey(), text(execution.getVariable("caseId")),
                text(execution.getVariable("caseNumber")), inputs(step, execution), clock.instant().toString());
        execution.setVariableLocal(REQUEST_VARIABLE, requestId.toString());
        try {
            outbox.add(requestId, topic, execution.getId(), execution.getProcessInstanceId(),
                    objectMapper.writeValueAsString(request));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not write the external task request for " + step.getId(), exception);
        }
    }

    /** The variables named in externalInputVariables, as JSON scalars; a variable that is not set is sent as null. */
    private static Map<String, Object> inputs(FlowElement step, DelegateExecution execution) {
        Map<String, Object> inputs = new LinkedHashMap<>();
        String names = attribute(step, "externalInputVariables");
        if (names == null) return inputs;
        for (String raw : names.split(",")) {
            String name = raw.strip();
            if (name.isEmpty()) continue;
            Object value = execution.getVariable(name);
            inputs.put(name, value == null || value instanceof String || value instanceof Number || value instanceof Boolean
                    ? value : value.toString());
        }
        return inputs;
    }

    private static String attribute(FlowElement element, String name) {
        String value = element.getAttributeValue(WorkflowBpmnService.APP_NS, name);
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
