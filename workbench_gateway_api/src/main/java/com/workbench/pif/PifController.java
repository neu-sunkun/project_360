package com.workbench.pif;

import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/pif", "/api/services/pif/pif"})
public class PifController {
  final PifStore store;
  final Env env;
  static final SecureRandom RANDOM = new SecureRandom();

  public PifController(PifStore store, Env env) {
    this.store = store;
    this.env = env;
  }

  static String name(User user) {
    return user.actionName();
  }

  static Map<String, Object> actor(User user) {
    return Json.map("oid", user.oid(), "name", name(user));
  }

  static String now() {
    return Instant.now().toString();
  }

  static List<Object> mutable(Map<String, Object> record, String key) {
    return (List<Object>) record.get(key);
  }

  static void audit(
      Map<String, Object> r, String action, Map<String, Object> user, Map<String, Object> details) {
    mutable(r, "auditLog")
        .add(
            Json.map(
                "action",
                action,
                "at",
                now(),
                "byOid",
                user.get("oid"),
                "byName",
                user.get("name"),
                "details",
                details));
  }

  static void status(Map<String, Object> r, String status, Map<String, Object> user, String notes) {
    r.put("status", status);
    mutable(r, "statusHistory")
        .add(
            Json.map(
                "status",
                status,
                "at",
                now(),
                "byOid",
                user.get("oid"),
                "byName",
                user.get("name"),
                "notes",
                notes));
  }

  static boolean terminal(Map<String, Object> record) {
    return List.of("Verified", "Rejected/Discrepancy", "Expired")
        .contains(Json.text(record.get("status")));
  }

  void expire(Map<String, Object> record) {
    int hours = env.number("PIF_VERIFICATION_TTL_HOURS", 0);
    if (hours > 0
        && !terminal(record)
        && Instant.parse(Json.text(record.get("createdAt")))
            .plusSeconds(hours * 3600L)
            .isBefore(Instant.now())) {
      Map<String, Object> system = Json.map("oid", "system", "name", "system");
      status(record, "Expired", system, "Not verified within " + hours + "h of submission");
      audit(record, "auto_expired", system, Json.map("ttlHours", hours));
      store.touch(record);
    }
  }

  static Map<String, Object> summary(Map<String, Object> record) {
    return Json.map(
        "submissionId",
        record.get("submissionId"),
        "uniqueId",
        record.get("uniqueId"),
        "trName",
        record.get("trName"),
        "clients",
        Json.objects(record.get("clients")).stream()
            .map(c -> c.getOrDefault("name", c.get("id")))
            .toList(),
        "instrument",
        record.get("instrument"),
        "orderType",
        record.get("orderType"),
        "quantity",
        record.get("quantity"),
        "tradeDate",
        record.get("tradeDate"),
        "status",
        record.get("status"),
        "createdAt",
        record.get("createdAt"));
  }

  Map<String, Object> owned(String id, User user) {
    Map<String, Object> record = store.get(id);
    if (record == null) throw new ApiException(404, "No submission found for that ID");
    if (!user.has("superadmin") && !user.oid().equals(record.get("trOid")))
      throw new ApiException(403, "Not permitted to view this submission");
    return record;
  }

  @PostMapping
  public ResponseEntity<?> submit(
      @RequestBody Map<String, Object> body, HttpServletRequest request) {
    User user = User.from(request);
    if (!user.has("superadmin"))
      throw new ApiException(403, "A superadmin role is required to submit a PIF");
    List<String> errors = new ArrayList<>();
    for (String key :
        List.of("clients", "instrument", "orderType", "quantity", "priceType", "tradeDate"))
      if (body.get(key) == null || Json.text(body.get(key)).isEmpty())
        errors.add(key + " is required");
    if (!(body.get("clients") instanceof List<?>)) errors.add("clients must be an array");
    else if (Json.array(body.get("clients")).isEmpty())
      errors.add("at least one client is required");
    for (int i = 0; i < Json.array(body.get("clients")).size(); i++) {
      Map<String, Object> c = Json.object(Json.array(body.get("clients")).get(i));
      if (Json.text(c.get("id")).isEmpty()) errors.add("clients[" + i + "].id is required");
      if (Json.text(c.get("email")).isEmpty()) errors.add("clients[" + i + "].email is required");
    }
    String order = Json.text(body.get("orderType")).toLowerCase(),
        price = Json.text(body.get("priceType")).toLowerCase();
    if (!List.of("buy", "sell").contains(order)) errors.add("orderType must be 'buy' or 'sell'");
    if (!List.of("market", "limit").contains(price))
      errors.add("priceType must be 'market' or 'limit'");
    if (price.equals("limit") && body.get("price") == null)
      errors.add("price is required when priceType is 'limit'");
    double quantity = 0;
    try {
      quantity = Double.parseDouble(Json.text(body.get("quantity")));
      if (!Double.isFinite(quantity) || quantity <= 0) throw new IllegalArgumentException();
    } catch (Exception e) {
      errors.add("quantity must be a positive number");
    }
    try {
      java.time.LocalDate.parse(Json.text(body.get("tradeDate")));
    } catch (Exception e) {
      errors.add("tradeDate must be a valid date");
    }
    if (!errors.isEmpty()) return ResponseEntity.badRequest().body(Json.map("errors", errors));
    byte[] bytes = new byte[10];
    RANDOM.nextBytes(bytes);
    String code = "PIF-" + HexFormat.of().formatHex(bytes).toUpperCase(), timestamp = now();
    String email = Json.text(user.claims().getOrDefault("email", user.username()));
    if (email.isEmpty()) email = Json.text(body.get("trEmail"));
    Map<String, Object> record =
        Json.map(
            "submissionId",
            "sub_" + UUID.randomUUID(),
            "uniqueId",
            code,
            "trOid",
            user.oid(),
            "trName",
            name(user),
            "trEmail",
            email.isEmpty() ? null : email,
            "clients",
            body.get("clients"),
            "instrument",
            body.get("instrument"),
            "orderType",
            order,
            "quantity",
            quantity,
            "priceType",
            price,
            "price",
            body.get("price"),
            "tradeDate",
            body.get("tradeDate"),
            "notes",
            body.getOrDefault("notes", ""),
            "status",
            "Submitted",
            "statusHistory",
            new ArrayList<>(),
            "auditLog",
            new ArrayList<>(),
            "emails",
            new ArrayList<>(),
            "verification",
            null,
            "createdAt",
            timestamp,
            "updatedAt",
            timestamp);
    Map<String, Object> actor = actor(user);
    status(record, "Submitted", actor, "PIF form submitted");
    audit(
        record,
        "submitted",
        actor,
        Json.map("instrument", record.get("instrument"), "quantity", quantity));
    for (Map<String, Object> client : Json.objects(body.get("clients")))
      mutable(record, "emails")
          .add(
              Json.map(
                  "to",
                  client.get("email"),
                  "type",
                  "client",
                  "subject",
                  "Trade notification — " + record.get("instrument"),
                  "status",
                  "sent",
                  "sentAt",
                  now()));
    status(record, "Client Notified", actor, "Client notification email dispatched");
    audit(
        record,
        "client_notified",
        actor,
        Json.map(
            "recipients",
            Json.objects(body.get("clients")).stream().map(c -> c.get("email")).toList()));
    if (!email.isEmpty()) {
      mutable(record, "emails")
          .add(
              Json.map(
                  "to",
                  email,
                  "type",
                  "tr",
                  "subject",
                  "PIF verification code — " + code,
                  "status",
                  "sent",
                  "sentAt",
                  now()));
      audit(record, "tr_notified", actor, Json.map("to", email));
    } else
      audit(record, "tr_notification_skipped", actor, Json.map("reason", "no TR email on file"));
    status(record, "Pending Verification", actor, "Awaiting PWM desk verification");
    audit(record, "pending_verification", actor, Json.map());
    store.insert(record);
    return ResponseEntity.status(201)
        .body(
            Json.map(
                "submissionId",
                record.get("submissionId"),
                "uniqueId",
                code,
                "status",
                record.get("status"),
                "statusHistory",
                record.get("statusHistory")));
  }

  @GetMapping
  public Object list(@RequestParam Map<String, String> params, HttpServletRequest request) {
    User user = User.from(request);
    List<Map<String, Object>> rows =
        store.list().stream()
            .filter(r -> user.has("superadmin") || user.oid().equals(r.get("trOid")))
            .filter(
                r ->
                    params.getOrDefault("date", "").isEmpty()
                        || params.get("date").equals(r.get("tradeDate")))
            .filter(
                r ->
                    params.getOrDefault("status", "").isEmpty()
                        || params.get("status").equalsIgnoreCase(Json.text(r.get("status"))))
            .filter(
                r ->
                    params.getOrDefault("clientName", "").isEmpty()
                        || Json.objects(r.get("clients")).stream()
                            .anyMatch(
                                c ->
                                    Json.text(c.get("name"))
                                        .toLowerCase()
                                        .contains(params.get("clientName").toLowerCase())))
            .sorted(
                Comparator.comparing(r -> Json.text(r.get("createdAt")), Comparator.reverseOrder()))
            .toList();
    rows.forEach(this::expire);
    return Json.map("submissions", rows.stream().map(PifController::summary).toList());
  }

  @GetMapping("/pending")
  public Object pending(HttpServletRequest request) {
    if (!User.from(request).has("superadmin")) throw new ApiException(403, "Requires role: superadmin");
    int minutes = env.number("PIF_REMINDER_THRESHOLD_MIN", 60);
    List<Map<String, Object>> rows =
        store.list().stream()
            .filter(
                r ->
                    "Pending Verification".equals(r.get("status"))
                        && Instant.parse(Json.text(r.get("createdAt")))
                            .plusSeconds(minutes * 60L)
                            .isBefore(Instant.now()))
            .sorted(
                Comparator.comparing(r -> Json.text(r.get("createdAt")), Comparator.reverseOrder()))
            .toList();
    return Json.map(
        "thresholdMinutes",
        minutes,
        "count",
        rows.size(),
        "submissions",
        rows.stream().map(PifController::summary).toList());
  }

  @GetMapping("/{id}")
  public Object get(@PathVariable String id, HttpServletRequest request) {
    User user = User.from(request);
    Map<String, Object> record = owned(id, user);
    synchronized (store) {
      expire(record);
      audit(record, "viewed", actor(user), Json.map());
      store.touch(record);
    }
    return record;
  }

  @GetMapping("/{id}/history")
  public Object history(@PathVariable String id, HttpServletRequest request) {
    Map<String, Object> record = owned(id, User.from(request));
    return Json.map(
        "statusHistory", record.get("statusHistory"), "auditLog", record.get("auditLog"));
  }

  @PostMapping("/{id}/verify")
  public Object verify(
      @PathVariable String id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
    User user = User.from(request);
    if (!user.has("superadmin")) throw new ApiException(403, "Requires role: superadmin");
    synchronized (store) {
      Map<String, Object> record = owned(id, user);
      expire(record);
      if (terminal(record))
        throw new ApiException(
            409, "Submission already in terminal state: " + record.get("status"));
      String outcome = Json.text(body.get("outcome"));
      if (!List.of("Verified", "Rejected/Discrepancy").contains(outcome))
        throw ApiException.bad("outcome must be 'Verified' or 'Rejected/Discrepancy'");
      String notes = Json.text(body.get("notes"));
      record.put(
          "verification",
          Json.map(
              "verifiedByOid",
              user.oid(),
              "verifiedByName",
              name(user),
              "outcome",
              outcome,
              "notes",
              notes,
              "at",
              now()));
      status(record, outcome, actor(user), notes);
      audit(record, "verification_decision", actor(user), Json.map("outcome", outcome));
      store.touch(record);
      return Json.map(
          "submissionId",
          record.get("submissionId"),
          "uniqueId",
          record.get("uniqueId"),
          "status",
          record.get("status"),
          "verification",
          record.get("verification"));
    }
  }
}
