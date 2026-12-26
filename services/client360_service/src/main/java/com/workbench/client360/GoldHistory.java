package com.workbench.client360;

import com.workbench.configuration.Database;
import com.workbench.shared.ApiException;
import com.workbench.shared.Json;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class GoldHistory {
  static final int PAGE_SIZE = 10;
  private static final Set<String> PROFILE_FIELDS =
      Set.of("customer_name", "customer_id_number", "customer_nationality", "customer_pr_status",
          "customer_residence_country", "customer_residential_address", "customer_residential_postal_code",
          "customer_company_address", "customer_employer_name");

  private final Database db;

  public GoldHistory(Database db) {
    this.db = db;
  }

  public Object account(String id, int page) {
    int accountId = numericId(id);
    List<Map<String, Object>> rows = read("""
        select run_id, change_kind, changed_fields, observed_at, old_values, new_values
        from ca.account_deltas where account_id = $1
          and exists (select 1 from ca.dim_account where account_id = $1)
        order by run_id desc limit $2 offset $3
        """, accountId, PAGE_SIZE + 1, page * PAGE_SIZE);
    List<Object> entries = new ArrayList<>();
    for (var row : rows) {
      List<Object> changes = new ArrayList<>();
      if ("CHANGED".equals(row.get("change_kind"))) {
        var before = Json.object(row.get("old_values"));
        var after = Json.object(row.get("new_values"));
        for (String field : fields(row)) {
          changes.add(Json.map("field", field, "before", before.get(field), "after", after.get(field)));
        }
      }
      entries.add(Json.map("runId", Json.text(row.get("run_id")), "observedAt", row.get("observed_at"),
          "kind", row.get("change_kind"), "changes", changes));
    }
    return ClientRepository.paged(entries, page, PAGE_SIZE);
  }

  public Object client(String id, int page) {
    String clientId = Integer.toString(numericId(id));
    List<Map<String, Object>> rows = read("""
        with linked as materialized (
          select run_id, account_id, account_number, change_kind, changed_fields, observed_at,
                 old_values->>'customer_id' = $1 as was_linked,
                 new_values->>'customer_id' = $1 as is_linked
          from ca.account_deltas
          where (old_values->>'customer_id' = $1 or new_values->>'customer_id' = $1)
            and exists (select 1 from ca.dim_customer where customer_id = $1::integer)
        ), publications as (
          select distinct run_id from linked order by run_id desc limit $2 offset $3
        )
        select linked.* from publications join linked using (run_id)
        order by run_id desc, account_number nulls last, account_id
        """, clientId, PAGE_SIZE + 1, page * PAGE_SIZE);
    Map<String, Publication> publications = new LinkedHashMap<>();
    for (var row : rows) {
      String runId = Json.text(row.get("run_id"));
      var publication = publications.computeIfAbsent(runId, key -> new Publication(key, row.get("observed_at")));
      var fields = fields(row);
      String kind = Json.text(row.get("change_kind"));
      List<String> accountFields = List.of();
      if (kind.equals("CHANGED")) {
        if (!Boolean.TRUE.equals(row.get("was_linked"))) {
          kind = "LINKED";
        } else if (!Boolean.TRUE.equals(row.get("is_linked"))) {
          kind = "UNLINKED";
        } else {
          fields.stream().filter(PROFILE_FIELDS::contains).forEach(publication.profileFields::add);
          accountFields = fields.stream().filter(field -> !PROFILE_FIELDS.contains(field)).toList();
          if (accountFields.isEmpty()) kind = "PROFILE";
        }
      }
      publication.accounts.add(Json.map("accountId", Json.text(row.get("account_id")),
          "accountNumber", row.get("account_number"), "kind", kind, "fields", accountFields));
    }
    return ClientRepository.paged(publications.values().stream().map(Publication::result).toList(),
        page, PAGE_SIZE);
  }

  private static final class Publication {
    private final String runId;
    private final Object observedAt;
    private final Set<String> profileFields = new LinkedHashSet<>();
    private final List<Object> accounts = new ArrayList<>();

    private Publication(String runId, Object observedAt) {
      this.runId = runId;
      this.observedAt = observedAt;
    }

    Object result() {
      return Json.map("runId", runId, "observedAt", observedAt,
          "profileFields", List.copyOf(profileFields), "accounts", accounts);
    }
  }

  private static List<String> fields(Map<String, Object> row) {
    return Json.array(row.get("changed_fields")).stream().map(Json::text).toList();
  }

  private List<Map<String, Object>> read(String sql, Object... args) {
    try {
      return db.query("gold", sql, args);
    } catch (Database.DatabaseFailure failure) {
      if (!unavailable(failure)) throw failure;
      throw new ApiException(503, "Gold history is unavailable");
    }
  }

  static boolean unavailable(Database.DatabaseFailure failure) {
    return "42P01".equals(failure.code) || "3F000".equals(failure.code) || "42501".equals(failure.code);
  }

  private static int numericId(String id) {
    try {
      int value = Integer.parseInt(id);
      if (value >= 0) return value;
    } catch (NumberFormatException ignored) {
      // Gold keys are integers.
    }
    throw ApiException.bad("Invalid Gold record identifier");
  }
}
