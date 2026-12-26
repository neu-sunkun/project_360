package com.workbench.pdpa;

import com.workbench.configuration.Database;
import com.workbench.pdpa.ConsentNotificationOutbox;
import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inhouse-systems/pdpa")
public class PdpaController {
  final PdpaRepository pdpa;
  final AuditRepository audit;
  final Database db;
  final ConsentNotificationOutbox notifications;
  final com.workbench.pdpa.PdpaReports reports;

  public PdpaController(
      PdpaRepository pdpa,
      AuditRepository audit,
      Database db,
      ConsentNotificationOutbox notifications,
      com.workbench.pdpa.PdpaReports reports) {
    this.pdpa = pdpa;
    this.audit = audit;
    this.db = db;
    this.notifications = notifications;
    this.reports = reports;
  }

  static Object found(Object value, String message) {
    if (value == null) throw new ApiException(404, message);
    return value;
  }

  static String id(String value) {
    if (!value.matches("\\d{1,30}")) throw ApiException.bad("Invalid account ID");
    return value;
  }

  static Object applicant(Map<String, String> query) {
    String value = query.get("applicantIndex");
    if (value == null) return null;
    try {
      if (!value.matches("-?\\d{1,10}")) throw new IllegalArgumentException();
      return Integer.parseInt(value);
    } catch (Exception e) {
      throw ApiException.bad("Invalid PDPA consent selection");
    }
  }

  @GetMapping("/source-status")
  public Object status() {
    return db.status("pdpa");
  }

  @GetMapping("/accounts")
  public Object accounts(@RequestParam Map<String, String> query) {
    return pdpa.accounts(query);
  }

  @GetMapping("/clients/{id}/consents")
  public Object client(@PathVariable String id, @RequestParam Map<String, String> query) {
    Map<String, String> input = new LinkedHashMap<>(query);
    input.put("clientId", id(id));
    return pdpa.accounts(input);
  }

  @GetMapping("/account-groups")
  public Object groups() {
    return pdpa.dropdown(true);
  }

  @GetMapping("/account-categories")
  public Object categories() {
    return pdpa.dropdown(false);
  }

  @GetMapping("/available-accounts")
  public Object available(@RequestParam(defaultValue = "") String prefix) {
    return pdpa.suggestions(prefix.trim(), false);
  }

  @GetMapping("/available-accounts/{id}")
  public Object selection(@PathVariable String id) {
    return found(pdpa.available(id(id)), "Account is unavailable or already has a PDPA record");
  }

  @GetMapping("/available-accounts/{id}/related-accounts")
  public Object related(@PathVariable String id, @RequestParam Map<String, String> query) {
    return found(
        pdpa.related(id(id), query), "Account is unavailable or already has a PDPA record");
  }

  @GetMapping("/existing-accounts")
  public Object existing(@RequestParam(defaultValue = "") String prefix) {
    return pdpa.suggestions(prefix.trim(), true);
  }

  @GetMapping("/existing-accounts/consent")
  public Object consent(@RequestParam Map<String, String> query) {
    String number = query.getOrDefault("accountNumber", "").trim();
    if (number.isEmpty() || number.length() > 50)
      throw ApiException.bad("Invalid PDPA consent selection");
    return found(
        pdpa.existing(number, applicant(query), false),
        "The selected PDPA consent record is no longer available");
  }

  @GetMapping("/existing-accounts/by-account/{id}")
  public Object linked(@PathVariable String id, @RequestParam Map<String, String> query) {
    return found(
        pdpa.existing(id(id), applicant(query), true),
        "The linked PDPA consent record is no longer available");
  }

  @GetMapping("/lookup")
  public Object lookup(@RequestParam(defaultValue = "") String idNumber) {
    return pdpa.lookup(idNumber.trim());
  }

  @PostMapping("/consents/update-preview")
  public Object updatePreview(@RequestBody Map<String, Object> body) {
    return pdpa.preview(body, false);
  }

  @PostMapping("/consents/deletion-preview")
  public Object deletePreview(@RequestBody Map<String, Object> body) {
    return pdpa.preview(body, true);
  }

  @PostMapping("/consents")
  public ResponseEntity<?> create(
      @RequestBody Map<String, Object> body, HttpServletRequest request) {
    User user = User.from(request);
    Map<String, Object> result = Json.object(pdpa.create(body, user));
    notifications.wake();
    return ResponseEntity.status(201).body(result);
  }

  @PutMapping("/consents")
  public Object update(@RequestBody Map<String, Object> body, HttpServletRequest request) {
    User user = User.from(request);
    Map<String, Object> result = Json.object(pdpa.update(body, user));
    notifications.wake();
    return result;
  }

  @DeleteMapping("/consents")
  public Object delete(@RequestBody Map<String, Object> body, HttpServletRequest request) {
    User user = User.from(request);
    Map<String, Object> result = Json.object(pdpa.delete(body, user));
    notifications.wake();
    return result;
  }

  @PostMapping("/audit-history/search")
  public Object history(@RequestBody Map<String, Object> body) {
    return audit.search(body);
  }

  @PostMapping("/reports/preview")
  public Object preview(@RequestBody Map<String, Object> body) {
    return reports.preview(body);
  }

  @GetMapping("/audit-history/{id}")
  public Object event(@PathVariable String id) {
    return found(audit.event(id), "Audit event not found");
  }
}
