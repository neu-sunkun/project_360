package com.workbench.pif;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Repository;

/**
 * Read-only gold lookups for pif-service mailbox intake: which dealers an email belongs to, and which dealer owns
 * an account. Returns dealer codes and kinds only; never names, contacts or other client data.
 */
@Repository
public class PifDirectoryRepository {
  static final String DEALERS_SQL = Resources.text("sql/pif-dealers-by-email.sql");
  static final String TR_USER_DEALERS_SQL = Resources.text("sql/pif-dealers-by-tr-user-id.sql");
  private final Database db;

  public PifDirectoryRepository(Database db) { this.db = db; }

  /** EAM-managed dealers have codes starting with E, the rule EamRepository uses; everyone else is a TR. */
  static String kind(String dealerCode) {
    return dealerCode.startsWith("E") ? "EAM" : "TR";
  }

  /** Lazy: the shared account scope comes from Client 360 in deployed environments. */
  static String accountSql() {
    return Resources.text("sql/pif-account-dealer.sql") + " where " + Resources.text("sql/clientdata-eligible.sql")
        + " and a.account_number = $1 order by 1 limit 2";
  }

  public Map<String, Object> dealers(String input) {
    String email = input == null ? "" : input.trim();
    if (email.length() > 254 || email.chars().anyMatch(Character::isISOControl) || !email.matches("[^@\\s]+@[^@\\s]+"))
      throw ApiException.bad("Enter one email address of up to 254 characters");
    return lookupDealers(DEALERS_SQL, email);
  }

  /** IDs are exact strings, including leading zeroes. The caller must obtain the ID from an approved identity binding. */
  public Map<String, Object> dealersByTrUserId(String input) {
    String id = input == null ? "" : input.trim();
    if (input == null || input.chars().anyMatch(Character::isISOControl) || !id.matches("[0-9]{1,32}"))
      throw ApiException.bad("Enter a numeric TR user ID of up to 32 characters");
    return lookupDealers(TR_USER_DEALERS_SQL, id);
  }

  private Map<String, Object> lookupDealers(String sql, String selector) {
    List<Map<String, Object>> dealers = db.query("mastersearch", sql, selector).stream().map(row -> {
      String code = Json.text(row.get("code"));
      return Json.map("code", code, "kind", kind(code), "active", Boolean.TRUE.equals(row.get("active")));
    }).toList();
    return Json.map("dealers", dealers);
  }

  public Map<String, Object> account(String input) {
    String number = input == null ? "" : input.trim();
    if (number.isEmpty() || number.length() > 80 || number.chars().anyMatch(Character::isISOControl))
      throw ApiException.bad("Enter an account number of 1 to 80 characters");
    var codes = db.query("mastersearch", accountSql(), number).stream().map(row -> Json.text(row.get("dealerCode")))
        .filter(code -> !code.isBlank()).distinct().toList();
    // A number shared by accounts with different dealers is ambiguous: never pick one silently.
    if (codes.size() != 1) return Json.map("found", false);
    String code = codes.getFirst();
    return Json.map("found", true, "dealerCode", code, "kind", kind(code));
  }
}
