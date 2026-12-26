package com.workbench.pdpa;

import com.workbench.configuration.Database;
import com.workbench.servicebridge.FeatureHttp;
import java.time.Duration;
import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Consent, audit and intent commit together in CARS; inbox failures never lose the intent. */
@Component
public class ConsentNotificationOutbox {
  final Database db;
  final FeatureHttp http;
  final Env env;
  final AtomicBoolean busy = new AtomicBoolean(), stopping = new AtomicBoolean();
  final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
  volatile long retryAfter;

  public ConsentNotificationOutbox(Database db, FeatureHttp http, Env env) {
    this.db = db;
    this.http = http;
    this.env = env;
  }

  public static void capture(
      Database.Session transaction, User user, String action, Map<String, Object> result) {
    transaction.update(
        "insert into cars.pdpa_notification_outbox(id,payload) values($1,$2::jsonb)",
        result.get("operationId"),
        Json.encode(ConsentNotificationMessages.pdpa(user, action, result)));
  }

  public void wake() {
    retryAfter = 0;
    tick();
  }

  @Scheduled(fixedDelay = 2000, initialDelay = 10000)
  public void tick() {
    if (stopping.get()
        || System.currentTimeMillis() < retryAfter
        || env.get("PDPA_DATABASE_URL").isEmpty()
        || !busy.compareAndSet(false, true)) return;
    try {
      worker.execute(
          () -> {
            try {
              dispatch();
            } catch (Exception unavailable) {
              retryAfter = System.currentTimeMillis() + 30_000;
              org.slf4j.LoggerFactory.getLogger(ConsentNotificationOutbox.class)
                  .warn(
                      "PDPA notification dispatch unavailable; durable intents retained for retry");
            } finally {
              busy.set(false);
            }
          });
    } catch (RejectedExecutionException stopped) {
      busy.set(false);
    }
  }

  void dispatch() {
    for (int index = 0; index < 20 && !stopping.get(); index++) {
      String token = UUID.randomUUID().toString();
      List<Map<String, Object>> rows =
          db.query(
              "pdpa",
              """
              with candidate as (
                select id from cars.pdpa_notification_outbox
                where delivered_at is null and next_attempt_at<=now()
                  and (lease_until is null or lease_until<now())
                order by created_at,id for update skip locked limit 1
              ) update cars.pdpa_notification_outbox o
                set lease_token=$1,lease_until=now()+interval '2 minutes',attempts=attempts+1
                from candidate where o.id=candidate.id returning o.id,o.payload,o.attempts
              """,
              token);
      if (rows.isEmpty()) return;
      Map<String, Object> row = rows.getFirst();
      try {
        Object accepted = http.call(env.get("WORKBENCH_GATEWAY_URL", "http://backend:4000")
            + "/internal/features/pdpa-notification", Json.object(row.get("payload")), null, Duration.ofSeconds(10));
        if (!Boolean.TRUE.equals(accepted)) throw new IllegalStateException("Notification acknowledgement missing");
        db.update(
            "pdpa",
            "update cars.pdpa_notification_outbox set delivered_at=now(),"
                + " lease_token=null,lease_until=null where id=$1 and lease_token=$2",
            row.get("id"),
            token);
      } catch (Exception unavailable) {
        int attempt = ((Number) row.get("attempts")).intValue();
        db.update(
            "pdpa",
            "update cars.pdpa_notification_outbox set lease_token=null,lease_until=null,"
                + " next_attempt_at=now()+($3 * interval '1 second') where id=$1 and"
                + " lease_token=$2",
            row.get("id"),
            token,
            Math.min(300, 1 << Math.min(attempt, 8)));
        org.slf4j.LoggerFactory.getLogger(ConsentNotificationOutbox.class)
            .warn("PDPA confirmation pending retry; committed consent and audit unchanged");
      }
    }
  }

  @PreDestroy
  public void stop() {
    stopping.set(true);
    worker.shutdownNow();
  }
}
