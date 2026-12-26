package com.workbench.mastersearch;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import java.util.function.Consumer;
import org.springframework.stereotype.Repository;

@Repository
public class SearchRepository {
  private final Database db;
  static final Map<String, Object> COLUMNS =
      Json.object(Resources.json("sql/mastersearch-columns.json"));
  private static final String CATEGORY = Resources.text("sql/gold-account-category.sql").strip();

  static String withCategory(String sql) {
    return sql.replace("{{gold_category}}", CATEGORY);
  }

  static final String SOURCE = " " + Resources.text("sql/mastersearch-source.sql"),
      // One account scope for Client 360 lists/categories and search/count/export.
      ELIGIBLE = Resources.text("sql/clientdata-eligible.sql");
  static final Set<String> DATES = Set.of("accountOpenDate", "idExpiryDate", "dateOfBirth");

  public SearchRepository(Database db) {
    this.db = db;
  }

  public Object sourceStatus() {
    return db.status("mastersearch");
  }

  public List<Object> columns() {
    return COLUMNS.entrySet().stream()
        .map(
            e -> (Object) Json.map("key", e.getKey(), "label", Json.array(e.getValue()).getFirst()))
        .toList();
  }

  static String column(String key) {
    if (!COLUMNS.containsKey(key))
      throw ApiException.bad("Unsupported Master Search column: " + key);
    return withCategory(Json.text(Json.array(COLUMNS.get(key)).get(1)));
  }

  public static Map<String, Object> definition(Map<String, Object> input) {
    List<Object> criteria = Json.array(input.get("criteria")),
        selected = Json.array(input.get("resultColumns"));
    if (criteria.isEmpty() || criteria.size() > 10)
      throw ApiException.bad("Add between 1 and 10 search criteria");
    if (selected.isEmpty() || selected.size() > 20)
      throw ApiException.bad("Select between 1 and 20 returned columns");
    if (new HashSet<>(selected).size() != selected.size()
        || selected.stream().anyMatch(s -> !COLUMNS.containsKey(Json.text(s))))
      throw ApiException.bad("Unsupported or duplicate returned column");
    List<Object> normalized = new ArrayList<>();
    for (Object raw : criteria) {
      Map<String, Object> term = Json.object(raw);
      String value = Json.text(term.get("value")).trim();
      if (!COLUMNS.containsKey(Json.text(term.get("column")))
          || !List.of("EXACT", "PATTERN").contains(Json.text(term.get("matchType"))))
        throw ApiException.bad("Unsupported search criterion");
      if (!(term.get("value") instanceof String) || value.isEmpty() || value.length() > 500)
        throw ApiException.bad("Each search value must contain 1 to 500 characters");
      normalized.add(
          Json.map(
              "column", term.get("column"), "matchType", term.get("matchType"), "value", value));
    }
    String combinator = Json.text(input.getOrDefault("combinator", "AND")),
        direction = Json.text(input.getOrDefault("sortDirection", "asc"));
    if (!List.of("AND", "OR").contains(combinator)
        || !COLUMNS.containsKey(Json.text(input.get("sortColumn")))
        || !List.of("asc", "desc").contains(direction))
      throw ApiException.bad("Unsupported search ordering or combination");
    return Json.map(
        "criteria",
        normalized,
        "combinator",
        combinator,
        "resultColumns",
        selected,
        "sortColumn",
        input.get("sortColumn"),
        "sortDirection",
        direction);
  }

  public static String pattern(String input) {
    String value =
        input
            .trim()
            .replace("^", "^^")
            .replace("%", "^%")
            .replace("_", "^_")
            .replace("*", "%")
            .replace("?", "_");
    return value.contains("%") || value.contains("_") ? value : "%" + value + "%";
  }

  record Selection(
      List<String> columns, List<Object> values, String where, String sort, String direction) {}

  static Selection selection(Map<String, Object> spec) {
    Map<String, Object> valid = definition(spec);
    List<Object> values = new ArrayList<>();
    List<String> terms = new ArrayList<>();
    for (Map<String, Object> criterion : Json.objects(valid.get("criteria"))) {
      boolean exact = "EXACT".equals(criterion.get("matchType"));
      values.add(exact ? criterion.get("value") : pattern(Json.text(criterion.get("value"))));
      terms.add(
          "upper(cast("
              + column(Json.text(criterion.get("column")))
              + " as varchar)) "
              + (exact ? "=" : "like")
              + " upper($"
              + values.size()
              + ")"
              + (exact ? "" : " escape '^'"));
    }
    return new Selection(
        Json.array(valid.get("resultColumns")).stream().map(Json::text).toList(),
        values,
        ELIGIBLE + " and (" + String.join(" " + valid.get("combinator") + " ", terms) + ")",
        column(Json.text(valid.get("sortColumn"))),
        Json.text(valid.get("sortDirection")));
  }

  static String projection(List<String> keys) {
    List<String> expressions = new ArrayList<>();
    for (int i = 0; i < keys.size(); i++) expressions.add(column(keys.get(i)) + " as result_" + i);
    return String.join(", ", expressions);
  }

  static Map<String, Object> row(Map<String, Object> raw, List<String> keys, boolean visible) {
    Map<String, Object> mapped = new LinkedHashMap<>();
    if (visible) mapped.put("__accountId", Json.nullableText(raw.get("search_account_id")));
    for (int i = 0; i < keys.size(); i++) {
      Object value = raw.get("result_" + i);
      mapped.put(keys.get(i), visible ? Json.nullableText(value) : value);
    }
    return mapped;
  }

  public Object search(Map<String, Object> input) {
    Selection s = selection(input);
    int size = Math.min(Math.max(Json.integer(input.get("size"), 50), 1), 100),
        page = Math.max(Json.integer(input.get("page"), 0), 0);
    List<Object> values = new ArrayList<>(s.values);
    values.add(size + 1);
    values.add(page * size);
    List<Map<String, Object>> rows =
        db.queryValues(
            "mastersearch",
            "select "
                + projection(s.columns)
                + ", a.account_id as search_account_id"
                + SOURCE
                + " where "
                + s.where
                + " order by "
                + s.sort
                + " "
                + s.direction
                + " nulls last, a.account_id limit $"
                + (values.size() - 1)
                + " offset $"
                + values.size(),
            values);
    Map<String, Object> result =
        Json.object(
            Pages.paged(
                rows.stream().map(r -> row(r, s.columns, true)).toList(), page, size));
    result.put("columns", s.columns);
    return result;
  }

  public long count(Map<String, Object> spec) {
    Selection s = selection(spec);
    return ((Number)
            db.queryValues(
                    "mastersearch", "select count(*) as total" + SOURCE + " where " + s.where, s.values)
                .getFirst()
                .get("total"))
        .longValue();
  }

  public void export(
      Map<String, Object> spec,
      Consumer<Map<String, Object>> sink,
      java.util.function.BooleanSupplier cancelled) {
    Selection s = selection(spec);
    db.transaction(
        "mastersearch",
        true,
        query -> {
          Object sortValue = null, accountId = null;
          while (true) {
            if (cancelled.getAsBoolean()) throw new IllegalStateException("Export interrupted");
            List<Object> values = new ArrayList<>(s.values);
            String after = "";
            if (accountId != null) {
              if (sortValue == null) {
                values.add(accountId);
                after = " and (" + s.sort + " is null and a.account_id > $" + values.size() + ")";
              } else {
                values.add(sortValue);
                int sortIndex = values.size();
                values.add(accountId);
                after =
                    " and ("
                        + s.sort
                        + (s.direction.equals("asc") ? " > " : " < ")
                        + "$"
                        + sortIndex
                        + " or ("
                        + s.sort
                        + " = $"
                        + sortIndex
                        + " and a.account_id > $"
                        + values.size()
                        + ") or "
                        + s.sort
                        + " is null)";
              }
            }
            values.add(2000);
            List<Map<String, Object>> rows =
                query.queryValues(
                    "select "
                        + projection(s.columns)
                        + ", "
                        + s.sort
                        + " as export_sort_value, a.account_id as export_account_id"
                        + SOURCE
                        + " where "
                        + s.where
                        + after
                        + " order by "
                        + s.sort
                        + " "
                        + s.direction
                        + " nulls last, a.account_id limit $"
                        + values.size(),
                    values);
            for (Map<String, Object> raw : rows) {
              if (cancelled.getAsBoolean()) throw new IllegalStateException("Export interrupted");
              sink.accept(row(raw, s.columns, false));
            }
            if (rows.size() < 2000) return null;
            Map<String, Object> last = rows.getLast();
            sortValue = last.get("export_sort_value");
            accountId = last.get("export_account_id");
            if (accountId == null) throw new IllegalStateException("Missing export account ID");
          }
        });
  }
}
