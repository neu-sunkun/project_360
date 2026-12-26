package com.uobkh.workflowplatform.expressionsandbox;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.flowable.bpmn.model.*;
import org.flowable.bpmn.model.Process;
import org.flowable.engine.impl.bpmn.parser.BpmnParse;
import org.flowable.engine.parse.BpmnParseHandler;

/** Engine parse hook, before behavior/listener creation; independent of the authoring XML validator. */
final class SandboxBpmnParseHandler implements BpmnParseHandler {
    private static final Set<Class<?>> ELEMENTS = Set.of(StartEvent.class, EndEvent.class, UserTask.class,
            ServiceTask.class, Task.class, ManualTask.class, ReceiveTask.class, ExclusiveGateway.class,
            ParallelGateway.class, InclusiveGateway.class, EventGateway.class, SubProcess.class,
            EventSubProcess.class, Transaction.class, AdhocSubProcess.class, CallActivity.class,
            IntermediateCatchEvent.class, ThrowEvent.class, BoundaryEvent.class, SequenceFlow.class);
    private static final Set<String> DELEGATES = SandboxExpressions.references(SandboxExpressions.Use.SERVICE);
    private static final Set<String> EXECUTION_LISTENERS = SandboxExpressions.references(SandboxExpressions.Use.EXECUTION_LISTENER);
    private static final Set<String> TASK_LISTENERS = SandboxExpressions.references(SandboxExpressions.Use.TASK_LISTENER);

    @Override public Collection<Class<? extends BaseElement>> getHandledTypes() { return List.of(Process.class); }

    @Override public void parse(BpmnParse parse, BaseElement element) {
        check((Process) element);
    }

    static void check(Process process) {
        var guard = new SandboxBpmnParseHandler();
        guard.listeners(process.getId(), process.getId(), process.getExecutionListeners(), EXECUTION_LISTENERS);
        if (!process.getEventListeners().isEmpty()) guard.refuse(process.getId(), process.getId(), "eventListener");
        guard.elements(process.getId(), process.getFlowElements());
        SandboxPlatformExpressions.check(process);
    }

    private void elements(String key, Collection<FlowElement> elements) {
        for (FlowElement element : elements) {
            if (!ELEMENTS.contains(element.getClass())) refuse(key, element.getId(), element.getClass().getSimpleName());
            if (element instanceof Activity activity && !activity.getMapExceptions().isEmpty())
                refuse(key, element.getId(), "activity.mapException");
            // Any explicit language selects scripting instead of the sandbox expression manager.
            if (element instanceof SequenceFlow flow && flow.getConditionLanguage() != null)
                refuse(key, element.getId(), "sequenceFlow.conditionLanguage");
            if (element instanceof Event event) for (var definition : event.getEventDefinitions()) {
                if (definition instanceof ConditionalEventDefinition condition && condition.getConditionLanguage() != null)
                    refuse(key, element.getId(), "event.conditionLanguage");
            }
            listeners(key, element.getId(), element.getExecutionListeners(), EXECUTION_LISTENERS);
            if (element instanceof UserTask user) listeners(key, element.getId(), user.getTaskListeners(), TASK_LISTENERS);
            if (element instanceof Activity activity && activity.getLoopCharacteristics() != null) {
                var loop = activity.getLoopCharacteristics();
                if (loop.getHandler() != null) refuse(key, element.getId(), "multiInstance.collectionHandler");
                if (loop.getAggregations() != null) for (var aggregation : loop.getAggregations().getAggregations()) {
                    if (aggregation.getImplementation() != null || aggregation.getImplementationType() != null)
                        refuse(key, element.getId(), "multiInstance.customAggregation");
                }
            }
            if (element instanceof ServiceTask task) {
                if (task.getType() != null && !task.getType().isBlank()) refuse(key, task.getId(), "serviceTask.type:" + task.getType());
                if (ImplementationType.IMPLEMENTATION_TYPE_DELEGATEEXPRESSION.equals(task.getImplementationType())) {
                    if (!DELEGATES.contains(task.getImplementation())) refuse(key, task.getId(), "delegateExpression");
                    if (!task.getFieldExtensions().isEmpty()) refuse(key, task.getId(), "delegate.fieldInjection");
                } else if (!ImplementationType.IMPLEMENTATION_TYPE_EXPRESSION.equals(task.getImplementationType())) {
                    refuse(key, task.getId(), "serviceTask.implementation:" + task.getImplementationType());
                }
            }
            if (element instanceof SubProcess sub) elements(key, sub.getFlowElements());
        }
    }

    private void listeners(String key, String id, List<FlowableListener> listeners, Set<String> allowed) {
        for (FlowableListener listener : listeners) {
            String type = listener.getImplementationType();
            if (listener.getCustomPropertiesResolverImplementationType() != null)
                refuse(key, id, "customPropertiesResolver");
            if (ImplementationType.IMPLEMENTATION_TYPE_EXPRESSION.equals(type)) continue;
            if (!ImplementationType.IMPLEMENTATION_TYPE_DELEGATEEXPRESSION.equals(type)
                    || !allowed.contains(listener.getImplementation()) || !listener.getFieldExtensions().isEmpty())
                refuse(key, id, "listener.implementation:" + type);
        }
    }

    private void refuse(String key, String id, String identifier) { throw SandboxRefusal.refused(key, id, identifier); }
}
