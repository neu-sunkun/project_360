package com.uobkh.workflowplatform.expressionsandbox;

import org.flowable.common.engine.api.FlowableException;
import org.flowable.common.engine.api.variable.VariableContainer;
import org.flowable.common.engine.impl.javax.el.ELContext;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.flowable.engine.impl.util.ProcessDefinitionUtil;
import org.flowable.task.service.delegate.DelegateTask;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import java.util.regex.Pattern;

public final class SandboxRefusal {
    private static final Logger LOG = LoggerFactory.getLogger(SandboxRefusal.class);
    private static final Pattern UNSAFE = Pattern.compile("[^a-zA-Z0-9_.:#-]");
    private static final ThreadLocal<String[]> DECISION_LOCATION = new ThreadLocal<>();
    private SandboxRefusal() { }

    public static FlowableException platform(DelegateExecution execution, String operation) {
        String definition = execution == null ? "unknown" : execution.getProcessDefinitionId();
        if (definition != null) definition = ProcessDefinitionUtil.getProcessDefinition(definition).getKey();
        return refused(definition, execution == null ? "expression" : execution.getCurrentActivityId(), operation);
    }

    public static <T> T inDecision(String definition, String element, java.util.function.Supplier<T> action) {
        String[] previous = DECISION_LOCATION.get();
        DECISION_LOCATION.set(new String[]{definition, element});
        try { return action.get(); }
        finally {
            if (previous == null) DECISION_LOCATION.remove(); else DECISION_LOCATION.set(previous);
        }
    }

    public static FlowableException expression(ELContext context, String kind, String identifier) {
        Object variables = context.getContext(VariableContainer.class);
        String definition = "unknown", element = "expression";
        String[] decision = DECISION_LOCATION.get();
        if (decision != null) { definition = decision[0]; element = decision[1]; }
        if (variables instanceof org.flowable.common.engine.impl.el.DefinitionVariableContainer container) {
            definition = container.getDefinitionKey();
            element = "deployment-expression";
        }
        if (variables instanceof DelegateExecution e) {
            // Out mappings run with the completed child's variables, but belong to the parent's call activity.
            if (e.getCurrentActivityId() == null && e instanceof ExecutionEntity entity && entity.getSuperExecution() != null)
                e = entity.getSuperExecution();
            definition = ProcessDefinitionUtil.getProcessDefinition(e.getProcessDefinitionId()).getKey();
            element = e.getCurrentActivityId();
        } else if (variables instanceof DelegateTask t) {
            definition = ProcessDefinitionUtil.getProcessDefinition(t.getProcessDefinitionId()).getKey();
            element = t.getTaskDefinitionKey();
        }
        return refused(definition, element, kind + ":" + identifier);
    }

    public static FlowableException refused(String definition, String element, String identifier) {
        LOG.warn("Expression sandbox refused definition={} element={} identifier={}",
                safe(definition), safe(element), safe(identifier));
        return new FlowableException("Expression sandbox refused " + safe(identifier));
    }

    private static String safe(String text) {
        if (text == null) return "unknown";
        String normalized = UNSAFE.matcher(text).replaceAll("_");
        return normalized.substring(0, Math.min(160, normalized.length()));
    }
}
