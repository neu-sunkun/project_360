package com.workbench.inbox;
import java.util.*;
import java.math.BigInteger;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
@Service
public class CommandIntake {
  final InboxService notifications;
  final Settings env;
  public CommandIntake(InboxService notifications, Settings env) {this.notifications=notifications;this.env=env;}
  ResponseEntity<?> receiveCases(Map<String, Object> body) {
    String event = Json.text(body.get("eventId")), id = Json.text(body.get("caseId"));
    List<Map<String, Object>> recipients = Json.objects(body.get("recipients"));
    if (!event.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        || !(body.get("caseId") instanceof String)
        || !id.matches("[1-9][0-9]{0,18}")
        || new BigInteger(id).compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0
        || recipients.isEmpty()
        || recipients.size() > 100) throw InboxException.bad("Invalid case interaction notification");
    Map<String, String> actions =
        Map.of(
            "APPROVAL",
            "Approval required",
            "COMPLETE",
            "Action required",
            "SUBMIT_INFORMATION",
            "Information required",
            "REVIEW",
            "Review required",
            "ACKNOWLEDGE",
            "Acknowledgement required");
    String action = actions.get(Json.text(body.get("completionAction")));
    if (action == null
        || (body.get("caseNumber") != null && !(body.get("caseNumber") instanceof String))
        || (body.get("taskName") != null && !(body.get("taskName") instanceof String)))
      throw InboxException.bad("Invalid case interaction notification");
    String number = clip(Json.text(body.getOrDefault("caseNumber", "Case " + id)), 80);
    Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
    for (Map<String, Object> recipient : recipients) {
      String provider = Json.text(recipient.get("provider")), oid = Json.text(recipient.get("oid"));
      if (!List.of("entra", "keycloak").contains(provider))
        throw InboxException.bad("Invalid case interaction notification");
      if (provider.equals("entra")
          && (!oid.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
              || env.get("ENTRA_TENANT_ID").isEmpty()
              || !env.get("ENTRA_TENANT_ID")
                  .equalsIgnoreCase(Json.text(recipient.get("tenantId")))))
        throw InboxException.bad("Invalid case interaction notification");
      Map<String, Object> n =
          notifications.normalize(
              Json.map(
                  "recipient",
                  recipient,
                  "source",
                  "cases",
                  "eventType",
                  "interaction-required",
                  "eventId",
                  event,
                  "title",
                  clip(action + ": " + number, 120),
                  "preview",
                  clip(
                      Json.text(body.getOrDefault("taskName", action))
                          + ". Open the case to respond.",
                      240),
                  "targetPath",
                  "/workflow/cases/" + id));
      unique.put(Json.text(n.get("recipientKey")), n);
    }
    int created = notifications.cases(new ArrayList<>(unique.values()));
    return ResponseEntity.status(created > 0 ? 201 : 200)
        .body(Json.map("acceptedCount", unique.size(), "createdCount", created));
  }

  ResponseEntity<?> receiveDelegation(Map<String, Object> body) {
    List<Map<String, Object>> events = Json.objects(body.get("events"));
    if (events.isEmpty() || events.size() > 20) throw InboxException.bad("Invalid delegation events");
    List<Map<String, Object>> batch = new ArrayList<>();
    for (Map<String, Object> event : events) {
      String eventId = Payloads.bounded(event.get("eventId"), "eventId", 36);
      try {
        if (!UUID.fromString(eventId).toString().equalsIgnoreCase(eventId))
          throw new IllegalArgumentException();
      } catch (IllegalArgumentException invalid) {
        throw InboxException.bad("Invalid delegation event ID");
      }
      String recipient = Payloads.bounded(event.get("recipientId"), "recipientId", 120);
      if (!recipient.matches(
              "entra-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
          || !env.get("ENTRA_TENANT_ID").equalsIgnoreCase(recipient.substring(6, 42)))
        throw InboxException.bad("Invalid delegation recipient");
      batch.add(
          notifications.normalize(
              Json.map(
                  "recipient",
                  Json.map("provider", "entra", "oid", recipient.substring(43)),
                  "source",
                  "delegation",
                  "eventType",
                  "delegation-update",
                  "eventId",
                  "delegation:" + eventId,
                  "title",
                  Payloads.bounded(event.get("title"), "title", 120),
                  "preview",
                  Payloads.bounded(event.get("preview"), "preview", 240),
                  "targetPath",
                  "/my/availability")));
    }
    int created = notifications.cases(batch);
    return ResponseEntity.status(created > 0 ? 201 : 200)
        .body(Json.map("acceptedCount", batch.size(), "createdCount", created));
  }

  static String clip(String text, int max) {
    return text.substring(0, Math.min(text.length(), max));
  }


}