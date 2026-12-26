package com.workbench.inbox;
import java.util.*;
import org.springframework.stereotype.Component;
@Component
public class Payloads {
  final Map<String,Object> routes;
  public Payloads(Settings settings) {
    String file=settings.get("INBOX_SOURCE_ROUTES_FILE");
    try {
      routes = Json.object(Json.decode(file.isBlank() ? settings.get("INBOX_SOURCE_ROUTES", "{\"master-search\":\"/clients/master-search\",\"inhouse-systems\":\"/clients/inhouse-systems\",\"cases\":\"/workflow/cases\",\"delegation\":\"/my/availability\",\"admin-workflows\":\"/workflow/workflows\",\"pif\":\"/orders/pif\"}")
          : java.nio.file.Files.readString(java.nio.file.Path.of(file))));
    } catch(Exception invalid) {throw new IllegalStateException("Invalid inbox source route configuration");}
  }
  public static String bounded(Object value, String name, int max) {
    if (!(value instanceof String)
        || Json.text(value).trim().isEmpty()
        || Json.text(value).trim().length() > max)
      throw InboxException.bad(name + " must contain 1 to " + max + " characters");
    return Json.text(value).trim();
  }

  public Map<String, Object> normalize(Map<String, Object> input) {
    Map<String, Object> recipient = Json.object(input.get("recipient"));
    String provider = bounded(recipient.get("provider"), "recipient.provider", 40).toLowerCase(),
        oid = bounded(recipient.get("oid"), "recipient.oid", 200);
    if (!provider.matches("[a-z][a-z0-9-]*") || oid.matches(".*\\s.*"))
      throw InboxException.bad("Invalid notification recipient");
    Map<String, Object> result = Json.map("recipientKey", provider + ":" + oid);
    for (String name : List.of("source", "eventType", "eventId", "title", "preview", "targetPath"))
      result.put(
          name,
          bounded(
              input.get(name),
              name,
              switch (name) {
                case "source", "eventType" -> 64;
                case "eventId" -> 128;
                case "title" -> 120;
                case "preview" -> 240;
                default -> 512;
              }));
    String source = Json.text(result.get("source")),
        type = Json.text(result.get("eventType")),
        path = Json.text(result.get("targetPath"));
    if (!source.matches("[a-z][a-z0-9-]*") || !type.matches("[a-z][a-z0-9-]*"))
      throw InboxException.bad("Invalid notification source or event type");
    String base = Json.text(routes.get(source));
    if (base.isBlank()
        || base.equals("/")
        || !(path.equals(base) || path.startsWith(base + "/"))
        || path.contains("?")
        || path.contains("#")
        || path.contains("\\")
        || path.matches(".*[\\x00-\\x1f].*")
        || Arrays.stream(path.split("/"))
            .anyMatch(
                s -> s.equals(".") || s.equals("..") || s.toLowerCase().matches(".*%(2e|2f|5c).*")))
      throw InboxException.bad("targetPath must be an internal path within the source module");
    return result;
  }


}
