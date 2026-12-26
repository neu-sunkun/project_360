package com.workbench.notification;

import com.workbench.security.User;
import com.workbench.shared.Json;
import java.util.*;

/** Server-owned client event envelopes. Never accepts a browser-selected recipient or link. */
public final class ClientNotificationMessages {
  private ClientNotificationMessages() {}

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

  public static Map<String, Object> export(Map<String, Object> job) {
    String id = Json.text(job.get("id"));
    if("cdb-history".equals(job.get("report_key"))){
      String type=Json.text(Json.object(job.get("spec")).get("type"));
      var names=Map.of("individual","Individual","joint","Joint","corporate","Corporate","third-party","Third Party","estate-trustee","Estate & Trustee","da-sub","DA Sub Account");
      if(!names.containsKey(type)||!id.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))throw new IllegalArgumentException("Invalid CDB export notification");
      long count=((Number)job.getOrDefault("row_count",0)).longValue();
      return envelope(Json.object(job.get("principal")),"inhouse-systems","cdb-export-completed",id,"CDB report ready",names.get(type)+" CDB report is ready to download ("+String.format(Locale.US,"%,d",count)+" account"+(count==1?"":"s")+").","/clients/inhouse-systems/cdb/"+type+"/reports/exports/"+id);
    }
    if ("master-search".equals(job.get("report_key")))
      return envelope(
          Json.object(job.get("principal")),
          "master-search",
          "export-completed",
          id,
          "CSV export ready",
          "Your Master Search CSV is ready to download ("
              + String.format(
                  Locale.US, "%,d", ((Number) job.getOrDefault("row_count", 0)).longValue())
              + " rows).",
          "/clients/master-search/exports/" + id);
    if (!"pdpa-audit".equals(job.get("report_key")))
      throw new IllegalArgumentException("Unsupported client export notification");
    String action = Json.text(Json.object(job.get("spec")).get("action"));
    return envelope(
        Json.object(job.get("principal")),
        "inhouse-systems",
        "pdpa-report-downloaded",
        id,
        "PDPA report downloaded",
        "Consent "
            + (action.equals("CREATE")
                ? "Created"
                : action.equals("UPDATE") ? "Updated" : "Deleted")
            + " CSV transferred successfully ("
            + job.getOrDefault("row_count", 0)
            + " audit events).",
        "/clients/inhouse-systems/pdpa/reports/exports/" + id);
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
