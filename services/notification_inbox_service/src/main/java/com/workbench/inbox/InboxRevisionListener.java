package com.workbench.inbox;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.*;
import java.util.Properties;
import javax.sql.DataSource;
import org.postgresql.PGConnection;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** A dedicated session on exactly the configured inbox datasource; no separate URL or credential. */
@Component
public class InboxRevisionListener implements SmartLifecycle {
  static final String CHANNEL = "workbench_inbox_changed";
  interface Connections { Connection open() throws SQLException; }
  final Connections connections;
  final InboxRepository repository;
  final ChangeFeed feed;
  volatile boolean running, listening;
  volatile long lastPoll;
  volatile Connection connection;
  Thread worker;

  @org.springframework.beans.factory.annotation.Autowired
  public InboxRevisionListener(DataSource source, InboxRepository repository, ChangeFeed feed) {
    this(() -> {
      var pool = source.unwrap(HikariDataSource.class);
      var properties = new Properties();
      properties.putAll(pool.getDataSourceProperties());
      if (pool.getUsername() != null) properties.setProperty("user", pool.getUsername());
      if (pool.getPassword() != null) properties.setProperty("password", pool.getPassword());
      properties.setProperty("ApplicationName", "workbench-inbox-change-listener");
      properties.putIfAbsent("connectTimeout", "5");
      Connection connection = DriverManager.getConnection(pool.getJdbcUrl(), properties);
      if (pool.getJdbcUrl().startsWith("jdbc:aws-wrapper:")) {
        try (var statement = connection.createStatement()) {
          statement.execute(pool.getConnectionInitSql());
        } catch (SQLException failure) {
          connection.close();
          throw failure;
        }
      }
      return connection;
    }, repository, feed);
  }

  InboxRevisionListener(Connections connections, InboxRepository repository, ChangeFeed feed) {
    this.connections=connections; this.repository=repository; this.feed=feed;
  }

  @Override public synchronized void start() {
    if (running) return;
    if (worker!=null && worker.isAlive()) throw new IllegalStateException("Inbox listener is still stopping");
    running=true;
    worker=Thread.ofVirtual().name("inbox-postgres-listener").start(this::listen);
  }
  public boolean ready() { return listening && System.nanoTime()-lastPoll < 5_000_000_000L; }
  @Override public boolean isRunning() { return running; }
  @Override public int getPhase() { return Integer.MAX_VALUE-1; }

  void listen() {
    boolean warned=false;
    while (running) {
      try (var current=connections.open()) {
        connection=current;
        current.setAutoCommit(true);
        repository.revisionsReady();
        try (var statement=current.createStatement()) {
          statement.setQueryTimeout(5);
          statement.execute("LISTEN " + CHANNEL);
        }
        var pg=current.unwrap(PGConnection.class);
        lastPoll=System.nanoTime(); listening=true; warned=false;
        // LISTEN is committed first. Reconnecting gateways then read authoritative current state.
        feed.close();
        while (running && !current.isClosed()) {
          var signals=pg.getNotifications(1000);
          lastPoll=System.nanoTime();
          if (signals != null) for (var signal : signals) {
            if (!CHANNEL.equals(signal.getName()) || signal.getParameter().length()>1024) continue;
            try {
              String owner=InboxService.owner(Json.object(Json.decode(signal.getParameter())).get("owner"));
              feed.changed(owner); // Only queues bounded work; never performs network writes here.
            } catch (IllegalArgumentException | InboxException invalid) { /* Signals confer no authority. */ }
          }
        }
      } catch (Exception unavailable) {
        if (running && !warned) {
          org.slf4j.LoggerFactory.getLogger(getClass()).warn("Inbox change listener unavailable; revision reconciliation recovers missed signals");
          warned=true;
        }
      } finally { listening=false; connection=null; }
      if (running) try { Thread.sleep(1000); }
      catch (InterruptedException stopping) { Thread.currentThread().interrupt(); break; }
    }
  }

  @Override public synchronized void stop() {
    running=false; listening=false;
    if (worker != null) worker.interrupt();
    var current=connection;
    if (current != null) try { current.close(); } catch (SQLException ignored) {}
    if (worker != null && worker!=Thread.currentThread()) try { worker.join(5000); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
  }
}
