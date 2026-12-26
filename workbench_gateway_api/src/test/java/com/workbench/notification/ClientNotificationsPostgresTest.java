package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

import com.workbench.configuration.Database;
import com.workbench.navigation.ModuleRegistry;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

@EnabledIfEnvironmentVariable(named = "JAVA_TEST_DATABASE_URL", matches = ".+")
class ClientNotificationsPostgresTest {
  @Test
  void inboxCommitIsPersonalIdempotentAndCannotResurrectClearedClientEvents() throws Exception {
    try (Fixture f = new Fixture()) {
      AtomicInteger signals = new AtomicInteger();
      Runnable unsubscribe =
          f.inbox.subscribe(
              f.alice.ownerKey(),
              () -> {
                assertEquals(
                    1,
                    Json.array(f.inbox.list(f.alice, 30, 0)).size(),
                    "signal must follow commit");
                signals.incrementAndGet();
              });
      Map<String, Object> event = f.event();
      assertEquals(1, f.inbox.receiveClient(event));
      assertEquals(1, signals.get());
      assertEquals(0, f.inbox.receiveClient(event));
      assertEquals(0, Json.array(f.inbox.list(f.bob, 30, 0)).size());
      unsubscribe.run();
      f.inbox.clear(f.alice);
      assertEquals(0, f.inbox.receiveClient(event));
      assertEquals(0, Json.array(f.inbox.list(f.alice, 30, 0)).size());
      Map<String, Object> unsafe = f.event();
      unsafe.put("targetPath", "/clients/360");
      assertThrows(ApiException.class, () -> f.inbox.receiveClient(unsafe));
    }
  }

  @Test
  void failedInboxInsertRollsBackItsReceiptSoTheSameEventCanRetry() throws Exception {
    try (Fixture f = new Fixture()) {
      f.db.update(
          "notifications",
          "create function reject_fixture_inbox() returns trigger language plpgsql as 'begin raise"
              + " exception ''fixture unavailable''; end'; create trigger reject_fixture_inbox"
              + " before insert on workbench_notifications for each row execute function"
              + " reject_fixture_inbox()");
      Map<String, Object> event = f.event();
      assertThrows(RuntimeException.class, () -> f.inbox.receiveClient(event));
      assertEquals(0, f.count("notifications", "workbench_client_notification_receipts"));
      f.db.update("notifications", "drop trigger reject_fixture_inbox on workbench_notifications");
      assertEquals(1, f.inbox.receiveClient(event));
    }
  }

  static class Fixture implements AutoCloseable {
    final String name = "wb_client_notify_" + UUID.randomUUID().toString().replace("-", "");
    final Connection admin;
    final Database db;
    final Env env;
    final Notifications inbox;
    final User alice = user("alice"), bob = user("bob");

    Fixture() throws Exception {
      URI uri = URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
      String[] credentials = uri.getUserInfo().split(":", 2);
      admin =
          DriverManager.getConnection(
              "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + "/postgres",
              credentials[0],
              credentials[1]);
      admin.createStatement().execute("create database \"" + name + "\"");
      StandardEnvironment environment = new StandardEnvironment();
      String url =
          "postgresql://"
              + uri.getRawUserInfo()
              + "@"
              + uri.getHost()
              + ":"
              + uri.getPort()
              + "/"
              + name;
      environment
          .getPropertySources()
          .addFirst(
              new MapPropertySource(
                  "fixture", Json.map("MASTER_SEARCH_STORE_URL", url)));
      env = new Env(environment);
      db = new Database(env);
      db.update("notifications", Resources.text("sql/client-notifications.sql"));
      inbox = new Notifications(db, new ModuleRegistry(env));
      inbox.ready();
    }

    Map<String, Object> event() {
      return ClientNotificationMessages.pdpa(
          alice,
          "CREATE",
          Json.map(
              "operationId",
              UUID.randomUUID().toString(),
              "batch",
              Json.map("createdRecords", 1, "updatedRecords", 0, "accountCount", 1)));
    }

    int count(String pool, String table) {
      return ((Number)
              db.query(pool, "select count(*) as total from " + table).getFirst().get("total"))
          .intValue();
    }

    static User user(String id) {
      return new User(
          "fixture", id, "Fixture", "fixture@example.invalid", List.of("sup"), Map.of(), id);
    }

    public void close() throws Exception {
      db.close();
      if (!name.matches("wb_client_notify_[a-f0-9]{32}"))
        throw new IllegalStateException("Unsafe fixture database");
      try {
        admin.createStatement().execute("drop database \"" + name + "\" with (force)");
      } finally {
        admin.close();
      }
    }
  }
}
