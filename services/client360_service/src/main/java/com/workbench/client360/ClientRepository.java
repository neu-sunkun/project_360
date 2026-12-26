package com.workbench.client360;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ClientRepository {
  final Database db;
  private static final String CATEGORY = Resources.text("sql/gold-account-category.sql").strip();
  private static final String PRIMARY_CUSTOMER = "left join ca.dim_customer c on c.customer_id = a.customer_id";

  static final String SUMMARY = withCategory(Resources.text("sql/clientdata-summary_select.sql")),
      DETAIL = Resources.text("sql/clientdata-detail_select.sql"),
      ELIGIBLE = Resources.text("sql/clientdata-eligible.sql");
  private static final String JOINT_ACCOUNT = CATEGORY + " = 'JOINT'";
  private static String withCategory(String sql) {
    return sql.replace("{{gold_category}}", CATEGORY);
  }

  private static final String ACCOUNT_DETAIL = withCategory(DETAIL.formatted(
      """
      , case when %s then (
        select jsonb_agg(jsonb_build_object(
            'clientId', applicant.customer_id::text,
            'fullName', applicant.name,
            'applicantNumber', applicant.position) order by applicant.position)
        from (
          select person.customer_id, person.name, min(link.position) as position
          from (values (a.customer_id, 1), (a.joint_account_customer_id_linkage_1, 2),
              (a.joint_account_customer_id_linkage_2, 3)) link(customer_id, position)
          join ca.dim_customer person using (customer_id)
          group by person.customer_id, person.name
        ) applicant
      ) end as "linkedClients"
      """.formatted(JOINT_ACCOUNT),
      PRIMARY_CUSTOMER));
  private static final String CLIENT_DETAIL = withCategory(DETAIL.formatted(
      ", a.customer_id = c.customer_id as \"mainApplicant\"",
      """
      join ca.dim_customer c on c.customer_id = a.customer_id
        or (%s and (c.customer_id = a.joint_account_customer_id_linkage_1
          or c.customer_id = a.joint_account_customer_id_linkage_2))
      """.formatted(JOINT_ACCOUNT)));
  static final String CONTACT_DETAIL = withCategory(DETAIL.formatted("", PRIMARY_CUSTOMER));
  static final String LATEST = "lastUpdated";
  static final String RECENT_SUMMARY = """
      with latest as (
        select subject.client_event, subject.id, max(event.observed_at) as observed_at
        from ca.account_deltas event
        cross join lateral (values
          (true, (event.old_values->>'customer_id')::integer),
          (true, (event.new_values->>'customer_id')::integer),
          (false, event.account_id)
        ) subject(client_event, id)
        where subject.id is not null
        group by subject.client_event, subject.id
      )
      """ + SUMMARY.replaceFirst("^select ", "select latest.observed_at as \"lastUpdatedAt\", ")
      + "\n" + """
        left join latest on latest.client_event = (c.customer_id is not null)
          and latest.id = coalesce(c.customer_id, a.account_id)
        """;
  static final Map<String, Object> SORTS = Json.object(Resources.json("sql/clientdata-sorts.json"));
  static final List<String> SUMMARY_FIELDS =
      Json.array(Resources.json("sql/clientdata-summary_fields.json")).stream()
          .map(Json::text)
          .toList();

  public ClientRepository(Database db) {
    this.db = db;
  }

  public Map<String, Object> list(Map<String, String> params) {
    String sort = params.getOrDefault("sort", LATEST);
    boolean recent = LATEST.equals(sort);
    String direction = params.getOrDefault("direction", recent ? "desc" : "asc").toLowerCase(Locale.ROOT);
    if (!SORTS.containsKey(sort) || !List.of("asc", "desc").contains(direction))
      throw ApiException.bad("Unsupported account-list ordering");
    int page = page(params, "page", 0, 100000), size = page(params, "size", 50, 100);
    List<Object> values = new ArrayList<>();
    String where = ELIGIBLE;
    String search = params.getOrDefault("search", "").trim();
    if (!search.isEmpty()) {
      String pattern = "%" + search.toUpperCase() + "%";
      List<String> terms = new ArrayList<>();
      for (String expression :
          List.of(
              "upper(coalesce(c.name, ''))",
              "upper(coalesce(c.id_number, a.id_number, ''))",
              "upper(coalesce(a.account_name, ''))",
              "upper(coalesce(a.account_number, ''))",
              "cast(c.customer_id as varchar)")) {
        values.add(pattern);
        terms.add(expression + " like $" + values.size());
      }
      where += " and (" + String.join(" or ", terms) + ")";
    }
    String category = params.getOrDefault("accountCategory", "").trim();
    if (!category.isEmpty()) {
      values.add(category);
      where += " and " + CATEGORY + " = $" + values.size();
    }
    values.add(size + 1);
    values.add(page * size);
    List<Map<String, Object>> rows;
    boolean recencyAvailable = true;
    try {
      rows = listRows(recent ? RECENT_SUMMARY : SUMMARY, where, sort, direction, values);
    } catch (Database.DatabaseFailure failure) {
      if (!recent || !GoldHistory.unavailable(failure)) throw failure;
      rows = listRows(SUMMARY, where, "clientName", "asc", values);
      recencyAvailable = false;
    }
    var result = paged(rows.stream().map(this::summary).toList(), page, size);
    if (recent) result.put("recencyAvailable", recencyAvailable);
    return result;
  }

  private List<Map<String, Object>> listRows(
      String summary, String where, String sort, String direction, List<Object> values) {
    return db.queryValues("gold", summary + " where " + where + " order by " + withCategory(Json.text(SORTS.get(sort)))
        + " " + direction + " nulls last, coalesce(c.name, a.account_name), a.account_number, a.account_id"
        + " limit $" + (values.size() - 1) + " offset $" + values.size(), values);
  }

  public List<String> categories() {
    return db
        .query(
            "gold",
            "select distinct " + CATEGORY + " as category from ca.dim_account a where "
                + ELIGIBLE
                + " and " + CATEGORY + " is not null order by"
                + " category")
        .stream()
        .map(r -> Json.text(r.get("category")))
        .toList();
  }

  Map<String, Object> summary(Map<String, Object> input) {
    Map<String, Object> row = new LinkedHashMap<>(input);
    row.put("accountId", Json.nullableText(row.get("accountId")));
    row.put("clientId", Json.nullableText(row.get("clientId")));
    return row;
  }

  Map<String, Object> detail(Map<String, Object> input) {
    Map<String, Object> row = summary(input);
    row.put("clientKey", Json.nullableText(row.get("clientKey")));
    for (String base : List.of("residential", "correspondence", "dealer")) {
      String address =
          List.of("Address", "PostalCode", "State", "Country").stream()
              .map(s -> Json.text(row.get(base + s)).trim())
              .filter(s -> !s.isEmpty())
              .reduce((a, b) -> a + ", " + b)
              .orElse(null);
      row.put(base + "Address", address);
    }
    Object active = row.get("dealerIsActive");
    row.put(
        "dealerStatus",
        active == null ? null : Boolean.TRUE.equals(active) ? "Active" : "Inactive");
    return row;
  }

  public Map<String, Object> account(String id) {
    List<Map<String, Object>> rows = db.query("gold", ACCOUNT_DETAIL + " where a.account_id = $1", id);
    if (rows.isEmpty()) return null;
    Map<String, Object> row = detail(rows.getFirst());
    try {
      row.put("accountSegregationCode", segregation(Json.text(row.get("accountNumber"))));
      row.put("accountSegregationAvailable", true);
    } catch (Exception e) {
      row.put("accountSegregationCode", null);
      row.put("accountSegregationAvailable", false);
    }
    return row;
  }

  public Map<String, Object> client(String id, boolean byAccount) {
    int recordId;
    try {
      recordId = Integer.parseInt(id);
    } catch (NumberFormatException invalid) {
      return null;
    }
    String where =
        byAccount
            ? "c.customer_id = (select selected.customer_id from ca.dim_account selected where"
                + " selected.account_id = $1 limit 1)"
            : "c.customer_id = $1";
    List<Map<String, Object>> rows =
        db.query(
            "gold", CLIENT_DETAIL + " where " + where + " order by a.account_number, a.account_id", recordId);
    if (rows.isEmpty()) return null;
    List<Map<String, Object>> accounts =
        rows.stream()
            .map(
                r -> {
                  Map<String, Object> s = new LinkedHashMap<>();
                  for (String key : SUMMARY_FIELDS)
                    s.put(key, r.get(key.equals("clientName") ? "fullName" : key));
                  return summary(s);
                })
            .toList();
    Map<String, Object> profile = detail(rows.stream()
        .filter(row -> Boolean.TRUE.equals(row.get("mainApplicant")))
        .findFirst().orElse(rows.getFirst()));
    profile.remove("mainApplicant");
    for (String key :
        List.of(
            "accountId",
            "accountNumber",
            "accountName",
            "accountStatus",
            "accountOpenDate",
            "accountGroupCode",
            "accountTypeCode",
            "accountCategory",
            "baseCurrency",
            "dealerCode",
            "dealerName",
            "dealerTitle",
            "dealerIsActive",
            "dealerStatus",
            "dealerEmail",
            "dealerOfficePhone",
            "dealerMobilePhone",
            "dealerAddress",
            "dealerPostalCode",
            "dealerState",
            "dealerCountry",
            "dealerOicName",
            "dealerOicCode",
            "dealerEdName",
            "preferredContactMethod",
            "correspondenceAddress",
            "positionAccount",
            "marginIndicator",
            "masterAccount",
            "actsAsPrincipal",
            "institutionalAccount",
            "specialCode",
            "specialIndicator1",
            "specialIndicator2",
            "ownershipCategoryCode",
            "capacity",
            "segregation",
            "relationship")) profile.remove(key);
    profile.put("accounts", accounts);
    return profile;
  }

  /**
   * Name and email of the client behind an exact account number, under the shared scope and the detail view's
   * coalesce rules. Rows that disagree on customer, name or email are ambiguous and never resolved silently.
   */
  public Map<String, Object> contact(String input) {
    String number = input == null ? "" : input.trim();
    if (number.isEmpty() || number.length() > 80 || number.chars().anyMatch(Character::isISOControl))
      throw ApiException.bad("Enter an account number of 1 to 80 characters");
    List<List<String>> contacts =
        db.query("gold", CONTACT_DETAIL + " where " + ELIGIBLE + " and a.account_number = $1", number).stream()
            .map(r -> Arrays.asList(Json.nullableText(r.get("clientId")), Json.nullableText(r.get("fullName")),
                Json.nullableText(r.get("email"))))
            .distinct()
            .toList();
    if (contacts.size() != 1) return Json.map("found", false);
    return Json.map("found", true, "accountNumber", number, "clientName", contacts.getFirst().get(1),
        "email", contacts.getFirst().get(2));
  }

  public String segregation(String account) {
    String exact = account.trim();
    if (exact.isEmpty()) return null;
    String fallback = exact.matches("\\d+") ? exact.replaceFirst("^0+(?!$)", "") : exact;
    List<String> keys = exact.equals(fallback) ? List.of(exact) : List.of(exact, fallback);
    String sql =
        "with candidates as materialized (select m.\"Clino\", m.\"SubCode\" from"
            + " ca.\"Account_Segregation_Code_Mapping\" m where m.\"Clino\" = any($1::text[])),"
            + " preferred as (select * from candidates where \"Clino\" = case when exists (select 1"
            + " from candidates where \"Clino\" = $2) then $2 else $3 end) select distinct"
            + " m.\"SubCode\" as code, t.\"CategoryName\" as description from preferred m left join"
            + " ca.\"Account_Segregation_Type\" t on m.\"SubCode\" = t.\"CategoryCode\"::text where"
            + " nullif(btrim(m.\"SubCode\"), '') is not null order by code";
    return db.query("centralised_address", sql, keys, exact, fallback).stream()
        .map(
            r ->
                Json.text(r.get("code"))
                    + " - "
                    + (Json.text(r.get("description")).isBlank()
                        ? "Description unavailable"
                        : Json.text(r.get("description")).trim()))
        .reduce((a, b) -> a + "; " + b)
        .orElse(null);
  }

  public static int page(Map<String, String> params, String key, int fallback, int max) {
    String text = params.get(key);
    if (text == null) return fallback;
    try {
      int value = Integer.parseInt(text);
      if (value < 0 || value > max) throw new NumberFormatException();
      return value;
    } catch (Exception e) {
      throw ApiException.bad("Invalid pagination value");
    }
  }

  public static Map<String, Object> paged(List<?> rows, int page, int size) {
    return Json.map(
        "items",
        rows.subList(0, Math.min(rows.size(), size)),
        "page",
        page,
        "pageSize",
        size,
        "hasPrevious",
        page > 0,
        "hasNext",
        rows.size() > size);
  }
}
