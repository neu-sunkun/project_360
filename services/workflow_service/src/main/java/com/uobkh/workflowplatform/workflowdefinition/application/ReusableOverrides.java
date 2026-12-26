package com.uobkh.workflowplatform.workflowdefinition.application;

import com.uobkh.workflowplatform.common.PlatformBpmn;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.CallActivity;
import org.flowable.engine.delegate.DelegateExecution;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Per-call values are copied into the child by a native Flowable input mapping. */
@Component("reusableOverrides")
public class ReusableOverrides {
    public static final String VARIABLE = "__reusableOverrides";
    public static final String APP_NS = PlatformBpmn.APP_NS;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern VARIABLE_VALUE = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.-]*)}");
    public record Override(String elementId, String property, String value) { }

    public static List<Override> parse(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<Override> values = JSON.readValue(json, new TypeReference<>() { });
            if (values == null || values.size() > 500) throw new IllegalArgumentException();
            return values;
        } catch (Exception exception) {
            throw WorkflowExceptions.validation("Reusable flow overrides must be a valid list of at most 500 values");
        }
    }

    public static Set<String> properties(Element element) {
        var fields = new java.util.LinkedHashSet<String>();
        if (!Set.of("startEvent", "endEvent", "userTask", "serviceTask", "businessRuleTask", "receiveTask",
                "callActivity", "exclusiveGateway", "parallelGateway", "intermediateCatchEvent", "boundaryEvent", "sequenceFlow")
                .contains(element.getLocalName())) return fields;
        fields.add("name");
        if ("userTask".equals(element.getLocalName())) {
            fields.addAll(Set.of("formKey", "dueDate", "priority"));
            if (!"GROUP_VOTING".equals(element.getAttributeNS(APP_NS, "approvalMode"))) fields.addAll(Set.of("assignee", "candidateGroup"));
        }
        String action = element.getAttributeNS(APP_NS, "action");
        if ("UPDATE_CASE_STATUS".equals(action)) fields.add("currentStep");
        if (Set.of("SEND_NOTIFICATION", "SEND_REMINDER").contains(action)) fields.addAll(Set.of(
                "notificationTo", "notificationRecipientName", "notificationGroups", "notificationTemplateKey",
                "notificationTemplateVersion", "notificationDataMappings"));
        if ("SEND_REMINDER".equals(action)) fields.addAll(Set.of("reminderCalendarId", "reminderBusinessDays",
                "reminderLocalTime", "reminderRepeatDays", "reminderFinalDays", "reminderTesting",
                "reminderDelaySeconds", "reminderRepeatSeconds", "reminderFinalSeconds"));
        return fields;
    }

    public static void validateValue(String field, String value) {
        if (value == null || value.isBlank() || value.length() > 10000)
            throw WorkflowExceptions.validation("An override requires a nonblank value of at most 10000 characters");
        if (VARIABLE_VALUE.matcher(value).matches()) return;
        if (!"notificationDataMappings".equals(field) && (value.contains("${") || value.contains("#{")))
            throw WorkflowExceptions.validation("Override expressions must reference one parent variable, for example ${approver}");
        try {
            if (Set.of("priority", "notificationTemplateVersion", "reminderCalendarId", "reminderBusinessDays",
                    "reminderRepeatDays", "reminderFinalDays", "reminderDelaySeconds", "reminderRepeatSeconds", "reminderFinalSeconds").contains(field)) {
                long number = Long.parseLong(value);
                if (number < ("priority".equals(field) ? 0 : 1) || number > (field.endsWith("Seconds") ? 86400 :
                        field.endsWith("Days") ? 10000 : Integer.MAX_VALUE)) throw new IllegalArgumentException();
            }
            if ("reminderTesting".equals(field) && !Set.of("true", "false").contains(value)) throw new IllegalArgumentException();
            if ("reminderLocalTime".equals(field)) java.time.LocalTime.parse(value);
            if ("dueDate".equals(field)) java.time.Instant.parse(value);
            if ("notificationTemplateKey".equals(field) && !value.matches("[a-z0-9][a-z0-9._-]{1,99}")) throw new IllegalArgumentException();
            if ("notificationDataMappings".equals(field)) JSON.readValue(value, new TypeReference<List<VariableMapping>>() { });
        } catch (Exception exception) {
            throw WorkflowExceptions.validation("Invalid reusable override for " + field);
        }
    }

    public Map<String, Map<String, String>> forCall(DelegateExecution execution) {
        requireCall(execution);
        List<Override> configured = parse(execution.getCurrentFlowElement().getAttributeValue(APP_NS, "elementOverrides"));
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        for (Override item : configured) {
            String value = item.value();
            var variable = VARIABLE_VALUE.matcher(value);
            if (variable.matches()) {
                Object resolved = execution.getVariable(variable.group(1));
                // Missing/null/blank means keep the reusable template default.
                if (resolved == null || resolved.toString().isBlank()) continue;
                value = resolved.toString();
            }
            validateValue(item.property(), value);
            result.computeIfAbsent(item.elementId(), ignored -> new LinkedHashMap<>()).put(item.property(), value);
        }
        return result;
    }

    public Object inputForCall(DelegateExecution execution, String id, String field, String childVariable) {
        requireCall(execution);
        // Initialize the template expression without putting an element override into a shared variable.
        // The task-created listener applies the override only to the selected task.
        String source = inputSource(execution.getCurrentFlowElement(), childVariable);
        return source == null ? null : execution.getVariable(source);
    }

    public static String inputSource(FlowElement call, String childVariable) {
        try {
            String json = call.getAttributeValue(APP_NS, "inputMappings");
            List<VariableMapping> mappings = JSON.readValue(json, new TypeReference<>() { });
            for (var mapping : mappings) if (childVariable.equals(mapping.target())) return mapping.source();
            return null;
        } catch (Exception exception) {
            throw new IllegalStateException("Could not resolve reusable input", exception);
        }
    }

    public static Set<String> assignmentSources(CallActivity call) {
        Set<String> names = new HashSet<>();
        for (var override : parse(call.getAttributeValue(APP_NS, "elementOverrides"))) {
            var variable = VARIABLE_VALUE.matcher(override.value());
            if (("assignee".equals(override.property()) || "candidateGroup".equals(override.property())) && variable.matches())
                names.add(variable.group(1));
        }
        return names;
    }

    private void requireCall(DelegateExecution execution) {
        if (!(execution.getCurrentFlowElement() instanceof org.flowable.bpmn.model.CallActivity call)
                || !PlatformBpmn.isReusableCall(call))
            throw com.uobkh.workflowplatform.expressionsandbox.SandboxRefusal.platform(execution, "reusableOverrides.position");
    }

    public static String value(Object overrides, String id, String field, String fallback) {
        if (overrides instanceof Map<?, ?> map && map.get(id) instanceof Map<?, ?> fields && fields.get(field) instanceof String value)
            return value;
        return fallback;
    }

    public static String attribute(DelegateExecution execution, FlowElement element, String field) {
        String series = element.getAttributeValue(APP_NS, "reminderSeriesId");
        // Generated occurrences share the authored reminder's overrides.
        String id = series == null || series.isBlank() ? element.getId() : series;
        return value(execution.getVariable(VARIABLE), id, field, element.getAttributeValue(APP_NS, field));
    }
}
