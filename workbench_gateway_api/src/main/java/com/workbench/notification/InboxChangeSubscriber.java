package com.workbench.notification;

import com.workbench.shared.*;
import jakarta.annotation.PreDestroy;
import java.io.*;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every gateway subscribes independently; only invalidations cross this private stream. */
@Component
@ConditionalOnExpression("!'${INBOX_SERVICE_URL:}'.isEmpty()")
public class InboxChangeSubscriber {
  final InboxServiceClient service;
  final Notifications inbox;
  final AtomicBoolean busy = new AtomicBoolean(), stopping = new AtomicBoolean();
  final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
  volatile InputStream stream;
  public InboxChangeSubscriber(InboxServiceClient service, Notifications inbox) {
    this.service = service; this.inbox = inbox;
  }
  @Scheduled(fixedDelay=2000, initialDelay=1000) public void tick() {
    if (stopping.get() || !busy.compareAndSet(false, true)) return;
    try { worker.execute(() -> {
      try {
        var response = service.http.send(service.request("changes").timeout(Duration.ofMinutes(5))
            .GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        stream = response.body();
        try (var reader = new BufferedReader(new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
          if (response.statusCode() != 200) return;
          // The service registers this feed before sending its initial heartbeat.
          // Resync after registration so changes missed during disconnection are recovered.
          inbox.reconnected();
          String line;
          while (!stopping.get() && (line = reader.readLine()) != null) {
            if (!line.startsWith("data:") || line.length() > 1024) continue;
            String owner = Json.text(Json.object(Json.decode(line.substring(5).trim())).get("owner"));
            if (owner.matches("[a-z][a-z0-9-]{0,39}:[^\\s]{1,200}")) inbox.changed(owner);
          }
        }
      } catch (Exception unavailable) {
        // A successful reconnection reconciles every connected owner's summary.
      } finally { stream = null; busy.set(false); }
    }); } catch (RejectedExecutionException stopped) { busy.set(false); }
  }
  @PreDestroy public void close() {
    stopping.set(true);
    try { if (stream != null) stream.close(); } catch (IOException ignored) { }
    worker.shutdownNow();
  }
}
