package com.workbench.pdpa;

import com.workbench.configuration.Database;
import com.workbench.reports.AccountReportLifecycle;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {
  private final Database db;
  static final List<String> CONSENT =
      List.of(
          "consentDate",
          "updatedDate",
          "phoneIndicator",
          "textMessageIndicator",
          "faxIndicator",
          "remark");
  static final List<String> FIELDS =
      List.of(
          "accountNumber",
          "applicantIndex",
          "consentDate",
          "updatedDate",
          "phoneIndicator",
          "textMessageIndicator",
          "faxIndicator",
          "remark",
          "updatedBy");
  static final String UTC = Resources.text("sql/pdpaaudit-utc_occurred.sql"),
      METADATA = Resources.text("sql/pdpaaudit-metadata.sql");

  public AuditRepository(Database db) {
    this.db = db;
  }

  public Map<String, Object> context(User user) {
    return Json.map(
        "operationId",
        UUID.randomUUID().toString(),
        "username",
        ConsentValues.accountName(user),
        "subject",
        ConsentValues.bounded(user.oid(), "Authenticated user ID", 256, false, 422),
        "provider",
        ConsentValues.bounded(user.provider(), "Authentication provider", 64, false, 422));
  }

  static Object get(Map<String, Object> row, String key) {
    return row.getOrDefault(key, row.get(key.toLowerCase()));
  }

  public static Map<String, Object> snapshot(Map<String, Object> row) {
    if (row == null) return null;
    Map<String, Object> result = new LinkedHashMap<>();
    for (String key : FIELDS) result.put(key, get(row, key));
    Object raw = get(row, "revisionTimestamp");
    if (raw == null) raw = get(row, "sourceUpdatedAt");
    String text = Json.nullableText(raw);
    if ("Asia/Singapore".equals(get(row, "timestampTimezone"))
        && text != null
        && !text.matches(".*(Z|[+-]\\d{2}:\\d{2})$")) text = text.replace(" ", "T") + "+08:00";
    result.put("sourceUpdatedAt", text);
    return result;
  }

  public static List<String> changed(Map<String, Object> before, Map<String, Object> after) {
    return before == null || after == null
        ? CONSENT
        : CONSENT.stream().filter(k -> !Objects.equals(before.get(k), after.get(k))).toList();
  }

  static String boundedJson(Object value, int max) {
    if (value == null) return null;
    String serialized = Json.encode(value);
    if (serialized.getBytes(StandardCharsets.UTF_8).length > max)
      throw new IllegalStateException("Audit snapshot exceeds database limit");
    return serialized;
  }

  public void append(
      Database.Session session,
      Map<String, Object> context,
      String action,
      List<Map<String, Object>> changes) {
    if (changes.isEmpty()) throw new IllegalStateException("Empty audit operation");
    for (Map<String, Object> change : changes) {
      String event = action == null ? Json.text(change.get("action")) : action;
      if (!List.of("CREATE", "UPDATE", "DELETE").contains(event))
        throw new IllegalStateException("Invalid audit operation");
      Map<String, Object>
          before =
              change.get("before") == null ? null : snapshot(Json.object(change.get("before"))),
          after = change.get("after") == null ? null : snapshot(Json.object(change.get("after")));
      if ((event.equals("CREATE") && (before != null || after == null))
          || (event.equals("UPDATE") && (before == null || after == null))
          || (event.equals("DELETE") && (before == null || after != null)))
        throw new IllegalStateException("Audit snapshot mismatch");
      Map<String, Object> identity = after != null ? after : before;
      if (before != null
          && after != null
          && (!Objects.equals(before.get("accountNumber"), after.get("accountNumber"))
              || !Objects.equals(before.get("applicantIndex"), after.get("applicantIndex"))))
        throw new IllegalStateException("Audit identity mismatch");
      String number =
          ConsentValues.bounded(
              identity.get("accountNumber"), "Audit account number", 7, false, 422);
      int count =
          session.update(
              "insert into cars.pdpa_audit_log"
                  + " (audit_id,operation_id,action,account_number,applicant_index,occurred_at,actor_subject,actor_provider,actor_username,snapshot_version,before_values,after_values,changed_fields,operation_size,timestamp_timezone)"
                  + " values ($1,$2,$3,$4,$5,(statement_timestamp() AT TIME ZONE"
                  + " 'Asia/Singapore'),$6,$7,$8,1,$9,$10,$11,$12,'Asia/Singapore')",
              UUID.randomUUID().toString(),
              context.get("operationId"),
              event,
              number,
              identity.get("applicantIndex"),
              context.get("subject"),
              context.get("provider"),
              context.get("username"),
              boundedJson(before, 8192),
              boundedJson(after, 8192),
              boundedJson(changed(before, after), 1024),
              changes.size());
      if (count != 1) throw new IllegalStateException("Audit did not persist affected consent");
    }
  }

  public static Map<String, Object> validate(Map<String, Object> body) {
    if (!Set.of(
            "accountNumber",
            "actorUsername",
            "action",
            "dateFrom",
            "dateTo",
            "page",
            "size",
            "operationId")
        .containsAll(body.keySet())) throw ApiException.bad("Invalid audit history search");
    String
        account =
            Optional.ofNullable(
                    ConsentValues.bounded(
                        body.get("accountNumber"), "Account number", 7, true, 400))
                .orElse(""),
        actor =
            Optional.ofNullable(
                    ConsentValues.bounded(body.get("actorUsername"), "Changed by", 50, true, 400))
                .orElse(""),
        action = Json.text(body.get("action")),
        operation = Json.text(body.get("operationId"));
    if (!List.of("", "CREATE", "UPDATE", "DELETE").contains(action))
      throw ApiException.bad("Invalid audit action");
    if (!operation.isEmpty()
        && !operation.matches(
            "[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-4[a-fA-F0-9]{3}-[89abAB][a-fA-F0-9]{3}-[a-fA-F0-9]{12}"))
      throw ApiException.bad("Invalid audit operation ID");
    String from = validDay(body.get("dateFrom")), to = validDay(body.get("dateTo"));
    if (!from.isEmpty() && !to.isEmpty() && from.compareTo(to) > 0)
      throw ApiException.bad("From date must not be after To date");
    int page = Json.integer(body.get("page"), 0), size = Json.integer(body.get("size"), 50);
    if (page < 0 || page > 100000 || size < 1 || size > 100)
      throw ApiException.bad("Invalid audit history page");
    Map<String, Object> result =
        Json.map(
            "accountNumber",
            account,
            "actorUsername",
            actor,
            "action",
            action,
            "dateFrom",
            from,
            "dateTo",
            to,
            "page",
            page,
            "size",
            size);
    if (!operation.isEmpty()) result.put("operationId", operation);
    return result;
  }

  static String validDay(Object value) {
    String text = Json.text(value);
    if (text.isEmpty()) return "";
    try {
      if (!(value instanceof String)
          || !text.matches("\\d{4}-\\d{2}-\\d{2}")
          || LocalDate.parse(text).getYear() < 1) throw new IllegalArgumentException();
      return text;
    } catch (Exception e) {
      throw ApiException.bad("Enter valid audit filter dates");
    }
  }

  record Filter(List<Object> values, List<String> terms) {}

  static Filter filter(Map<String, Object> criteria) {
    List<Object> values = new ArrayList<>();
    List<String> terms = new ArrayList<>();
    for (String key : List.of("accountNumber", "actorUsername", "action", "operationId")) {
      String text = Json.text(criteria.get(key));
      if (text.isEmpty()) continue;
      values.add(
          key.equals("accountNumber") || key.equals("actorUsername")
              ? "%" + PdpaRepository.literal(text) + "%"
              : text);
      String column =
          switch (key) {
            case "accountNumber" -> "account_number";
            case "actorUsername" -> "actor_username";
            case "operationId" -> "operation_id";
            default -> "action";
          };
      terms.add(
          key.equals("actorUsername")
              ? "upper(actor_username) like upper($" + values.size() + ")"
              : column + (key.equals("accountNumber") ? " like $" : " = $") + values.size());
    }
    for (String key : List.of("dateFrom", "dateTo")) {
      String text = Json.text(criteria.get(key));
      if (text.isEmpty()) continue;
      LocalDate date = LocalDate.parse(text);
      boolean end = key.equals("dateTo");
      if (end) date = date.plusDays(1);
      String local = date + "T00:00:00.000",
          utc = date.atStartOfDay(ZoneId.of("Asia/Singapore")).toInstant().toString(),
          operator = end ? "<" : ">=";
      values.add(local);
      values.add(utc);
      terms.add(
          "((timestamp_timezone = 'Asia/Singapore' and occurred_at "
              + operator
              + " cast($"
              + (values.size() - 1)
              + " as timestamp)) or (coalesce(timestamp_timezone, 'UTC') <> 'Asia/Singapore' and"
              + " occurred_at "
              + operator
              + " cast($"
              + values.size()
              + " as timestamp)))");
    }
    return new Filter(values, terms);
  }

  static Object parsed(Object value) {
    return value instanceof String text ? Json.decode(text) : value;
  }

  public static Map<String, Object> map(Map<String, Object> row, boolean detail) {
    Map<String, Object> result =
        Json.map(
            "id",
            row.get("audit_id"),
            "operationId",
            row.get("operation_id"),
            "action",
            row.get("action"),
            "accountNumber",
            row.get("account_number"),
            "applicantIndex",
            row.get("applicant_index"),
            "occurredAt",
            row.get("occurred_at"),
            "actorSubject",
            row.get("actor_subject"),
            "actorProvider",
            row.get("actor_provider"),
            "actorUsername",
            row.get("actor_username"),
            "snapshotVersion",
            row.get("snapshot_version"),
            "changedFields",
            parsed(row.get("changed_fields")),
            "operationSize",
            row.get("operation_size"));
    if (detail) {
      result.put("before", parsed(row.get("before_values")));
      result.put("after", parsed(row.get("after_values")));
    }
    return result;
  }

  public Object search(Map<String, Object> body) {
    Map<String, Object> spec = validate(body);
    Filter f = filter(spec);
    int size = Json.integer(spec.get("size"), 50), page = Json.integer(spec.get("page"), 0);
    f.values.add(size + 1);
    f.values.add(page * size);
    List<Map<String, Object>> rows =
        db.queryValues(
            "pdpa",
            "select "
                + METADATA
                + " from cars.pdpa_audit_log "
                + (f.terms.isEmpty() ? "" : "where " + String.join(" and ", f.terms))
                + " order by "
                + UTC
                + " desc,audit_id desc limit $"
                + (f.values.size() - 1)
                + " offset $"
                + f.values.size(),
            f.values);
    return Pages.paged(
        rows.stream().map(r -> map(r, false)).toList(), page, size);
  }

  public Object event(String id) {
    if (!id.matches(
        "[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-4[a-fA-F0-9]{3}-[89abAB][a-fA-F0-9]{3}-[a-fA-F0-9]{12}"))
      throw ApiException.bad("Invalid audit event ID");
    List<Map<String, Object>> rows =
        db.query(
            "pdpa",
            "select "
                + METADATA
                + ",before_values,after_values from cars.pdpa_audit_log where audit_id = $1 limit"
                + " 1",
            id);
    return rows.isEmpty() ? null : map(rows.getFirst(), true);
  }

  public static Map<String, Object> reportDefinition(Map<String, Object> body) {
    if (!Set.of("action", "startDate", "endDate", "cutoff").containsAll(body.keySet())
        || !List.of("CREATE", "UPDATE", "DELETE").contains(Json.text(body.get("action"))))
      throw ApiException.bad("Select a valid PDPA report type");
    String end = validDay(body.get("endDate")), start = validDay(body.get("startDate"));
    if (end.isEmpty()) throw ApiException.bad("End date is required");
    if (start.isEmpty()) start = end;
    if (start.compareTo(end) > 0) throw ApiException.bad("From date must not be after To date");
    Map<String, Object> spec =
        Json.map("action", body.get("action"), "startDate", start, "endDate", end);
    if (body.containsKey("cutoff")) {
      String cutoff = Json.text(body.get("cutoff"));
      if (!cutoff.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{6}Z"))
        throw ApiException.bad("Invalid PDPA report cutoff");
      try {
        Instant.parse(cutoff);
      } catch (Exception e) {
        throw ApiException.bad("Invalid PDPA report cutoff");
      }
      spec.put("cutoff", cutoff);
    }
    return spec;
  }

  public String cutoff() {
    return Json.text(
        db.query(
                "pdpa",
                "select TO_CHAR((statement_timestamp() AT TIME ZONE 'UTC'),"
                    + " 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"') as cutoff")
            .getFirst()
            .get("cutoff"));
  }

  Filter reportFilter(Map<String, Object> body, String cutoff) {
    Map<String, Object> spec = reportDefinition(body);
    Filter f =
        filter(
            Json.map(
                "dateFrom",
                spec.get("startDate"),
                "dateTo",
                spec.get("endDate")));
    f.values.add(cutoff);
    f.terms.add("(" + UTC + ") <= cast($" + f.values.size() + " as timestamp)");
    f.values.add(spec.get("action"));
    f.terms.add("report_action = $" + f.values.size());
    return f;
  }

  private static String reportLifecycle() {
    return AccountReportLifecycle.classification(
        "select audit_id, operation_id, account_number, action, (" + UTC + ") as event_at"
            + " from cars.pdpa_audit_log where (" + UTC + ") >= cast($2 as timestamp)",
        "select clino as account_number, count(*) as records from cars.pdpa_clients group by clino");
  }

  private static final String REPORT_SOURCE =
      " from cars.pdpa_audit_log join classified_events using (audit_id) where ";

  public long count(Map<String, Object> body, String cutoff) {
    Filter f = reportFilter(body, cutoff);
    return ((Number)
            db.queryValues(
                    "pdpa",
                    reportLifecycle() + "select count(*) as total" + REPORT_SOURCE
                        + String.join(" and ", f.terms),
                    f.values)
                .getFirst()
                .get("total"))
        .longValue();
  }

  public void report(
      Map<String, Object> spec,
      String cutoff,
      int batch,
      Consumer<Map<String, Object>> sink,
      BooleanSupplier cancelled) {
    String cursorAt = null, cursorId = null;
    while (true) {
      if (cancelled.getAsBoolean()) throw new IllegalStateException("Export interrupted");
      Filter f = reportFilter(spec, cutoff);
      if (cursorId != null) {
        f.values.add(cursorAt);
        f.values.add(cursorId);
        f.terms.add(
            "(("
                + UTC
                + ") > cast($"
                + (f.values.size() - 1)
                + " as timestamp) or (("
                + UTC
                + ") = cast($"
                + (f.values.size() - 1)
                + " as timestamp) and audit_id > $"
                + f.values.size()
                + "))");
      }
      f.values.add(batch);
      List<Map<String, Object>> rows =
          db.queryValues(
              "pdpa",
              reportLifecycle() + "select "
                  + METADATA
                  + ",before_values,after_values,TO_CHAR("
                  + UTC
                  + ", 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"') as cursor_at"
                  + REPORT_SOURCE
                  + String.join(" and ", f.terms)
                  + " order by "
                  + UTC
                  + " asc,audit_id asc limit $"
                  + f.values.size(),
              f.values);
      for (Map<String, Object> row : rows) {
        if (cancelled.getAsBoolean()) throw new IllegalStateException("Export interrupted");
        sink.accept(map(row, true));
      }
      if (rows.size() < batch) return;
      Map<String, Object> last = rows.getLast();
      String next = Json.text(last.get("cursor_at")), id = Json.text(last.get("audit_id"));
      if (Objects.equals(cursorAt, next) && Objects.equals(cursorId, id))
        throw new IllegalStateException("Audit cursor did not advance");
      cursorAt = next;
      cursorId = id;
    }
  }

  static class PreviewComplete extends RuntimeException {}

  public Object preview(Map<String, Object> body) {
    Map<String, Object> spec = reportDefinition(body);
    String cutoff = cutoff();
    spec.put("cutoff", cutoff);
    long total = count(spec, cutoff);
    List<Map<String, Object>> rows = new ArrayList<>();
    try {
      report(
          spec,
          cutoff,
          50,
          event -> {
            rows.add(event);
            if (rows.size() == 50) throw new PreviewComplete();
          },
          () -> false);
    } catch (PreviewComplete complete) {
    }
    return Json.map("parameters", spec, "items", rows, "totalCount", total, "limit", 50);
  }
}
