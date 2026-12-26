package com.uobkh.workflowplatform.caseinteraction;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.directory.UserDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.regex.Pattern;

@Component
public class CaseNotificationRecipients {
    private static final String UUID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final Pattern ENTRA = Pattern.compile("^entra-("+UUID+")-("+UUID+")$", Pattern.CASE_INSENSITIVE);
    private final UserDirectory directory;
    private final Map<String,String> groups;
    public CaseNotificationRecipients(UserDirectory directory, ObjectMapper json,
            @Value("${case-notifications.group-map:{}}") String groupMap) throws java.io.IOException {
        this.directory = directory;
        this.groups = json.readValue(groupMap, new TypeReference<Map<String,String>>() {});
    }

    public List<Recipient> resolve(String assignee, List<String> candidateGroups) {
        if (assignee != null && !assignee.isBlank()) return List.of(identity(assignee));
        Map<String,Recipient> recipients = new LinkedHashMap<>();
        for (String group : candidateGroups.stream().distinct().sorted().toList()) {
            String id = groups.getOrDefault(group, group);
            for (var user : directory.groupMembers(id)) {
                if (user.enabled()) {
                    var recipient = identity(user.id());
                    recipients.put(recipient.provider()+":"+recipient.oid(), recipient);
                }
            }
        }
        return List.copyOf(recipients.values());
    }

    private Recipient identity(String value) {
        var match = ENTRA.matcher(value);
        if (match.matches()) return new Recipient("entra", match.group(2).toLowerCase(Locale.ROOT), match.group(1).toLowerCase(Locale.ROOT));
        if (value.matches("keycloak:[A-Za-z0-9._@-]{1,111}")) return new Recipient("keycloak", value.substring(9), null);
        throw new IllegalArgumentException("CASE_NOTIFICATION_RECIPIENT_UNMAPPED");
    }
    public record Recipient(String provider, String oid, String tenantId) { }
}
