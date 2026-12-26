package com.workbench.pdpa;

import com.workbench.security.User;
import com.workbench.shared.Json;
import java.util.*;

/** Server-owned client event envelopes. Never accepts a browser-selected recipient or link. */
public final class ConsentNotificationMessages {
  private ConsentNotificationMessages() {}

  public static Map<String, Object> pdpa(User user, String action, Map<String, Object> result) {
    Map<String, Object> batch = Json.object(result.get("batch"));
    String preview =
        switch (action) {
          case "CREATE" ->
              batch.get("createdRecords")
                  + " created, "
                  + batch.get("updatedRecords")
                  + " overwritten across "
                  + batch.get("accountCount")
                  + " account(s). View the audit history.";
          case "UPDATE" ->
              batch.get("updatedRecords")
                  + " existing consent(s) updated across "
                  + batch.get("accountCount")
                  + " account(s). View the audit history.";
          case "DELETE" ->
              result.get("deletedRecords")
                  + " consent(s) deleted across "
                  + result.get("deletedAccounts")
                  + " account(s). View the audit history.";
          default -> throw new IllegalArgumentException("Unsupported client notification action");
        };
    String verb =
        action.equals("CREATE") ? "created" : action.equals("UPDATE") ? "updated" : "deleted";
    String label =
        action.equals("CREATE") ? "creation" : action.equals("UPDATE") ? "update" : "deletion";
    return envelope(
        Json.map("provider", user.provider(), "oid", user.oid()),
        "inhouse-systems",
        "pdpa-consent-" + verb,
        result.get("operationId"),
        "PDPA consent " + label + " confirmed",
        preview,
        "/clients/inhouse-systems/pdpa/history/" + result.get("operationId"));
  }

  private static Map<String, Object> envelope(
      Map<String, Object> recipient,
      String source,
      String type,
      Object event,
      String title,
      String preview,
      String path) {
    return Json.map(
        "recipient",
        Json.map("provider", recipient.get("provider"), "oid", recipient.get("oid")),
        "source",
        source,
        "eventType",
        type,
        "eventId",
        Json.text(event),
        "title",
        title,
        "preview",
        preview,
        "targetPath",
        path);
  }
}
