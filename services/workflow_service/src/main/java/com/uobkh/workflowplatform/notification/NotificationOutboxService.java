package com.uobkh.workflowplatform.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.delegate.DelegateExecution;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class NotificationOutboxService {
    private static final String APP_NS = "https://uobkh.example/workflow-platform/bpmn";
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.-]*)}");
    private static final Pattern KEY = Pattern.compile("[a-z0-9][a-z0-9._-]{1,99}");
    private static final Pattern DATA_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]{0,99}");
    private static final TypeReference<List<NotificationDataMapping>> MAPPING_LIST = new TypeReference<>() { };

    private final NotificationOutboxRepository repository;
    private final ObjectMapper objectMapper;
    private final String legacyTemplateKey;
    private final int legacyTemplateVersion;

    public NotificationOutboxService(
            NotificationOutboxRepository repository,
            ObjectMapper objectMapper,
            @Value("${notification-service.legacy-template-key:workflow.legacy-inline}") String legacyTemplateKey,
            @Value("${notification-service.legacy-template-version:1}") int legacyTemplateVersion) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.legacyTemplateKey = legacyTemplateKey;
        this.legacyTemplateVersion = legacyTemplateVersion;
    }

    public String enqueue(DelegateExecution execution, FlowElement configuration) {
        UUID outboxId = UUID.randomUUID();
        String notificationId = "workflow:" + outboxId;
        SharedNotificationCommand command = command(notificationId, execution, configuration);
        try {
            repository.add(outboxId, SharedNotificationCommand.COMMAND_TYPE,
                    SharedNotificationCommand.SCHEMA_VERSION, execution.getProcessInstanceId(),
                    objectMapper.writeValueAsString(command));
            return notificationId;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not create shared notification command", exception);
        }
    }

    private SharedNotificationCommand command(String notificationId, DelegateExecution execution,
                                               FlowElement configuration) {
        String templateKey = com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, configuration, "notificationTemplateKey");
        String templateVersion = com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, configuration, "notificationTemplateVersion");
        Map<String, Object> data;
        if (blank(templateKey)) {
            templateKey = legacyTemplateKey;
            templateVersion = String.valueOf(legacyTemplateVersion);
            data = legacyData(configuration, execution);
        } else {
            requireKey(templateKey, "template key");
            data = mappedData(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, configuration, "notificationDataMappings"), execution);
        }

        String recipient = resolve(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, configuration, "notificationTo"), execution);
        String recipientName = resolve(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, configuration, "notificationRecipientName"), execution);
        List<String> groups = groups(resolve(com.uobkh.workflowplatform.workflowdefinition.application.ReusableOverrides.attribute(execution, configuration, "notificationGroups"), execution));
        List<SharedNotificationCommand.Recipient> recipients = new ArrayList<>();
        if (!blank(recipient)) {
            require(recipient, "recipient", 320);
            recipients.add(new SharedNotificationCommand.Recipient(
                    recipient, blank(recipientName) ? null : recipientName));
        }
        if (recipients.isEmpty() && groups.isEmpty()) {
            throw new IllegalStateException("SEND_NOTIFICATION requires a recipient email or recipient group");
        }

        SharedNotificationCommand.Correlation correlation = new SharedNotificationCommand.Correlation(
                "workflow", value(execution, "caseId"), value(execution, "caseNumber"),
                execution.getProcessInstanceId(), execution.getCurrentActivityId(),
                execution.getProcessInstanceBusinessKey(), value(execution, "traceId"));
        return new SharedNotificationCommand(
                notificationId,
                new SharedNotificationCommand.TemplateReference(
                        templateKey, positiveInt(templateVersion, "template version")),
                new SharedNotificationCommand.Recipients(recipients, groups, List.of(), List.of()),
                data,
                correlation);
    }

    private Map<String, Object> mappedData(String json, DelegateExecution execution) {
        if (blank(json)) return Map.of();
        try {
            List<NotificationDataMapping> mappings = objectMapper.readValue(json, MAPPING_LIST);
            Map<String, Object> result = new LinkedHashMap<>();
            for (NotificationDataMapping mapping : mappings) {
                if (mapping == null || blank(mapping.source()) || blank(mapping.target())) {
                    throw new IllegalStateException("Notification data mappings require a source and target");
                }
                requireDataKey(mapping.target());
                if (result.putIfAbsent(mapping.target(), mappedValue(mapping.source(), execution)) != null) {
                    throw new IllegalStateException(
                            "Notification data mapping target is duplicated: " + mapping.target());
                }
            }
            return result;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Notification data mappings are invalid", exception);
        }
    }

    private Object mappedValue(String source, DelegateExecution execution) {
        Matcher exact = VARIABLE.matcher(source.trim());
        if (exact.matches()) {
            Object value = execution.getVariable(exact.group(1));
            if (value == null) {
                throw new IllegalStateException("Notification variable is missing: " + exact.group(1));
            }
            return value;
        }
        return resolve(source, execution);
    }

    private Map<String, Object> legacyData(FlowElement configuration, DelegateExecution execution) {
        String subject = resolve(attribute(configuration, "notificationSubject"), execution);
        String body = resolve(attribute(configuration, "notificationBody"), execution);
        require(subject, "legacy subject", 998);
        require(body, "legacy body", 100_000);
        return Map.of("legacySubject", subject, "legacyBody", body);
    }

    private List<String> groups(String value) {
        if (blank(value)) return List.of();
        return Pattern.compile("[,\\r\\n]").splitAsStream(value)
                .map(String::trim).filter(item -> !item.isEmpty())
                .peek(item -> requireKey(item, "recipient group"))
                .distinct().toList();
    }

    private String resolve(String template, DelegateExecution execution) {
        if (template == null) return null;
        Matcher matcher = VARIABLE.matcher(template);
        StringBuilder resolved = new StringBuilder();
        while (matcher.find()) {
            Object value = execution.getVariable(matcher.group(1));
            if (value == null) {
                throw new IllegalStateException("Notification variable is missing: " + matcher.group(1));
            }
            matcher.appendReplacement(resolved, Matcher.quoteReplacement(value.toString()));
        }
        matcher.appendTail(resolved);
        return resolved.toString().trim();
    }

    private String attribute(FlowElement element, String name) {
        return element.getAttributeValue(APP_NS, name);
    }

    private String value(DelegateExecution execution, String name) {
        Object value = execution.getVariable(name);
        return value == null ? null : value.toString();
    }

    private int positiveInt(String value, String field) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1) throw new NumberFormatException();
            return parsed;
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Notification has an invalid " + field);
        }
    }

    private void requireKey(String value, String field) {
        if (value == null || !KEY.matcher(value).matches()) {
            throw new IllegalStateException("Notification has an invalid " + field);
        }
    }

    private void requireDataKey(String value) {
        if (value == null || !DATA_KEY.matcher(value).matches()) {
            throw new IllegalStateException("Notification has an invalid template value name");
        }
    }

    private void require(String value, String field, int maximumLength) {
        if (blank(value) || value.length() > maximumLength) {
            throw new IllegalStateException("SEND_NOTIFICATION has an invalid " + field);
        }
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private record NotificationDataMapping(String source, String target) { }
}
