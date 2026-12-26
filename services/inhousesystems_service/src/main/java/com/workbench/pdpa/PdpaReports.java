package com.workbench.pdpa;
import com.workbench.shared.*;import java.util.*;import org.springframework.stereotype.Component;
@Component public class PdpaReports {
 final AuditRepository audit;public PdpaReports(AuditRepository audit){this.audit=audit;}
  static final LinkedHashMap<String, String> FIELDS = new LinkedHashMap<>();

  static {
    FIELDS.put("consentDate", "Consent date");
    FIELDS.put("updatedDate", "Consent updated date");
    FIELDS.put("phoneIndicator", "Phone");
    FIELDS.put("textMessageIndicator", "Text message");
    FIELDS.put("faxIndicator", "Fax");
    FIELDS.put("remark", "Remark");
    FIELDS.put("updatedBy", "Record updated by");
    FIELDS.put("sourceUpdatedAt", "Record updated at (GMT+8)");
  }


 public List<Map<String,Object>> columns(Map<String,Object> spec) {
    List<Map<String, Object>> columns = new ArrayList<>();
    String[][] meta = {
      {"accountNumber", "Account number"},
      {"applicantIndex", "Applicant index"},
      {"action", "Action"},
      {"occurredAt", "Event timestamp (GMT+8)"},
      {"actorUsername", "Changed by"},
      {"actorProvider", "Login provider"},
      {"changedFields", "Changed fields"},
      {"id", "Audit event ID"},
      {"operationId", "Operation ID"},
      {"operationSize", "Consents in operation"}
    };
    for (String[] item : meta) columns.add(Json.map("key", item[0], "label", item[1]));
    for (String side : List.of("before", "after"))
      FIELDS.forEach(
          (field, label) ->
              columns.add(
                  Json.map(
                      "key",
                      side + "_" + field,
                      "label",
                      (side.equals("before") ? "Before" : "After") + ": " + label)));
    return columns;
  }


  public static Map<String, Object> row(Map<String, Object> event) {
    Map<String, Object> result = new LinkedHashMap<>(event);
    result.put(
        "action",
        Map.of(
                "CREATE",
                "Consent Created",
                "UPDATE",
                "Consent Updated",
                "DELETE",
                "Consent Deleted")
            .get(Json.text(event.get("action"))));
    result.put("occurredAt", BusinessTime.timestamp(event.get("occurredAt")));
    result.put(
        "changedFields",
        String.join(
            "; ",
            Json.array(event.get("changedFields")).stream()
                .map(k -> FIELDS.getOrDefault(Json.text(k), Json.text(k)))
                .toList()));
    for (String side : List.of("before", "after")) {
      Map<String, Object> snapshot = Json.object(event.get(side));
      for (String key : FIELDS.keySet()) {
        Object value = snapshot.get(key);
        if (key.endsWith("Indicator")) value = PdpaRepository.label(value);
        if (key.equals("sourceUpdatedAt")) value = BusinessTime.timestamp(value);
        result.put(side + "_" + key, value);
      }
    }
    return result;
  }


  public Object preview(Map<String, Object> body) {
    Map<String, Object> preview = Json.object(audit.preview(body));
    List<Map<String, Object>> columns = columns(body);
    List<Object> rows = new ArrayList<>();
    for (Map<String, Object> event : Json.objects(preview.get("items"))) {
      Map<String, Object> flat = row(event), projected = new LinkedHashMap<>();
      columns.forEach(
          c -> projected.put(Json.text(c.get("key")), flat.get(Json.text(c.get("key")))));
      rows.add(projected);
    }
    preview.put("columns", columns);
    preview.put("items", rows);
    return preview;
  }
}
