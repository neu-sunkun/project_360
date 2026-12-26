package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.shared.Env;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.*;

class InboxChangeSubscriberTest {
  @Test
  void successfulFeedConnectionsRecoverMissedChangesButFailuresDoNot(@TempDir java.nio.file.Path dir)
      throws Exception {
    var requests = new AtomicInteger();
    var stored = new AtomicInteger();
    var observed = new AtomicInteger(-1);
    var reads = new AtomicInteger();
    var inbox = new Notifications(null, null);
    inbox.subscribe("entra:alice", () -> { observed.set(stored.get()); reads.incrementAndGet(); });
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/api/v1/inbox/changes", exchange -> {
      int attempt = requests.incrementAndGet();
      String body = attempt == 1 ? "unavailable" : ":heartbeat\n\n";
      if (attempt == 2) body += "event: inbox-changed\ndata: {\"owner\":\"entra:alice\"}\n\n";
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
      exchange.sendResponseHeaders(attempt == 1 ? 503 : 200, bytes.length);
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.start();
    var key = dir.resolve("inbox.key");
    Files.writeString(key, "synthetic_inbox_service_key_123456789012345");
    var environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
        "INBOX_SERVICE_URL", "http://127.0.0.1:" + server.getAddress().getPort(),
        "INBOX_SERVICE_KEY_FILE", key.toString())));
    var subscriber = new InboxChangeSubscriber(new InboxServiceClient(new Env(environment)), inbox);
    try {
      subscriber.tick();
      NotificationSignalsTest.await(() -> requests.get() == 1 && !subscriber.busy.get());
      assertEquals(0, reads.get());
      stored.set(4);
      subscriber.tick();
      NotificationSignalsTest.await(() -> requests.get() == 2 && !subscriber.busy.get());
      assertEquals(4, observed.get());
      assertEquals(2, reads.get()); // connection reconciliation plus the recipient event
      stored.set(9); // persisted while the private feed was disconnected; no change event follows
      subscriber.tick();
      NotificationSignalsTest.await(() -> requests.get() == 3 && !subscriber.busy.get());
      assertEquals(9, observed.get());
      assertEquals(3, reads.get());
    } finally { subscriber.close(); server.stop(0); }
  }
}
