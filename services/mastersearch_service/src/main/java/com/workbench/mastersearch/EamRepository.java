package com.workbench.mastersearch;

import com.workbench.configuration.Database;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Repository;

/** Read-only account-number lookup; the assigned dealer must actually exist and have an E code. */
@Repository
public class EamRepository {
  public static final String NO_MATCH = "No EAM found for this Account Number";
  static final String SQL = SearchRepository.withCategory(Resources.text("sql/mastersearch-eam.sql")) + " where "
      + Resources.text("sql/clientdata-eligible.sql")
      + " and a.account_number = $1 and d.dealer_code like 'E%' order by a.account_id";
  static final List<String> ACCOUNT_FIELDS = List.of("accountId", "accountNumber", "accountName",
      "accountStatus", "accountGroupCode", "accountTypeCode", "accountCategory", "baseCurrency",
      "accountOpenDate", "dealerCode", "clientId", "clientName", "idNumber", "email", "mobilePhone",
      "marginIndicator", "positionAccount", "masterAccount", "actsAsPrincipal", "institutionalAccount",
      "specialCode", "correspondenceAddress");
  private final Database db;

  public EamRepository(Database db) { this.db = db; }

  public Object scan(String input) {
    String number = input == null ? "" : input.trim();
    if (number.isEmpty() || number.length() > 80 || number.chars().anyMatch(Character::isISOControl))
      throw ApiException.bad("Enter an account number of 1 to 80 characters");
    List<Map<String, Object>> items = db.query("mastersearch", SQL, number).stream().map(row -> {
      Map<String, Object> account = new LinkedHashMap<>();
      for (String field : ACCOUNT_FIELDS) account.put(field, row.get(field));
      account.put("accountId", Json.nullableText(account.get("accountId")));
      account.put("clientId", Json.nullableText(account.get("clientId")));
      Map<String, Object> dealer = new LinkedHashMap<>();
      dealer.put("code", row.get("assignedDealerCode"));
      for (String field : List.of("Name", "Title", "IsActive", "Email", "OfficePhone", "MobilePhone",
          "Address", "PostalCode", "State", "Country", "OicName", "OicCode", "EdName"))
        dealer.put(Character.toLowerCase(field.charAt(0)) + field.substring(1), row.get("dealer" + field));
      return Json.map("account", account, "dealer", dealer);
    }).toList();
    return Json.map("matched", !items.isEmpty(), "items", items,
        "message", items.isEmpty() ? NO_MATCH : null);
  }
}
