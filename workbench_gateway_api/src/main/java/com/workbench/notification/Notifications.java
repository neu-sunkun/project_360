package com.workbench.notification;

import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.springframework.stereotype.Service;

@Service
public class Notifications {
  final Database db;
  final ModuleRegistry registry;
  private org.springframework.beans.factory.ObjectProvider<InboxOutbox> brokerOutbox;
  private org.springframework.beans.factory.ObjectProvider<InboxServiceClient> remote;
  private volatile boolean ready;
  private final Map<String, Set<Runnable>> listeners = new ConcurrentHashMap<>();
  static final String SELECT = "id,source,event_type,title,preview,target_path,created_at,read_at";
  static final String WORKFLOW_PUBLISHER = "workflow-publisher";
  static final String DECISION_PUBLISHER = "decision-publisher";
  private static final String WORKFLOW_VISIBILITY =
      " and (event_type<>'workflow-submission' or $2) and (event_type<>'decision-submission' or $3)"
          + " and (event_type<>'workflow-review' or $4)";

  public Notifications(Database db, ModuleRegistry registry) {
    this.db = db;
    this.registry = registry;
  }

  @org.springframework.beans.factory.annotation.Autowired
  void remote(org.springframework.beans.factory.ObjectProvider<InboxServiceClient> remote) { this.remote = remote; }

  InboxServiceClient sharedInbox() { return remote == null ? null : remote.getIfAvailable(); }

  Map<String,Object> scope(User user) {
    return Json.map("owner", user.ownerKey(), "review", canReviewWorkflows(user),
        "publishWorkflows", user.has(WORKFLOW_PUBLISHER), "publishDecisions", user.has(DECISION_PUBLISHER));
  }

  @org.springframework.beans.factory.annotation.Autowired
  public Notifications(Database db, ModuleRegistry registry,
      org.springframework.beans.factory.ObjectProvider<InboxOutbox> brokerOutbox) {
    this(db, registry);
    this.brokerOutbox = brokerOutbox;
  }

  synchronized void ready() {
    if (sharedInbox() != null) return;
    if (ready) return;
    db.update(
        "notifications",
        "create table if not exists workbench_notifications (id uuid primary key,recipient_key text"
            + " not null,source varchar(64) not null,event_type varchar(64) not null,event_id"
            + " varchar(128) not null,title varchar(120) not null,preview varchar(240) not"
            + " null,target_path varchar(512) not null,created_at timestamptz not null default"
            + " now(),read_at timestamptz)");
    db.update(
        "notifications",
        "create table if not exists workbench_case_notification_receipts(event_id varchar(128) not"
            + " null,recipient_key text not null,received_at timestamptz not null default"
            + " now(),primary key(event_id,recipient_key))");
    db.update(
        "notifications",
        "create unique index if not exists workbench_notifications_event_recipient on"
            + " workbench_notifications(source,event_type,event_id,recipient_key)");
    db.update(
        "notifications",
        "create index if not exists workbench_notifications_recipient_recent on"
            + " workbench_notifications(recipient_key,created_at desc,id desc)");
    db.update(
        "notifications",
        "create index if not exists workbench_notifications_unread on"
            + " workbench_notifications(recipient_key) where read_at is null");
    ready = true;
  }

  public static String bounded(Object value, String name, int max) {
    if (!(value instanceof String)
        || Json.text(value).trim().isEmpty()
        || Json.text(value).trim().length() > max)
      throw ApiException.bad(name + " must contain 1 to " + max + " characters");
    return Json.text(value).trim();
  }

  public Map<String, Object> normalize(Map<String, Object> input) {
    Map<String, Object> recipient = Json.object(input.get("recipient"));
    String provider = bounded(recipient.get("provider"), "recipient.provider", 40).toLowerCase(),
        oid = bounded(recipient.get("oid"), "recipient.oid", 200);
    if (!provider.matches("[a-z][a-z0-9-]*") || oid.matches(".*\\s.*"))
      throw ApiException.bad("Invalid notification recipient");
    Map<String, Object> result = Json.map("recipientKey", provider + ":" + oid);
    for (String name : List.of("source", "eventType", "eventId", "title", "preview", "targetPath"))
      result.put(
          name,
          bounded(
              input.get(name),
              name,
              switch (name) {
                case "source", "eventType" -> 64;
                case "eventId" -> 128;
                case "title" -> 120;
                case "preview" -> 240;
                default -> 512;
              }));
    String source = Json.text(result.get("source")),
        type = Json.text(result.get("eventType")),
        path = Json.text(result.get("targetPath"));
    if (!source.matches("[a-z][a-z0-9-]*") || !type.matches("[a-z][a-z0-9-]*"))
      throw ApiException.bad("Invalid notification source or event type");
    Map<String, Object> module =
        registry.all().stream().filter(m -> source.equals(m.get("key"))).findFirst().orElse(null);
    String base = module == null ? "" : Json.text(module.get("path"));
    if (base.isBlank()
        || base.equals("/")
        || !(path.equals(base) || path.startsWith(base + "/"))
        || path.contains("?")
        || path.contains("#")
        || path.contains("\\")
        || path.matches(".*[\\x00-\\x1f].*")
        || Arrays.stream(path.split("/"))
            .anyMatch(
                s -> s.equals(".") || s.equals("..") || s.toLowerCase().matches(".*%(2e|2f|5c).*")))
      throw ApiException.bad("targetPath must be an internal path within the source module");
    return result;
  }

  static Map<String, Object> map(Map<String, Object> row) {
    return Json.map(
        "id",
        row.get("id"),
        "source",
        row.get("source"),
        "eventType",
        row.get("event_type"),
        "title",
        row.get("title"),
        "preview",
        row.get("preview"),
        "targetPath",
        row.get("target_path"),
        "createdAt",
        row.get("created_at"),
        "readAt",
        row.get("read_at"));
  }

  public Object publish(Map<String, Object> body) {
    Map<String, Object> n = normalize(body);
    if (sharedInbox() != null) return sharedInbox().call("publish", body);
    ready();
    List<Map<String, Object>> rows =
        db.query(
            "notifications",
            "insert into"
                + " workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path)"
                + " values ($1,$2,$3,$4,$5,$6,$7,$8) on"
                + " conflict(source,event_type,event_id,recipient_key) do nothing returning "
                + SELECT,
            UUID.randomUUID().toString(),
            n.get("recipientKey"),
            n.get("source"),
            n.get("eventType"),
            n.get("eventId"),
            n.get("title"),
            n.get("preview"),
            n.get("targetPath"));
    boolean created = !rows.isEmpty();
    if (!created)
      rows =
          db.query(
              "notifications",
              "select "
                  + SELECT
                  + " from workbench_notifications where source=$1 and event_type=$2 and"
                  + " event_id=$3 and recipient_key=$4",
              n.get("source"),
              n.get("eventType"),
              n.get("eventId"),
              n.get("recipientKey"));
    if (created) changed(Json.text(n.get("recipientKey")));
    return Json.map("notification", map(rows.getFirst()), "created", created);
  }

  /**
   * Durable idempotent intake for trusted local client producers, including retry after Clear all.
   */
  public int receiveClient(Map<String, Object> body) {
    Map<String, Object> n = validateClient(body);
    if (sharedInbox() != null) return ((Number) sharedInbox().call("enqueue-client", body)).intValue();
    InboxOutbox outbox = brokerOutbox == null ? null : brokerOutbox.getIfAvailable();
    if (outbox != null) return outbox.enqueue(n);
    return receiveClientDirect(body);
  }

  Map<String, Object> validateClient(Map<String, Object> body) {
    Map<String, Object> n = normalize(body);
    String source = Json.text(n.get("source")), type = Json.text(n.get("eventType"));
    if (!(source.equals("master-search") && type.equals("export-completed"))
        && !(source.equals("inhouse-systems")
            && Set.of(
                    "pdpa-consent-created",
                    "pdpa-consent-updated",
                    "pdpa-consent-deleted",
                    "pdpa-report-downloaded")
                .contains(type))) throw ApiException.bad("Unsupported client notification event");
    return n;
  }

  // Broker intake must bypass publication; it commits the original inbox receipt and row together.
  int receiveClientDirect(Map<String, Object> body) {
    Map<String, Object> n = validateClient(body);
    if (sharedInbox() != null) return ((Number)sharedInbox().call("client", body)).intValue();
    String source = Json.text(n.get("source")), type = Json.text(n.get("eventType"));
    ready();
    int created =
        db.transaction(
            "notifications",
            false,
            q -> {
              if (q.update(
                      "insert into"
                          + " workbench_client_notification_receipts(source,event_type,event_id,recipient_key)"
                          + " values($1,$2,$3,$4) on conflict do nothing",
                      source,
                      type,
                      n.get("eventId"),
                      n.get("recipientKey"))
                  == 0) return 0;
              return q.update(
                  "insert into workbench_notifications"
                      + "(id,recipient_key,source,event_type,event_id,title,preview,target_path)"
                      + " values($1,$2,$3,$4,$5,$6,$7,$8) on"
                      + " conflict(source,event_type,event_id,recipient_key) do nothing",
                  UUID.randomUUID().toString(),
                  n.get("recipientKey"),
                  source,
                  type,
                  n.get("eventId"),
                  n.get("title"),
                  n.get("preview"),
                  n.get("targetPath"));
            });
    if (created > 0) changed(Json.text(n.get("recipientKey")));
    return created;
  }

  /** Signals contain no notification body; each stream reloads its own authenticated inbox. */
  public Runnable subscribe(String owner, Runnable listener) {
    listeners.compute(
        owner,
        (key, current) -> {
          if (current == null) current = new CopyOnWriteArraySet<>();
          current.add(listener);
          return current;
        });
    return () ->
        listeners.computeIfPresent(
            owner,
            (key, current) -> {
              current.remove(listener);
              return current.isEmpty() ? null : current;
            });
  }

  void changed(String owner) {
    for (Runnable listener : listeners.getOrDefault(owner, Set.of())) {
      try {
        listener.run();
      } catch (RuntimeException unavailableStream) {
        /* Inbox commit must not depend on a browser. */
      }
    }
  }

  /** A newly established private feed cannot replay gaps: reconcile each connected owner once. */
  void reconnected() {
    listeners.keySet().forEach(this::changed);
  }

  /** Recovery work is bounded by unique currently connected owners, never historical users or tabs. */
  Set<String> connectedOwners() { return Set.copyOf(listeners.keySet()); }

  public Object summary(User user) {
    if (sharedInbox() != null) return sharedInbox().call("summary", scope(user));
    ready();
    Number count =
        (Number)
            db.query(
                    "notifications",
                    "select count(*)::integer as total from workbench_notifications where"
                        + " recipient_key=$1 and read_at is null" + WORKFLOW_VISIBILITY,
                    user.ownerKey(),
                    user.has(WORKFLOW_PUBLISHER),
                    user.has(DECISION_PUBLISHER),
                    canReviewWorkflows(user))
                .getFirst()
                .get("total");
    return Json.map("unreadCount", count, "items", list(user, 8, 0));
  }

  public Object list(User user, int limit, int offset) {
    if (sharedInbox() != null) {
      var args = scope(user); args.put("limit", limit); args.put("offset", offset);
      return sharedInbox().call("list", args);
    }
    ready();
    return db
        .query(
            "notifications",
            "select "
                + SELECT
                + " from workbench_notifications where recipient_key=$1" + WORKFLOW_VISIBILITY
                + " order by created_at desc,id desc limit $5 offset $6",
            user.ownerKey(),
            user.has(WORKFLOW_PUBLISHER),
            user.has(DECISION_PUBLISHER),
            canReviewWorkflows(user),
            limit,
            offset)
        .stream()
        .map(Notifications::map)
        .toList();
  }

  public int clear(User user) {
    if (sharedInbox() != null) {
      int count = ((Number)sharedInbox().call("clear", scope(user))).intValue(); changed(user.ownerKey()); return count;
    }
    ready();
    int count =
        db.update(
            "notifications",
            "delete from workbench_notifications where recipient_key=$1" + WORKFLOW_VISIBILITY,
            user.ownerKey(),
            user.has(WORKFLOW_PUBLISHER),
            user.has(DECISION_PUBLISHER),
            canReviewWorkflows(user));
    if (count > 0) changed(user.ownerKey());
    return count;
  }

  public int markAll(User user) {
    if (sharedInbox() != null) {
      int count = ((Number)sharedInbox().call("mark-all", scope(user))).intValue(); changed(user.ownerKey()); return count;
    }
    ready();
    int count =
        db.update(
            "notifications",
            "update workbench_notifications set read_at=now() where recipient_key=$1 and read_at is"
                + " null" + WORKFLOW_VISIBILITY,
            user.ownerKey(),
            user.has(WORKFLOW_PUBLISHER),
            user.has(DECISION_PUBLISHER),
            canReviewWorkflows(user));
    if (count > 0) changed(user.ownerKey());
    return count;
  }

  public Object mark(User user, String id) {
    if (sharedInbox() != null) {
      var args = scope(user); args.put("id", id);
      Object row = sharedInbox().call("mark", args); changed(user.ownerKey()); return row;
    }
    ready();
    List<Map<String, Object>> rows =
        db.query(
            "notifications",
            "update workbench_notifications set read_at=coalesce(read_at,now()) where"
                + " recipient_key=$1 and id=$5" + WORKFLOW_VISIBILITY + " returning " + SELECT,
            user.ownerKey(),
            user.has(WORKFLOW_PUBLISHER),
            user.has(DECISION_PUBLISHER),
            canReviewWorkflows(user),
            id);
    if (!rows.isEmpty()) changed(user.ownerKey());
    return rows.isEmpty() ? null : map(rows.getFirst());
  }

  public int cases(List<Map<String, Object>> batch) {
    if (sharedInbox() != null) return ((Number)sharedInbox().call("batch", Json.map("items", batch))).intValue();
    ready();
    int created =
        db.transaction(
            "notifications",
            false,
            q -> {
              int count = 0;
              for (Map<String, Object> n : batch) {
                if (q.update(
                        "insert into workbench_case_notification_receipts(event_id,recipient_key)"
                            + " values ($1,$2) on conflict do nothing",
                        n.get("eventId"),
                        n.get("recipientKey"))
                    == 0) continue;
                q.update(
                    "insert into"
                        + " workbench_notifications(id,recipient_key,source,event_type,event_id,title,preview,target_path)"
                        + " values ($1,$2,$3,$4,$5,$6,$7,$8)",
                    UUID.randomUUID().toString(),
                    n.get("recipientKey"),
                    n.get("source"),
                    n.get("eventType"),
                    n.get("eventId"),
                    n.get("title"),
                    n.get("preview"),
                    n.get("targetPath"));
                count++;
              }
              return count;
            });
    if (created > 0)
      batch.stream().map(n -> Json.text(n.get("recipientKey"))).distinct().forEach(this::changed);
    return created;
  }

  public boolean canReviewWorkflows(User user) {
    return registry.all(user).stream()
        .anyMatch(
            m ->
                "/workflow/workflows".equals(m.get("path"))
                    && (!m.containsKey("roles")
                        || Json.array(m.get("roles")).stream()
                            .anyMatch(r -> user.has(Json.text(r)))));
  }

  public Map<String, Object> message(
      User user,
      String source,
      String type,
      String event,
      String title,
      String preview,
      String path) {
    return Json.map(
        "recipient",
        Json.map("provider", user.provider(), "oid", user.oid()),
        "source",
        source,
        "eventType",
        type,
        "eventId",
        event,
        "title",
        title,
        "preview",
        preview,
        "targetPath",
        path);
  }
}
