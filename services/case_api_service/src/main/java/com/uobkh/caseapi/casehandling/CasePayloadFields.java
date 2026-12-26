package com.uobkh.caseapi.casehandling;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class CasePayloadFields {
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");
    // Case API and Workflow Service own these variables; otherwise a caller could pre-set an approval decision.
    private static final Set<String> RESERVED = Set.of("caseId", "caseNumber", "requestType", "workflowInstanceId",
            "workflowStatus", "businessStatus", "externalReference", "caseSource", "caseApplication",
            "approved", "approvedBy", "approvalComment", "taskAction", "submittedInformation", "serviceCaller",
            "humanActor", "externalTaskRequestId", "lastNotificationId", "lastNotificationEventId",
            "lastReminderNotificationEventId", "lastInternalAction", "lastInternalActivityId");

    private CasePayloadFields() { }

    public static boolean reservedVariable(String key) {
        // Workflow Service's __reusableOverrides and other platform internals.
        return key.startsWith("__") || RESERVED.contains(key);
    }

    public static List<String> errors(List<String> fields) {
        if (fields == null) return List.of();
        if (fields.size() > 100) return List.of("At most 100 case data fields are allowed");
        List<String> errors = new ArrayList<>();
        if (fields.stream().anyMatch(field -> field == null || !NAME.matcher(field).matches())) {
            errors.add("Case data field names must match " + NAME.pattern());
        }
        if (fields.stream().anyMatch(field -> field != null && reservedVariable(field))) {
            errors.add("Case data field names cannot be platform-owned");
        }
        if (new HashSet<>(fields).size() != fields.size()) {
            errors.add("Case data field names must be unique");
        }
        return errors;
    }

    public static List<String> read(ObjectMapper mapper, String encoded) {
        try {
            return mapper.readValue(encoded, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored case data field configuration is invalid", exception);
        }
    }
}
