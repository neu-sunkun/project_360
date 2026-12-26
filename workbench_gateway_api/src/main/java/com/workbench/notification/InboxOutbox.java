package com.workbench.notification;

import com.workbench.shared.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import jakarta.annotation.PreDestroy;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** A committed outbox, not a successful network call, acknowledges the local producer. */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${INBOX_SERVICE_URL:}'.isEmpty() && '${INBOX_RABBITMQ_ENABLED:false}' == 'true'")
public class InboxOutbox {
  final InboxOutboxRepository repository;
  final RabbitTemplate rabbit;
  final Env env;
  final AtomicBoolean busy = new AtomicBoolean(), stopping = new AtomicBoolean();
  final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());

  public InboxOutbox(InboxOutboxRepository repository, RabbitTemplate rabbit, Env env) {
    this.repository = repository; this.rabbit = rabbit; this.env = env;
  }

  int enqueue(Map<String, Object> normalized) {
    String id = Json.hash(List.of(normalized.get("source"), normalized.get("eventType"),
        normalized.get("eventId"), normalized.get("recipientKey")));
    // Publish only validated fields; never retain unrelated data from a local caller.
    Map<String, Object> payload = new LinkedHashMap<>(normalized);
    String recipient = Json.text(payload.remove("recipientKey"));
    int separator = recipient.indexOf(':');
    payload.put("recipient", Json.map("provider", recipient.substring(0, separator),
        "oid", recipient.substring(separator + 1)));
    Map<String, Object> envelope = Json.map("version", 1, "kind", "client", "body", payload);
    return repository.enqueue(id, canonicalHash(normalized), envelope);
  }

  static String canonicalHash(Object value) {
    try {
      return Json.sha256(Json.MAPPER.writer()
          .with(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
          .writeValueAsString(value));
    } catch (Exception invalid) { throw ApiException.bad("Invalid inbox event"); }
  }

  @Scheduled(fixedDelay = 1000, initialDelay = 5000)
  public void tick() {
    if (stopping.get() || !busy.compareAndSet(false, true)) return;
    try {
      worker.execute(() -> {
        try { dispatch(); } finally { busy.set(false); }
      });
    } catch (RejectedExecutionException stopped) { busy.set(false); }
  }

  public void dispatch() {
    try {
      for (int index = 0; index < 20 && !stopping.get(); index++) {
        String token = UUID.randomUUID().toString();
        Map<String, Object> row = repository.claim(token);
        if (row == null) return;
        try {
          MessageProperties properties = new MessageProperties();
          properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
          properties.setContentEncoding("UTF-8");
          properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
          properties.setMessageId(Json.text(row.get("id")));
          properties.setUserId(env.get("INBOX_RABBITMQ_USERNAME"));
          CorrelationData confirm = new CorrelationData(UUID.randomUUID().toString());
          rabbit.send(InboxRabbitConfiguration.EXCHANGE, InboxRabbitConfiguration.COMMAND,
              new Message(Json.encode(row.get("payload")).getBytes(StandardCharsets.UTF_8), properties),
              confirm);
          if (!confirm.getFuture().get(5, TimeUnit.SECONDS).isAck() || confirm.getReturned() != null)
            throw new IllegalStateException("Inbox publish was not routed and confirmed");
          repository.published(row.get("id"), token);
        } catch (Exception unavailable) {
          if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
          repository.retry(row.get("id"), token, ((Number) row.get("attempts")).intValue());
          org.slf4j.LoggerFactory.getLogger(InboxOutbox.class)
              .warn("Inbox broker publication pending retry; durable intent retained");
          return;
        }
      }
    } catch (RuntimeException unavailable) {
      org.slf4j.LoggerFactory.getLogger(InboxOutbox.class)
          .warn("Inbox outbox unavailable; source delivery state retained");
    }
  }

  @PreDestroy
  public void stop() { stopping.set(true); worker.shutdownNow(); }
}
