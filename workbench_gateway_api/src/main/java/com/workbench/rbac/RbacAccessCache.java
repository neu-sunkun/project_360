package com.workbench.rbac;

import com.workbench.configuration.Database;
import com.workbench.shared.Env;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.sql.Connection;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.postgresql.PGConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

/** Per-process authorization cache. Every API process listens for committed database changes. */
@Component
public class RbacAccessCache {
  private static final Logger LOG = LoggerFactory.getLogger(RbacAccessCache.class);
  static final String CHANNEL = "workbench_rbac_changed";
  static final int MAX_ENTRIES = 10_000;
  static final long LISTENER_HEALTH_MS = 3_000;
  private final Database db;
  private final Env env;
  private final LongSupplier millis;
  private final long ttlMs;
  private final Object gate = new Object();
  private final Object[] loads = new Object[64];
  private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(128, .75f, true);
  private long generation;
  private boolean listening;
  private long lastPoll;
  private volatile boolean closed;
  private volatile Connection listenerConnection;
  private Thread listener;

  public record Loaded<T>(T value, long cacheForMs) {}
  private record Entry(Object value, long expiresAt) {}

  @Autowired
  public RbacAccessCache(Database db, Env env) {
    this(db, env, () -> System.nanoTime() / 1_000_000L);
  }

  RbacAccessCache(Database db, Env env, LongSupplier millis) {
    this.db = db;
    this.env = env;
    this.millis = millis;
    // A fixed upper bound, independent of idle/absolute session lifetime.
    ttlMs = Math.max(1, Math.min(300, env.number("RBAC_ROLE_CACHE_TTL_SECONDS", 300))) * 1000L;
    Arrays.setAll(loads, i -> new Object());
  }

  @PostConstruct
  public synchronized void start() {
    if (listener != null || closed || env.get("ENTRA_ACCESS_DATABASE_URL").isBlank()
        || !Boolean.parseBoolean(env.get("RBAC_ROLE_CACHE_ENABLED", "true"))) return;
    listener = new Thread(this::listen, "rbac-change-listener");
    listener.setDaemon(true);
    listener.start();
  }

  /** In-process invalidation after an API write commits; other processes receive NOTIFY. */
  public void invalidate() {
    synchronized (gate) {
      generation++;
      entries.clear();
    }
  }

  boolean ready() {
    synchronized (gate) {
      return listening && millis.getAsLong() - lastPoll < LISTENER_HEALTH_MS;
    }
  }

  void connected() {
    synchronized (gate) {
      invalidate();
      listening = true;
      lastPoll = millis.getAsLong();
    }
  }

  void polled() {
    synchronized (gate) {
      // Never reuse entries across a stalled listener, even if it subsequently recovers.
      if (millis.getAsLong() - lastPoll >= LISTENER_HEALTH_MS) invalidate();
      lastPoll = millis.getAsLong();
    }
  }

  void disconnected() {
    synchronized (gate) {
      listening = false;
      invalidate();
    }
  }

  @SuppressWarnings("unchecked")
  public <T> T get(String key, Supplier<Loaded<T>> loader) {
    // Bound concurrent loads per key without retaining unbounded user-specific locks.
    synchronized (loads[(key.hashCode() & Integer.MAX_VALUE) % loads.length]) {
      for (int attempt = 0; attempt < 3; attempt++) {
        long observed;
        long started = millis.getAsLong();
        synchronized (gate) {
          observed = ready() ? generation : -1;
          if (observed != -1) {
            Entry entry = entries.get(key);
            if (entry != null && entry.expiresAt() > started) return (T) entry.value();
            entries.remove(key);
          }
        }
        if (observed == -1) return loader.get().value();
        Loaded<T> loaded = loader.get();
        synchronized (gate) {
          // Do not resurrect a result read before an invalidation or listener outage.
          if (generation != observed) continue;
          long until = started + Math.max(0, Math.min(ttlMs, loaded.cacheForMs()));
          if (ready() && until > millis.getAsLong()) {
            entries.put(key, new Entry(loaded.value(), until));
            while (entries.size() > MAX_ENTRIES) entries.remove(entries.keySet().iterator().next());
          }
          return loaded.value();
        }
      }
      // Heavy concurrent policy changes: use a fresh read without retaining the result.
      return loader.get().value();
    }
  }

  private void listen() {
    boolean warned = false;
    while (!closed) {
      try (Connection connection = db.openListenerConnection("entra_access")) {
        listenerConnection = connection;
        connection.setAutoCommit(true);
        try (var statement = connection.createStatement()) {
          statement.setQueryTimeout(5);
          // Cache stays disabled until the owner-run migration is installed and LISTEN commits.
          try (var rs = statement.executeQuery("""
              SELECT count(*) FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid
              JOIN pg_namespace n ON n.oid=c.relnamespace
              WHERE n.nspname='rbac' AND c.relname IN
                ('users','groups','memberships','roles','role_assignments','sync_state')
                AND t.tgname='notify_access_cache' AND t.tgenabled IN ('O','A')
                AND t.tgfoid=to_regprocedure('rbac.notify_access_change()')
              """)) {
            rs.next();
            if (rs.getInt(1) != 6) throw new IllegalStateException("RBAC cache migration required");
          }
          statement.execute("LISTEN " + CHANNEL);
        }
        PGConnection pg = connection.unwrap(PGConnection.class);
        connected();
        LOG.info("RBAC role cache enabled (fixed TTL {} seconds)", ttlMs / 1000);
        warned = false;
        while (!closed) {
          var notifications = pg.getNotifications(1000);
          if (notifications != null && notifications.length > 0) invalidate();
          polled();
        }
      } catch (Exception failure) {
        disconnected();
        if (!closed && !warned) {
          // Do not log JDBC URLs, exception messages, identities or policy payloads.
          LOG.warn("RBAC cache listener unavailable; authorization uses direct database reads");
          warned = true;
        }
      } finally {
        listenerConnection = null;
        disconnected();
      }
      if (!closed) {
        try { Thread.sleep(1000); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
      }
    }
  }

  @PreDestroy
  public void close() {
    closed = true;
    disconnected();
    Connection connection = listenerConnection;
    if (connection != null) try { connection.close(); } catch (Exception ignored) {}
    if (listener != null) listener.interrupt();
  }
}
