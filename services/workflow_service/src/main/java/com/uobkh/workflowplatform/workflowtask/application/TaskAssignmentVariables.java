package com.uobkh.workflowplatform.workflowtask.application;

import com.uobkh.workflowplatform.common.PlatformBpmn;
import com.uobkh.workflowplatform.common.api.ApiException;
import com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.flowable.bpmn.converter.util.BpmnXMLUtil;
import org.flowable.bpmn.model.Activity;
import org.flowable.bpmn.model.CallActivity;
import org.flowable.bpmn.model.IOParameter;
import org.flowable.bpmn.model.Process;
import org.flowable.bpmn.model.UserTask;
import org.flowable.common.engine.impl.de.odysseus.el.tree.TreeBuilderException;
import org.flowable.common.engine.impl.de.odysseus.el.tree.impl.Builder;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.task.api.Task;
import org.springframework.http.HttpStatus;

final class TaskAssignmentVariables {
    private static final Builder EXPRESSIONS = new Builder(Builder.Feature.METHOD_INVOCATIONS);
    private static final Pattern LITERAL_COLLECTION = Pattern.compile("[#$]\\{\\s*(['\"])([^'\"\\\\]+)\\1\\s*}");
    private final RepositoryService definitions;
    private final HistoryService history;

    TaskAssignmentVariables(RepositoryService definitions, HistoryService history) {
        this.definitions = definitions;
        this.history = history;
    }

    void validate(Task task, Set<String> variableNames) {
        var dependencies = new HashMap<DefinitionOutputs, Set<String>>();
        Set<String> protectedNames = inInstance(task.getProcessInstanceId(), task.getProcessDefinitionId(), dependencies);
        if (variableNames.stream().anyMatch(protectedNames::contains)) throw protectedVariable();
    }

    private Set<String> inInstance(String instanceId, String definitionId, Map<DefinitionOutputs, Set<String>> dependencies) {
        Set<String> requiredOutputs = new HashSet<>();
        var instance = history.createHistoricProcessInstanceQuery().processInstanceId(instanceId).singleResult();
        if (instance == null) throw protectedVariable();
        String parentId = instance.getSuperProcessInstanceId();
        if (parentId != null) {
            var caller = history.createHistoricActivityInstanceQuery().processInstanceId(parentId)
                    .calledProcessInstanceIds(Set.of(instanceId)).singleResult();
            if (caller == null) throw protectedVariable();

            var parentDefinitionId = caller.getProcessDefinitionId();
            var call = (CallActivity) process(parentDefinitionId).getFlowElement(caller.getActivityId(), true);
            Set<String> parentNames = inInstance(parentId, parentDefinitionId, dependencies);
            requiredOutputs = mappedOutputs(call, parentNames);
            for (IOParameter output : call.getOutParameters()) {
                if (parentNames.contains(output.getTarget())) requiredOutputs.add(output.getTarget());
            }
        }
        return inDefinition(definitionId, requiredOutputs, dependencies, new HashSet<>());
    }

    private record DefinitionOutputs(String definitionId, Set<String> variables) { }

    private Set<String> inDefinition(String definitionId, Set<String> requiredOutputs,
                                     Map<DefinitionOutputs, Set<String>> dependencies, Set<String> visiting) {
        var key = new DefinitionOutputs(definitionId, Set.copyOf(requiredOutputs));
        Set<String> cached = dependencies.get(key);
        if (cached != null) return cached;
        if (!visiting.add(definitionId)) throw protectedVariable();

        var model = process(definitionId);
        Set<String> names = new HashSet<>(requiredOutputs);
        for (UserTask task : model.findFlowElementsOfType(UserTask.class, true)) {
            addTaskDependencies(task, names);
        }
        var calls = model.findFlowElementsOfType(CallActivity.class, true);
        var enclosingLoops = model.findFlowElementsOfType(Activity.class, true).stream()
                .filter(activity -> !(activity instanceof UserTask))
                .map(Activity::getLoopCharacteristics)
                .filter(java.util.Objects::nonNull).toList();
        // One call can produce an assignment input consumed by another call.
        int previousSize;
        do {
            previousSize = names.size();
            for (CallActivity call : calls) {
                if (!"id".equals(call.getCalledElementType()) || hasExpression(call.getCalledElement()))
                    throw protectedVariable();
                Set<String> childNames = inDefinition(call.getCalledElement(), mappedOutputs(call, names), dependencies, visiting);
                addCallInputs(call, childNames, names);
            }
            for (var loop : enclosingLoops) {
                if (names.contains(loop.getElementVariable())) {
                    addCollection(loop.getInputDataItem(), names);
                    addCollection(loop.getCollectionString(), names);
                }
            }
        } while (names.size() != previousSize);
        visiting.remove(definitionId);
        dependencies.put(key, names);
        return names;
    }

    private static Set<String> mappedOutputs(CallActivity call, Set<String> callerNames) {
        Set<String> outputs = new HashSet<>();
        for (IOParameter output : call.getOutParameters()) {
            if (callerNames.contains(output.getTarget())) addMappingSource(output, outputs);
        }
        return outputs;
    }

    private static void addCallInputs(CallActivity call, Set<String> childNames, Set<String> names) {
        if (call.isInheritVariables()) names.addAll(childNames);
        for (IOParameter input : call.getInParameters()) {
            if (PlatformBpmn.REUSABLE_FOR_CALL.equals(input.getSourceExpression()) && PlatformBpmn.isReusableCall(call)) {
                names.addAll(ReusableOverrides.assignmentSources(call));
            } else if (childNames.contains(input.getTarget())) {
                String expression = input.getSourceExpression();
                var generated = PlatformBpmn.REUSABLE_INPUT_PATTERN.matcher(expression == null ? "" : expression);
                if (PlatformBpmn.isReusableCall(call) && generated.matches()) {
                    addName(ReusableOverrides.inputSource(call, generated.group(3)), names);
                } else {
                    addMappingSource(input, names);
                }
            }
        }
    }

    private Process process(String definitionId) {
        return definitions.getBpmnModel(definitionId)
                .getProcessById(definitions.getProcessDefinition(definitionId).getKey());
    }

    private static void addTaskDependencies(UserTask task, Set<String> names) {
        addExpression(task.getAssignee(), names, true);
        task.getCandidateUsers().forEach(user -> addExpression(user, names, true));
        task.getCandidateGroups().forEach(group -> addExpression(group, names, true));
        addExpression(task.getAttributeValue(PlatformBpmn.APP_NS, "assignee"), names, false);
        String appGroups = task.getAttributeValue(PlatformBpmn.APP_NS, "candidateGroup");
        if (appGroups != null) {
            BpmnXMLUtil.parseDelimitedList(appGroups).forEach(group -> addExpression(group, names, false));
        }
        var loop = task.getLoopCharacteristics();
        if (loop != null) {
            addCollection(loop.getInputDataItem(), names);
            addCollection(loop.getCollectionString(), names);
            addName(loop.getElementVariable(), names);
        }
    }

    private static void addCollection(String collection, Set<String> names) {
        if (!hasExpression(collection)) {
            addName(collection, names);
            return;
        }
        addExpression(collection, names, true);
        // Flowable treats a String result as the name of a collection variable.
        var literal = LITERAL_COLLECTION.matcher(collection);
        if (literal.matches()) addName(literal.group(2), names);
    }

    private static void addMappingSource(IOParameter mapping, Set<String> names) {
        if (mapping.getSourceExpression() != null) addExpression(mapping.getSourceExpression(), names, true);
        else addName(mapping.getSource(), names);
    }

    private static void addName(String name, Set<String> names) {
        if (name != null && !name.isBlank()) names.add(name);
    }

    private static boolean hasExpression(String expression) {
        return expression != null && (expression.contains("${") || expression.contains("#{"));
    }

    private static void addExpression(String expression, Set<String> names, boolean active) {
        if (!hasExpression(expression)) return;
        try {
            for (var identifier : EXPRESSIONS.build(expression).getIdentifierNodes()) {
                names.add(identifier.getName());
            }
        } catch (TreeBuilderException invalid) {
            if (active) throw protectedVariable();
        }
    }

    private static ApiException protectedVariable() {
        return new ApiException(HttpStatus.BAD_REQUEST, "ASSIGNEE_VARIABLE_PROTECTED",
                "Task completion cannot change variables used to select task assignees or candidates");
    }
}
