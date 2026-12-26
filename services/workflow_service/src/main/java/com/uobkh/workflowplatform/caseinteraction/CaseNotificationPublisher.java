package com.uobkh.workflowplatform.caseinteraction;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.List;

@Component
public class CaseNotificationPublisher {
    private final URI endpoint;
    private final String keyFile;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.live.WorkflowBroker broker;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public CaseNotificationPublisher(@Value("${case-notifications.workbench-url:}") String workbench,
            @Value("${case-notifications.key-file:}") String keyFile, ObjectMapper json) {
        endpoint = workbench.isBlank() ? null : URI.create(workbench.replaceAll("/$", "")+"/api/notifications/internal/cases");
        this.keyFile = keyFile; this.json = json;
    }
    public boolean configured() { return (broker!=null&&broker.enabled())||(endpoint != null && !keyFile.isBlank()); }

    public void publish(Publication event) throws Exception {
        if (!configured()) throw new IllegalStateException("CASE_NOTIFICATION_NOT_CONFIGURED");
        // Batches are independently idempotent; retrying a partially delivered group is safe.
        for (int offset = 0; offset < event.recipients().size(); offset += 100) {
            var batch = new Publication(event.eventId(), event.caseId(), event.caseNumber(), event.taskName(),
                    event.completionAction(), event.recipients().subList(offset, Math.min(offset+100, event.recipients().size())));
            if(broker!=null&&broker.enabled()){broker.inbox("cases",event.eventId()+":"+offset,batch);continue;}
            String key=Files.readString(Path.of(keyFile)).trim();
            if(!key.matches("[A-Za-z0-9_-]{32,200}"))throw new IllegalStateException("CASE_NOTIFICATION_KEY_INVALID");
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json").header("X-Case-Notification-Key", key)
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(batch))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() != 200 && response.statusCode() != 201)
                throw new IllegalStateException("CASE_NOTIFICATION_INTAKE_FAILED");
        }
    }
    public record Publication(String eventId, String caseId, String caseNumber, String taskName,
            String completionAction, List<CaseNotificationRecipients.Recipient> recipients) { }
}
