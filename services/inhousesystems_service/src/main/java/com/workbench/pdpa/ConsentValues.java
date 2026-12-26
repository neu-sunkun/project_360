package com.workbench.pdpa;

import com.workbench.security.User;
import com.workbench.shared.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class ConsentValues {
  private ConsentValues() {}

  public static String bounded(Object value, String label, int max, boolean optional, int status) {
    if (optional && value == null) return null;
    if (!(value instanceof String)) throw new ApiException(status, label + " must be text");
    String text = Json.text(value).trim();
    if ((text.isEmpty() && !optional)
        || text.contains("\0")
        || text.getBytes(StandardCharsets.UTF_8).length > max)
      throw new ApiException(
          status, label + " is missing or exceeds its " + max + "-byte database limit");
    return text.isEmpty() ? null : text;
  }

  public static String date(Object value) {
    try {
      String input = Json.text(value).trim();
      LocalDate date;
      if (input.matches("\\d{4}-\\d{2}-\\d{2}")) date = LocalDate.parse(input);
      else if (input.matches("\\d{2}/\\d{2}/\\d{4}"))
        date =
            LocalDate.parse(
                input,
                DateTimeFormatter.ofPattern("dd/MM/uuuu")
                    .withResolverStyle(java.time.format.ResolverStyle.STRICT));
      else throw new IllegalArgumentException();
      if (date.getYear() < 1) throw new IllegalArgumentException();
      return date.format(DateTimeFormatter.ofPattern("dd/MM/uuuu"));
    } catch (Exception e) {
      throw ApiException.bad("Enter a valid consent date");
    }
  }

  static void allow(Map<String, Object> body, String... keys) {
    if (!new HashSet<>(Arrays.asList(keys)).containsAll(body.keySet()))
      throw ApiException.bad(
          "Unsupported consent field; identity and audit values are server-managed");
  }

  static Map<String, Object> values(Map<String, Object> body) {
    Map<String, Object> result = Json.map("consentDate", date(body.get("consentDate")));
    for (String field : List.of("phone", "textMessage", "fax")) {
      if (!List.of("Yes", "No").contains(Json.text(body.get(field))))
        throw ApiException.bad("Choose Yes or No for Phone, Text Message and Fax");
      result.put(field, "Yes".equals(body.get(field)) ? 1 : 0);
    }
    result.put("remark", bounded(body.get("remark"), "Remark", 255, true, 400));
    return result;
  }

  public static Map<String, Object> creation(Map<String, Object> body) {
    allow(body, "accountId", "consentDate", "phone", "textMessage", "fax", "remark");
    if (!(body.get("accountId") instanceof String)
        || !Json.text(body.get("accountId")).matches("\\d{1,30}"))
      throw ApiException.bad("Select a valid account first");
    Map<String, Object> result = Json.map("accountId", body.get("accountId"));
    result.putAll(values(body));
    return result;
  }

  static void applicant(Map<String, Object> body) {
    Object index = body.get("applicantIndex");
    if (!body.containsKey("applicantIndex")
        || (index != null && (!(index instanceof Number n) || n.doubleValue() != n.intValue())))
      throw ApiException.bad("Select the exact applicant record first");
  }

  public static Map<String, Object> update(Map<String, Object> body) {
    allow(
        body,
        "accountNumber",
        "applicantIndex",
        "revision",
        "consentDate",
        "updatedDate",
        "phone",
        "textMessage",
        "fax",
        "remark");
    Map<String, Object> result = selection(body, "updating");
    result.putAll(values(body));
    return result;
  }

  static Map<String, Object> selection(Map<String, Object> body, String action) {
    String number = bounded(body.get("accountNumber"), "Account number", 7, false, 400);
    applicant(body);
    if (!(body.get("revision") instanceof String)
        || !Json.text(body.get("revision")).matches("[a-f0-9]{64}"))
      throw ApiException.bad("Reload the selected consent record before " + action);
    return Json.map(
        "accountNumber",
        number,
        "applicantIndex",
        body.get("applicantIndex"),
        "revision",
        body.get("revision"));
  }

  public static Map<String, Object> deletion(Map<String, Object> body, boolean preview) {
    if (preview) allow(body, "accountNumber", "applicantIndex", "revision");
    else allow(body, "accountNumber", "applicantIndex", "revision", "scopeRevision", "confirmed");
    Map<String, Object> result = selection(body, "deleting");
    if (!preview) {
      if (!Boolean.TRUE.equals(body.get("confirmed"))
          || !Json.text(body.get("scopeRevision")).matches("[a-f0-9]{64}"))
        throw ApiException.bad("Review and confirm the accounts to delete first");
      result.put("scopeRevision", body.get("scopeRevision"));
    }
    return result;
  }

  public static String accountName(User user) {
    return bounded(
        user.actionName(),
        "Authenticated account name",
        50,
        false,
        422);
  }
}
