package com.workbench.notification;

import com.workbench.navigation.NavigationController;
import com.workbench.rbac.RbacService;
import com.workbench.security.*;
import com.workbench.shared.*;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
  final Notifications notifications;
  final Env env;
  final TokenVerifier tokens;
  final Sessions sessions;
  final ScheduledExecutorService executor;
  private RbacService rbac;
  final Map<SseEmitter, User> streams = new ConcurrentHashMap<>();
  final Map<SseEmitter, Runnable> closers = new ConcurrentHashMap<>();

  @org.springframework.beans.factory.annotation.Autowired
  public NotificationController(
      Notifications notifications, Env env, TokenVerifier tokens, Sessions sessions) {
    this(notifications, env, tokens, sessions, Executors.newScheduledThreadPool(4));
  }

  NotificationController(Notifications notifications, Env env, TokenVerifier tokens,
      Sessions sessions, ScheduledExecutorService executor) {
    this.notifications = notifications;
    this.env = env;
    this.tokens = tokens;
    this.sessions = sessions;
    this.executor = executor;
  }

  @org.springframework.beans.factory.annotation.Autowired
  void rbac(RbacService rbac) { this.rbac = rbac; }

  @GetMapping("/summary")
  public Object summary(HttpServletRequest request) {
    return notifications.summary(User.from(request));
  }

  @GetMapping
  public Object list(
      @RequestParam(defaultValue = "30") int limit,
      @RequestParam(defaultValue = "0") int offset,
      HttpServletRequest request) {
    if (limit < 1 || limit > 50 || offset < 0)
      throw ApiException.bad("Invalid notification pagination");
    return Json.map(
        "items",
        notifications.list(User.from(request), limit, offset),
        "limit",
        limit,
        "offset",
        offset);
  }

  @DeleteMapping
  public Object clear(HttpServletRequest request) {
    return Json.map("deletedCount", notifications.clear(User.from(request)));
  }

  @PatchMapping("/read-all")
  public Object markAll(HttpServletRequest request) {
    return Json.map("updatedCount", notifications.markAll(User.from(request)));
  }

  @PatchMapping("/{id}/read")
  public Object mark(@PathVariable String id, HttpServletRequest request) {
    if (!id.matches("[a-fA-F0-9-]{36}")) throw ApiException.bad("Invalid notification ID");
    Object row = notifications.mark(User.from(request), id);
    if (row == null) throw new ApiException(404, "Notification not found");
    return row;
  }

  @PostMapping("/internal/publish")
  public ResponseEntity<?> publish(
      @RequestBody Map<String, Object> body, HttpServletRequest request) {
    User publisher = tokens.verify(ApiSecurity.bearer(request.getHeader("Authorization")), false);
    String client =
        Json.text(publisher.claims().getOrDefault("azp", publisher.claims().get("appid")));
    if (!env.list("NOTIFICATION_PUBLISHER_CLIENT_IDS", "").contains(client)
        || !publisher.roles().contains("notifications.publish")
        || publisher.claims().containsKey("scp"))
      throw new ApiException(403, "Notification publisher not permitted");
    Map<String, Object> result = Json.object(notifications.publish(body));
    return ResponseEntity.status(Boolean.TRUE.equals(result.get("created")) ? 201 : 200)
        .body(result);
  }

  @PostMapping("/internal/cases")
  public ResponseEntity<?> cases(
      @RequestBody Map<String, Object> body, HttpServletRequest request) {
    requireInternalKey(request);
    return receiveCases(body);
  }

  void requireInternalKey(HttpServletRequest request) {
    String expected;
    try {
      expected = Files.readString(Path.of(env.get("CASE_NOTIFICATIONS_KEY_FILE"))).trim();
    } catch (Exception e) {
      throw new ApiException(503, "Case notifications are not configured");
    }
    if (!expected.matches("[A-Za-z0-9_-]{32,200}"))
      throw new ApiException(503, "Case notifications are not configured");
    String supplied = Json.text(request.getHeader("x-case-notification-key"));
    if (!supplied.matches("[A-Za-z0-9_-]{32,200}")
        || !MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8)))
      throw new ApiException(401, "Service credential required");
  }

  ResponseEntity<?> receiveCases(Map<String, Object> body) {
    String event = Json.text(body.get("eventId")), id = Json.text(body.get("caseId"));
    List<Map<String, Object>> recipients = Json.objects(body.get("recipients"));
    if (!event.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        || !(body.get("caseId") instanceof String)
        || !id.matches("[1-9][0-9]{0,18}")
        || new BigInteger(id).compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0
        || recipients.isEmpty()
        || recipients.size() > 100) throw ApiException.bad("Invalid case interaction notification");
    Map<String, String> actions =
        Map.of(
            "APPROVAL",
            "Approval required",
            "COMPLETE",
            "Action required",
            "SUBMIT_INFORMATION",
            "Information required",
            "REVIEW",
            "Review required",
            "ACKNOWLEDGE",
            "Acknowledgement required");
    String action = actions.get(Json.text(body.get("completionAction")));
    if (action == null
        || (body.get("caseNumber") != null && !(body.get("caseNumber") instanceof String))
        || (body.get("taskName") != null && !(body.get("taskName") instanceof String)))
      throw ApiException.bad("Invalid case interaction notification");
    String number = clip(Json.text(body.getOrDefault("caseNumber", "Case " + id)), 80);
    Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
    for (Map<String, Object> recipient : recipients) {
      String provider = Json.text(recipient.get("provider")), oid = Json.text(recipient.get("oid"));
      if (!List.of("entra", "keycloak").contains(provider))
        throw ApiException.bad("Invalid case interaction notification");
      if (provider.equals("entra")
          && (!oid.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
              || env.get("ENTRA_TENANT_ID").isEmpty()
              || !env.get("ENTRA_TENANT_ID")
                  .equalsIgnoreCase(Json.text(recipient.get("tenantId")))))
        throw ApiException.bad("Invalid case interaction notification");
      Map<String, Object> n =
          notifications.normalize(
              Json.map(
                  "recipient",
                  recipient,
                  "source",
                  "cases",
                  "eventType",
                  "interaction-required",
                  "eventId",
                  event,
                  "title",
                  clip(action + ": " + number, 120),
                  "preview",
                  clip(
                      Json.text(body.getOrDefault("taskName", action))
                          + ". Open the case to respond.",
                      240),
                  "targetPath",
                  "/workflow/cases/" + id));
      unique.put(Json.text(n.get("recipientKey")), n);
    }
    int created = notifications.cases(new ArrayList<>(unique.values()));
    return ResponseEntity.status(created > 0 ? 201 : 200)
        .body(Json.map("acceptedCount", unique.size(), "createdCount", created));
  }

  @PostMapping("/internal/delegation")
  public ResponseEntity<?> delegation(
      @RequestBody Map<String, Object> body, HttpServletRequest request) {
    requireInternalKey(request);
    return receiveDelegation(body);
  }

  ResponseEntity<?> receiveDelegation(Map<String, Object> body) {
    List<Map<String, Object>> events = Json.objects(body.get("events"));
    if (events.isEmpty() || events.size() > 20) throw ApiException.bad("Invalid delegation events");
    List<Map<String, Object>> batch = new ArrayList<>();
    for (Map<String, Object> event : events) {
      String eventId = Notifications.bounded(event.get("eventId"), "eventId", 36);
      try {
        if (!UUID.fromString(eventId).toString().equalsIgnoreCase(eventId))
          throw new IllegalArgumentException();
      } catch (IllegalArgumentException invalid) {
        throw ApiException.bad("Invalid delegation event ID");
      }
      String recipient = Notifications.bounded(event.get("recipientId"), "recipientId", 120);
      if (!recipient.matches(
              "entra-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
          || !env.get("ENTRA_TENANT_ID").equalsIgnoreCase(recipient.substring(6, 42)))
        throw ApiException.bad("Invalid delegation recipient");
      batch.add(
          notifications.normalize(
              Json.map(
                  "recipient",
                  Json.map("provider", "entra", "oid", recipient.substring(43)),
                  "source",
                  "delegation",
                  "eventType",
                  "delegation-update",
                  "eventId",
                  "delegation:" + eventId,
                  "title",
                  Notifications.bounded(event.get("title"), "title", 120),
                  "preview",
                  Notifications.bounded(event.get("preview"), "preview", 240),
                  "targetPath",
                  "/my/availability")));
    }
    int created = notifications.cases(batch);
    return ResponseEntity.status(created > 0 ? 201 : 200)
        .body(Json.map("acceptedCount", batch.size(), "createdCount", created));
  }

  static String clip(String text, int max) {
    return text.substring(0, Math.min(text.length(), max));
  }

  @GetMapping(value = "/stream", produces = "text/event-stream")
  public SseEmitter stream(HttpServletRequest request, HttpServletResponse response) {
    User user = User.from(request);
    String sessionId = Json.text(NavigationController.session(request).get("sessionId"));
    SseEmitter emitter = new SseEmitter(240_000L);
    synchronized (streams) {
      long owners =
          streams.values().stream().filter(u -> u.ownerKey().equals(user.ownerKey())).count();
      if (streams.size() >= 2000 || owners >= 6) {
        response.setHeader("Retry-After", "30");
        throw new ApiException(429, "Too many notification streams");
      }
      streams.put(emitter, user);
    }
    response.setHeader("Cache-Control", "no-store, no-transform");
    response.setHeader("X-Accel-Buffering", "no");
    AtomicBoolean closed = new AtomicBoolean();
    AtomicBoolean refreshQueued = new AtomicBoolean();
    AtomicBoolean refreshPending = new AtomicBoolean();
    AtomicBoolean initialized = new AtomicBoolean();
    AtomicReference<Runnable> unsubscribe = new AtomicReference<>(() -> {});
    Object sendLock = new Object();
    String[] last = {null};
    ScheduledFuture<?>[] job = {null};
    Runnable close =
        () -> {
          if (closed.compareAndSet(false, true)) {
            unsubscribe.get().run();
            closers.remove(emitter);
            streams.remove(emitter);
            if (job[0] != null) job[0].cancel(false);
            emitter.complete();
          }
        };
    closers.put(emitter, close);
    emitter.onCompletion(close);
    emitter.onTimeout(close);
    emitter.onError(e -> close.run());
    java.util.function.Consumer<Object> send =
        value -> {
          synchronized (sendLock) {
            if (closed.get()) return;
            try {
              String data = Json.encode(value), hash = Json.sha256(data);
              if (!hash.equals(last[0])) {
                last[0] = hash;
                emitter.send(SseEmitter.event().id(hash).name("notifications").data(data));
              } else emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (Exception e) {
              close.run();
            }
          }
        };
    java.util.function.BooleanSupplier authorized = () -> {
      if (closed.get()) return false;
      Object expiry = user.claims().get("exp");
      boolean expired = expiry instanceof Instant instant
          ? instant.isBefore(Instant.now())
          : expiry instanceof Number n && n.longValue() * 1000 <= System.currentTimeMillis();
      if (!user.provider().equals("bypass")
          && (!sessions.valid(sessions.read(sessionId), user) || expired)) {
        try {
          synchronized (sendLock) {
            if (!closed.get()) emitter.send(SseEmitter.event().name("session-expired").data("{}"));
          }
        } catch (Exception disconnected) {
          // Expiry still closes a disconnected stream.
        } finally { close.run(); }
        return false;
      }
      return true;
    };
    Runnable refresh =
        () -> {
          try {
            if (!authorized.getAsBoolean()) return;
            User current;
            try {
              current = rbac == null ? user : rbac.applicationUser(user);
            } catch (ApiException unavailable) {
              if (unavailable.status == 503) return;
              throw unavailable;
            }
            Object summary = notifications.summary(current);
            if (authorized.getAsBoolean()) send.accept(summary);
          } catch (Exception e) {
            close.run();
          }
        };
    Runnable requestRefresh =
        new Runnable() {
        @Override public void run() {
          refreshPending.set(true);
          if (!initialized.get() || closed.get() || !refreshQueued.compareAndSet(false, true)) return;
          try {
            executor.execute(
                () -> {
                  try {
                    do {
                      refreshPending.set(false);
                      refresh.run();
                    } while (!closed.get() && refreshPending.get());
                  } finally {
                    refreshQueued.set(false);
                    // A signal can arrive between the loop condition and clearing the queued flag.
                    if (!closed.get() && refreshPending.get()) run();
                  }
                });
          } catch (RejectedExecutionException stopping) {
            close.run();
          }
        }
        };
    unsubscribe.set(notifications.subscribe(user.ownerKey(), requestRefresh));
    if (closed.get()) unsubscribe.get().run();
    else {
      // Subscribe before the first read; retain changes arriving during that read.
      // Initial failures remain HTTP errors so the browser uses its existing retry backoff.
      try {
        if (authorized.getAsBoolean()) {
          Object initial = notifications.summary(user);
          if (authorized.getAsBoolean()) send.accept(initial);
        }
      } catch (RuntimeException unavailable) { close.run(); throw unavailable; }
      initialized.set(true);
      if (refreshPending.get()) requestRefresh.run();
    }
    Runnable heartbeat = () -> {
      try {
        synchronized (sendLock) {
          if (authorized.getAsBoolean()) emitter.send(SseEmitter.event().comment("heartbeat"));
        }
      } catch (Exception unavailable) { close.run(); }
    };
    job[0] = executor.scheduleWithFixedDelay(heartbeat, 20, 20, TimeUnit.SECONDS);
    if (closed.get()) job[0].cancel(false);
    return emitter;
  }

  @PreDestroy
  public void stop() {
    new ArrayList<>(closers.values()).forEach(Runnable::run);
    executor.shutdownNow();
  }
}
