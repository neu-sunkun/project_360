package com.workbench.pdpa;

import com.workbench.shared.Pages;
import com.workbench.configuration.Database;
import com.workbench.pdpa.ConsentNotificationOutbox;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class PdpaRepository {
  private final Database db;
  private final AuditRepository audit;

  private static final String CATEGORY = Resources.text("sql/gold-account-category.sql").strip();

  static String sql(String key) {
    return Resources.text("sql/pdpa-" + key.toLowerCase() + ".sql").replace("{{gold_category}}", CATEGORY);
  }

  static final String SELECT = sql("select"),
      EXISTING = sql("existing_account_select"),
      AVAILABLE = sql("available_account_select"),
      ELIGIBLE = sql("available_account"),
      MATCH = sql("pdpa_account_match"),
      CARS = sql("cars_select"),
      STAMP = sql("cars_timestamp_utc"),
      FAMILY = sql("create_family_cte");

  public PdpaRepository(Database db, AuditRepository audit) {
    this.db = db;
    this.audit = audit;
  }

  interface Query {
    List<Map<String, Object>> rows(String sql, List<?> values);

    int change(String sql, List<?> values);
  }

  Query read() {
    return new Query() {
      public List<Map<String, Object>> rows(String sql, List<?> values) {
        return db.queryValues("pdpa", sql, values);
      }

      public int change(String sql, List<?> values) {
        return db.updateValues("pdpa", sql, values);
      }
    };
  }

  static Query in(Database.Session session) {
    return new Query() {
      public List<Map<String, Object>> rows(String sql, List<?> values) {
        return session.queryValues(sql, values);
      }

      public int change(String sql, List<?> values) {
        return session.updateValues(sql, values);
      }
    };
  }

  static List<Object> params(Object... values) {
    return new ArrayList<>(Arrays.asList(values));
  }

  static Object field(Map<String, Object> row, String key) {
    return row.getOrDefault(key, row.get(key.toLowerCase()));
  }

  public static Map<String, Object> normalize(Map<String, Object> input) {
    Map<String, Object> row = new LinkedHashMap<>(input);
    boolean consent = row.containsKey("consentIdNumber") || row.containsKey("applicantIndex");
    List<Object> fingerprint = new ArrayList<>();
    for (String key :
        List.of(
            "accountNumber",
            "applicantIndex",
            "consentIdNumber",
            "consentDate",
            "updatedDate",
            "phoneIndicator",
            "textMessageIndicator",
            "faxIndicator",
            "remark",
            "updatedBy",
            "revisionTimestamp")) {
      Object value = field(row, key);
      if (key.equals("consentIdNumber") && value == null) value = field(row, "idNumber");
      if (key.equals("revisionTimestamp") && value == null) value = field(row, "sourceUpdatedAt");
      fingerprint.add(value);
    }
    Object zone = field(row, "timestampTimezone");
    if (zone != null && !Json.text(zone).isEmpty()) fingerprint.add(zone);
    String revision = Json.hash(fingerprint);
    row.remove("consentIdNumber");
    row.remove("revisionTimestamp");
    row.remove("timestampTimezone");
    for (String key : List.of("phoneIndicator", "textMessageIndicator", "faxIndicator"))
      if (row.containsKey(key)) row.put(key + "Label", label(row.get(key)));
    if (consent) row.put("revision", revision);
    row.put("accountId", Json.nullableText(row.get("accountId")));
    row.put("clientId", Json.nullableText(row.get("clientId")));
    return row;
  }

  public static String label(Object value) {
    return "1".equals(Json.text(value)) ? "Yes" : "0".equals(Json.text(value)) ? "No" : null;
  }

  static String literal(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  public Object accounts(Map<String, String> input) {
    int page = Pages.page(input, "page", 0, 100000),
        size = Pages.page(input, "size", 50, 100);
    if (size < 1) throw ApiException.bad("Invalid PDPA account search");
    List<Object> values = params();
    List<String> where = new ArrayList<>(List.of(MATCH));
    String client = input.getOrDefault("clientId", "");
    if (!client.isBlank()) {
      values.add(client);
      where.add("cast(a.customer_id as varchar) = $" + values.size());
    }
    String search = input.getOrDefault("search", "").trim();
    if (search.length() > 200) throw ApiException.bad("Invalid PDPA account search");
    if (!search.isEmpty()) {
      values.add("%" + search.toUpperCase() + "%");
      String p = "$" + values.size();
      where.add(
          "(upper(coalesce(p.clino, '')) like "
              + p
              + " or upper(coalesce(p.nric, '')) like "
              + p
              + " or upper(coalesce(a.account_name, '')) like "
              + p
              + " or upper(coalesce(c.name, '')) like "
              + p
              + ")");
    }
    for (String key : List.of("accountCategory", "accountGroupCode")) {
      String value = input.getOrDefault(key, "").trim();
      if (value.length() > 100) throw ApiException.bad("Invalid PDPA account search");
      if (!value.isEmpty()) {
        values.add(value);
        where.add(
            (key.equals("accountCategory") ? CATEGORY : "trim(a.account_group_code)") + " = $"
                + values.size());
      }
    }
    values.add(size + 1);
    values.add(page * size);
    List<Map<String, Object>> rows =
        db.queryValues(
            "pdpa",
            SELECT
                + " where "
                + String.join(" and ", where)
                + " order by "
                + STAMP
                + " desc nulls last, p.clino, p.applicantindex limit $"
                + (values.size() - 1)
                + " offset $"
                + values.size(),
            values);
    return Pages.paged(
        rows.stream().map(PdpaRepository::normalize).toList(), page, size);
  }

  public Object dropdown(boolean groups) {
    String expression = groups ? "nullif(trim(a.account_group_code), '')" : CATEGORY;
    return db
        .query(
            "pdpa",
            "select distinct " + expression + " as value from gold.dim_account a where "
                + MATCH + " and " + expression + " is not null order by value")
        .stream()
        .map(r -> r.get("value"))
        .toList();
  }

  public Object suggestions(String prefix, boolean existing) {
    if (prefix.length() < 3 || prefix.length() > 50)
      throw ApiException.bad("Enter between 3 and 50 account-number characters");
    String query =
        existing
            ? EXISTING
                + " where p.clino like $1 order by p.clino,p.applicantindex,"
                + STAMP
                + " desc nulls last limit 11"
            : AVAILABLE
                + " where "
                + ELIGIBLE
                + " and a.account_number like $1 order by a.account_number,a.account_id limit 11";
    List<Map<String, Object>> rows = db.query("pdpa", query, literal(prefix.trim()) + "%");
    return Json.map(
        "items",
        rows.stream().limit(10).map(PdpaRepository::normalize).toList(),
        "hasMore",
        rows.size() > 10);
  }

  public Map<String, Object> available(String id) {
    List<Map<String, Object>> rows =
        db.query("pdpa", AVAILABLE + " where " + ELIGIBLE + " and a.account_id = $1 limit 1", id);
    return rows.isEmpty() ? null : normalize(rows.getFirst());
  }

  public Map<String, Object> existing(String key, Object applicant, boolean byId) {
    List<Object> values = params(key);
    String filter = applicant == null ? "p.applicantindex is null" : "p.applicantindex = $2";
    if (applicant != null) values.add(applicant);
    List<Map<String, Object>> rows =
        db.queryValues(
            "pdpa",
            EXISTING
                + " where "
                + (byId ? "a.account_id" : "p.clino")
                + " = $1 and "
                + filter
                + " order by "
                + STAMP
                + " desc nulls last limit 1",
            values);
    return rows.isEmpty() ? null : normalize(rows.getFirst());
  }

  public Object related(String id, Map<String, String> input) {
    int page = Pages.page(input, "page", 0, 100000),
        size = Pages.page(input, "size", 50, 100);
    if (size < 1) throw ApiException.bad("Invalid related-account request");
    Map<String, Object> chosen = available(id);
    if (chosen == null) return null;
    String nric = Json.text(chosen.get("idNumber")).trim();
    List<Map<String, Object>> rows =
        nric.isEmpty()
            ? List.of()
            : db.query(
                "pdpa",
                FAMILY
                    + " select * from family_accounts order by \"accountNumber\",\"accountId\""
                    + " limit $3 offset $4",
                chosen.get("accountNumber"),
                nric,
                size + 1,
                page * size);
    Map<String, Object> result =
        Json.object(
            Pages.paged(
                rows.stream().map(PdpaRepository::normalize).toList(), page, size));
    result.put("missingIdNumber", nric.isEmpty());
    return result;
  }

  public Object lookup(String identity) {
    if (identity.length() < 2 || identity.length() > 100)
      throw ApiException.bad("Enter a valid ID number");
    List<Map<String, Object>> rows =
        db.query(
            "pdpa",
            SELECT
                + " where upper(coalesce(nullif(trim(p.nric), ''), nullif(trim(c.id_number), ''),"
                + " nullif(trim(a.id_number), ''))) = upper(trim($1)) order by "
                + STAMP
                + " desc nulls last,p.clino,p.applicantindex limit 51",
            identity);
    return Json.map(
        "items",
        rows.stream().limit(50).map(PdpaRepository::normalize).toList(),
        "hasMore",
        rows.size() > 50);
  }

  static String key(Map<String, Object> row) {
    return Json.encode(Arrays.asList(field(row, "accountNumber"), field(row, "applicantIndex")));
  }

  static boolean same(Object a, Object b) {
    return Json.text(a).trim().equalsIgnoreCase(Json.text(b).trim());
  }

  static void validateTargets(List<Map<String, Object>> rows) {
    if (rows.size() > 1000)
      throw new ApiException(
          422, "Too many consent records for one operation. Contact your data administrator.");
    Set<String> keys = new HashSet<>();
    for (Map<String, Object> row : rows) {
      ConsentValues.bounded(field(row, "accountNumber"), "Stored account number", 7, false, 422);
      if (!keys.add(key(row)))
        throw new ApiException(
            409,
            "Related accounts contain duplicate consent records. Contact your data administrator.");
    }
  }

  static String targets(List<Map<String, Object>> rows, List<Object> values, String prefix) {
    List<String> filters = new ArrayList<>();
    for (Map<String, Object> row : rows) {
      values.add(field(row, "accountNumber"));
      String part = prefix + "clino = $" + values.size();
      Object applicant = field(row, "applicantIndex");
      if (applicant == null) part += " and " + prefix + "applicantindex is null";
      else {
        values.add(applicant);
        part += " and " + prefix + "applicantindex = $" + values.size();
      }
      filters.add("(" + part + ")");
    }
    return String.join(" or ", filters);
  }

  List<Map<String, Object>> overwrite(
      Query query,
      List<Map<String, Object>> records,
      String nric,
      Map<String, Object> definition,
      String by) {
    List<Map<String, Object>> changes = new ArrayList<>();
    for (int offset = 0; offset < records.size(); offset += 100) {
      List<Map<String, Object>> chunk =
          records.subList(offset, Math.min(offset + 100, records.size()));
      List<Object> values =
          params(
              definition.get("consentDate"),
              definition.get("phone"),
              definition.get("textMessage"),
              definition.get("fax"),
              definition.get("remark"),
              by,
              nric);
      String filter = targets(chunk, values, "");
      int updated =
          query.change(
              "update cars.pdpa_clients set consentdte = $1, consent_updateddte ="
                  + " TO_CHAR((statement_timestamp() AT TIME ZONE 'Asia/Singapore'), 'DD/MM/YYYY'),"
                  + " phoneind = $2, text_messageind = $3, faxind = $4, remark = $5,"
                  + " pdpa_updated_by = $6, pdpa_updated_date = (statement_timestamp() AT TIME ZONE"
                  + " 'Asia/Singapore'), timestamp_timezone = 'Asia/Singapore' where"
                  + " upper(trim(nric)) = upper($7) and ("
                  + filter
                  + ")",
              values);
      if (updated != chunk.size()) throw new IllegalStateException("Unexpected update count");
      List<Object> read = params(nric);
      String readFilter = targets(chunk, read, "p.");
      List<Map<String, Object>> saved =
          query.rows(
              CARS + " where upper(trim(p.nric)) = upper($1) and (" + readFilter + ")", read);
      validateTargets(saved);
      Map<String, Map<String, Object>> index = new HashMap<>();
      saved.forEach(r -> index.put(key(r), r));
      if (index.size() != chunk.size())
        throw new IllegalStateException("Updated consents could not be verified");
      for (Map<String, Object> before : chunk) {
        Map<String, Object> after = index.get(key(before));
        if (after == null) throw new IllegalStateException("Updated consent identity missing");
        changes.add(Json.map("action", "UPDATE", "before", before, "after", after));
      }
    }
    return changes;
  }

  List<Map<String, Object>> insert(
      Query query, List<String> numbers, String nric, Map<String, Object> definition, String by) {
    List<Map<String, Object>> changes = new ArrayList<>();
    for (int offset = 0; offset < numbers.size(); offset += 100) {
      List<String> chunk = numbers.subList(offset, Math.min(offset + 100, numbers.size()));
      List<Object> values = params();
      List<String> rows = new ArrayList<>();
      for (String number : chunk) {
        List<String> p = new ArrayList<>();
        for (Object value :
            params(
                number,
                nric,
                definition.get("consentDate"),
                by,
                definition.get("phone"),
                definition.get("textMessage"),
                definition.get("fax"),
                definition.get("remark"))) {
          values.add(value);
          p.add("$" + values.size());
        }
        rows.add(
            "("
                + p.get(0)
                + ", "
                + p.get(1)
                + ", "
                + p.get(2)
                + ", NULL, "
                + p.get(3)
                + ", (statement_timestamp() AT TIME ZONE 'Asia/Singapore'), "
                + String.join(", ", p.subList(4, 8))
                + ", 1, 'Asia/Singapore')");
      }
      int count =
          query.change(
              "insert into cars.pdpa_clients"
                  + " (clino,nric,consentdte,consent_updateddte,pdpa_updated_by,pdpa_updated_date,phoneind,text_messageind,faxind,remark,applicantindex,timestamp_timezone)"
                  + " values "
                  + String.join(", ", rows),
              values);
      if (count != chunk.size()) throw new IllegalStateException("Unexpected creation count");
      List<String> placeholders = new ArrayList<>();
      for (int i = 0; i < chunk.size(); i++) placeholders.add("$" + (i + 1));
      List<Map<String, Object>> saved =
          query.rows(
              CARS
                  + " where p.clino in ("
                  + String.join(", ", placeholders)
                  + ") and p.applicantindex = 1",
              chunk);
      validateTargets(saved);
      if (saved.size() != chunk.size()
          || saved.stream()
              .anyMatch(
                  r ->
                      !chunk.contains(field(r, "accountNumber"))
                          || !same(field(r, "consentIdNumber"), nric)))
        throw new IllegalStateException("Inserted consents could not be verified");
      for (Map<String, Object> after : saved)
        changes.add(Json.map("action", "CREATE", "before", null, "after", after));
    }
    return changes;
  }

  record CreationScope(
      List<Map<String, Object>> overwrites, List<String> missing, int accountCount) {}

  CreationScope creationScope(Query query, String number, String nric) {
    List<Map<String, Object>> related =
        query.rows(
            FAMILY
                + " select distinct \"accountNumber\" from family_accounts where"
                + " upper(\"idNumber\") = upper($2) order by \"accountNumber\" limit 1001",
            params(number, nric));
    List<Map<String, Object>> existing =
        query.rows(
            FAMILY
                + " "
                + CARS
                + " where p.clino = $1 or (p.clino = ANY ((select array_agg(\"accountNumber\") from"
                + " family_accounts)::text[]) and (upper(trim(p.nric)) = upper($2) or p.clino = ANY"
                + " ((select array_agg(\"accountNumber\") from family_accounts where"
                + " upper(\"idNumber\") = upper($2))::text[]))) order by p.clino,p.applicantindex"
                + " limit 2001",
            params(number, nric));
    if (existing.stream().anyMatch(r -> number.equals(field(r, "accountNumber"))))
      throw new ApiException(409, "This account already has a PDPA record. Use Edit to review it.");
    if (related.size() > 999 || existing.size() > 2000)
      throw new ApiException(
          422, "Too many related accounts for one creation. Contact your data administrator.");
    validateTargets(existing);
    List<Map<String, Object>> overwrites =
        existing.stream().filter(r -> same(field(r, "consentIdNumber"), nric)).toList();
    Set<String> numbers = new LinkedHashSet<>(List.of(number));
    related.forEach(r -> numbers.add(Json.text(field(r, "accountNumber"))));
    overwrites.forEach(r -> numbers.add(Json.text(field(r, "accountNumber"))));
    Set<String> matched = new HashSet<>();
    overwrites.forEach(r -> matched.add(Json.text(field(r, "accountNumber"))));
    List<String> missing = numbers.stream().filter(n -> !matched.contains(n)).toList();
    for (String item : missing) {
      ConsentValues.bounded(item, "Source account number", 7, false, 422);
      if (existing.stream()
          .anyMatch(
              r ->
                  item.equals(field(r, "accountNumber"))
                      && "1".equals(Json.text(field(r, "applicantIndex")))))
        throw new ApiException(
            409,
            "A related account's primary applicant belongs to a different identity. Contact your"
                + " data administrator before creating consents.");
    }
    if (missing.size() + overwrites.size() > 1000)
      throw new ApiException(
          422,
          "Too many related consent records for one creation. Contact your data administrator.");
    return new CreationScope(overwrites, missing, numbers.size());
  }

  void permission(String operation) {
    String rights =
        switch (operation) {
          case "CREATE" ->
              "'INSERT') and has_table_privilege(current_user, 'cars.pdpa_clients', 'UPDATE'";
          case "UPDATE" -> "'UPDATE'";
          default -> "'DELETE'";
        };
    boolean allowed =
        Boolean.TRUE.equals(
            db.query(
                    "pdpa",
                    "select has_table_privilege(current_user, 'cars.pdpa_clients', "
                        + rights
                        + ") and has_table_privilege(current_user, 'cars.pdpa_audit_log', 'INSERT')"
                        + " as allowed")
                .getFirst()
                .get("allowed"));
    if (!allowed)
      throw new ApiException(
          403,
          "PDPA operation requires consent write and audit INSERT permissions. Contact your"
              + " database administrator.");
  }

  public Object create(Map<String, Object> body, User user) {
    Map<String, Object> definition = ConsentValues.creation(body), context = audit.context(user);
    String by = ConsentValues.accountName(user);
    permission("CREATE");
    return db.transaction(
        "pdpa",
        false,
        session -> {
          Query query = in(session);
          query.change("LOCK TABLE cars.pdpa_clients IN SHARE ROW EXCLUSIVE MODE", params());
          query.change("SET LOCAL timezone TO 'UTC'", params());
          List<Map<String, Object>> source =
              query.rows(
                  AVAILABLE + " where a.account_id = $1 limit 1",
                  params(definition.get("accountId")));
          if (source.isEmpty())
            throw new ApiException(404, "The selected account no longer exists");
          String
              number =
                  ConsentValues.bounded(
                      field(source.getFirst(), "accountNumber"),
                      "Source account number",
                      7,
                      false,
                      422),
              nric =
                  ConsentValues.bounded(
                      field(source.getFirst(), "idNumber"),
                      "Source NRIC/Passport number",
                      50,
                      false,
                      422);
          CreationScope scope = creationScope(query, number, nric);
          List<Map<String, Object>> changes =
              new ArrayList<>(overwrite(query, scope.overwrites, nric, definition, by));
          changes.addAll(insert(query, scope.missing, nric, definition, by));
          List<Map<String, Object>> saved =
              query.rows(
                  EXISTING + " where p.clino = $1 and p.applicantindex = 1 limit 1",
                  params(number));
          if (saved.isEmpty())
            throw new IllegalStateException("Inserted consent could not be verified");
          audit.append(session, context, null, changes);
          Map<String, Object> result = normalize(saved.getFirst());
          result.put("operationId", context.get("operationId"));
          result.put(
              "batch",
              Json.map(
                  "createdRecords",
                  scope.missing.size(),
                  "updatedRecords",
                  scope.overwrites.size(),
                  "accountCount",
                  scope.accountCount));
          ConsentNotificationOutbox.capture(session, user, "CREATE", result);
          return result;
        });
  }

  record Scope(
      String nric,
      List<Map<String, Object>> records,
      List<Map<String, Object>> raw,
      String revision,
      int count,
      int accounts) {}

  Scope scope(Query query, Map<String, Object> definition, String operation) {
    List<Object> values = params(definition.get("accountNumber"));
    Object applicant = definition.get("applicantIndex");
    String selectedApplicant =
        applicant == null ? "p.applicantindex is null" : "p.applicantindex = $2";
    if (applicant != null) values.add(applicant);
    List<Map<String, Object>> selected =
        query.rows(CARS + " where p.clino = $1 and " + selectedApplicant + " limit 2", values);
    if (selected.isEmpty())
      throw new ApiException(404, "The selected PDPA consent record no longer exists");
    if (selected.size() != 1)
      throw new ApiException(
          409,
          "Multiple consent records share this account and applicant. Contact your data"
              + " administrator before "
              + operation
              + ".");
    Map<String, Object> record = normalize(selected.getFirst());
    if (!Objects.equals(record.get("revision"), definition.get("revision")))
      throw new ApiException(
          409, "The selected consent has changed. Reselect the account before " + operation + ".");
    String nric =
        ConsentValues.bounded(
            field(selected.getFirst(), "consentIdNumber"),
            "Stored NRIC/Passport number",
            50,
            false,
            422);
    List<Object> relatedValues = params(definition.get("accountNumber"), nric);
    selectedApplicant = applicant == null ? "p.applicantindex is null" : "p.applicantindex = $3";
    if (applicant != null) relatedValues.add(applicant);
    String status =
        operation.equals("deleting")
            ? ""
            : " and not exists (select 1 from gold.dim_account a where a.account_number = p.clino"
                + " and upper(trim(coalesce(a.account_status, ''))) = 'CLOSED')";
    List<Map<String, Object>> related =
        query.rows(
            CARS
                + " where not (p.clino = $1 and coalesce("
                + selectedApplicant
                + ", false)) and upper(trim(p.nric)) = upper($2) and exists (select 1 from"
                + " gold.dim_account a where a.account_number = p.clino)"
                + status
                + " order by p.clino,p.applicantindex limit 1001",
            relatedValues);
    if (related.size() > 999)
      throw new ApiException(
          422,
          "Too many related consent records for a single operation. Contact your data"
              + " administrator.");
    List<Map<String, Object>> raw = new ArrayList<>(selected);
    raw.addAll(related);
    validateTargets(raw);
    List<Map<String, Object>> records = raw.stream().map(PdpaRepository::normalize).toList();
    List<List<Object>> fingerprints = new ArrayList<>();
    for (Map<String, Object> item : records)
      fingerprints.add(
          Arrays.asList(
              item.get("accountNumber"), item.get("applicantIndex"), item.get("revision")));
    fingerprints.sort(Comparator.comparing(Json::encode));
    return new Scope(
        nric,
        records,
        raw,
        Json.hash(fingerprints),
        records.size(),
        (int) records.stream().map(r -> r.get("accountNumber")).distinct().count());
  }

  public Object preview(Map<String, Object> body, boolean deleting) {
    Scope scope =
        scope(read(), ConsentValues.deletion(body, true), deleting ? "deleting" : "updating");
    List<Object> rows = new ArrayList<>();
    for (int i = deleting ? 0 : 1; i < scope.records.size(); i++) {
      Map<String, Object> record = scope.records.get(i);
      Map<String, Object> row =
          Json.map(
              "accountNumber",
              record.get("accountNumber"),
              "applicantIndex",
              record.get("applicantIndex"));
      if (deleting) row.put("selected", i == 0);
      rows.add(row);
    }
    Map<String, Object> result =
        Json.map("recordCount", scope.count, "accountCount", scope.accounts, "items", rows);
    if (deleting) result.put("scopeRevision", scope.revision);
    return result;
  }

  public Object update(Map<String, Object> body, User user) {
    Map<String, Object> definition = ConsentValues.update(body), context = audit.context(user);
    String by = ConsentValues.accountName(user);
    permission("UPDATE");
    return db.transaction(
        "pdpa",
        false,
        session -> {
          Query query = in(session);
          query.change("LOCK TABLE cars.pdpa_clients IN SHARE ROW EXCLUSIVE MODE", params());
          query.change("SET LOCAL timezone TO 'UTC'", params());
          Scope scope = scope(query, definition, "updating");
          List<Map<String, Object>> changes =
              overwrite(query, scope.raw, scope.nric, definition, by);
          List<Object> values = params(definition.get("accountNumber"));
          String filter =
              definition.get("applicantIndex") == null
                  ? "p.applicantindex is null"
                  : "p.applicantindex = $2";
          if (definition.get("applicantIndex") != null)
            values.add(definition.get("applicantIndex"));
          List<Map<String, Object>> saved =
              query.rows(EXISTING + " where p.clino = $1 and " + filter + " limit 1", values);
          if (saved.isEmpty())
            throw new IllegalStateException("Updated consent could not be verified");
          audit.append(session, context, "UPDATE", changes);
          Map<String, Object> result = normalize(saved.getFirst());
          result.put("operationId", context.get("operationId"));
          result.put(
              "batch", Json.map("updatedRecords", scope.count, "accountCount", scope.accounts));
          ConsentNotificationOutbox.capture(session, user, "UPDATE", result);
          return result;
        });
  }

  public Object delete(Map<String, Object> body, User user) {
    Map<String, Object> definition = ConsentValues.deletion(body, false),
        context = audit.context(user);
    permission("DELETE");
    return db.transaction(
        "pdpa",
        false,
        session -> {
          Query query = in(session);
          query.change("LOCK TABLE cars.pdpa_clients IN SHARE ROW EXCLUSIVE MODE", params());
          query.change("SET LOCAL timezone TO 'UTC'", params());
          Scope scope = scope(query, definition, "deleting");
          if (!Objects.equals(scope.revision, definition.get("scopeRevision")))
            throw new ApiException(
                409,
                "The accounts or consents have changed since your review. Review the deletion again"
                    + " before confirming.");
          List<Object> values = params(scope.nric);
          String filter = targets(scope.records, values, "");
          int count =
              query.change(
                  "delete from cars.pdpa_clients where upper(trim(nric)) = upper($1) and ("
                      + filter
                      + ")",
                  values);
          if (count != scope.count) throw new IllegalStateException("Unexpected deletion count");
          List<Map<String, Object>> changes =
              scope.raw.stream().map(r -> Json.map("before", r, "after", null)).toList();
          audit.append(session, context, "DELETE", changes);
          Map<String, Object> result =
              Json.map(
                  "deletedRecords",
                  scope.count,
                  "deletedAccounts",
                  scope.accounts,
                  "operationId",
                  context.get("operationId"));
          ConsentNotificationOutbox.capture(session, user, "DELETE", result);
          return result;
        });
  }
}
