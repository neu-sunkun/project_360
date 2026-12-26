package com.uobkh.workflowplatform.notification;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SharedNotificationCommand(
        String notificationId,
        TemplateReference template,
        Recipients recipients,
        Map<String, Object> data,
        Correlation correlation
) {
    public static final String COMMAND_TYPE = "notification.send.v1";
    public static final int SCHEMA_VERSION = 1;

    public record TemplateReference(String key, int version) { }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Recipients(
            List<Recipient> to,
            List<String> groups,
            List<Recipient> cc,
            List<Recipient> bcc
    ) { }

    public record Recipient(String email, String name) { }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Correlation(
            String source,
            String caseId,
            String caseNumber,
            String processInstanceId,
            String activityId,
            String businessKey,
            String traceId
    ) { }
}
