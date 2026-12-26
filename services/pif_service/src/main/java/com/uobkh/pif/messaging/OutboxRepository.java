package com.uobkh.pif.messaging;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class OutboxRepository {
    private final JdbcClient jdbc;

    public OutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void add(UUID id, String exchange, String routingKey, String messageType, String messageId,
                    String payload, Instant now) {
        jdbc.sql("""
                INSERT INTO message_outbox(id, exchange, routing_key, message_type, message_id, payload,
                                           status, attempts, available_at, created_at)
                VALUES (:id, :exchange, :routingKey, :messageType, :messageId, :payload, 'PENDING', 0, :now, :now)
                """)
                .param("id", id)
                .param("exchange", exchange)
                .param("routingKey", routingKey)
                .param("messageType", messageType)
                .param("messageId", messageId)
                .param("payload", payload)
                .param("now", Timestamp.from(now))
                .update();
    }

    /**
     * Claims due messages in one statement, so the claim commits on its own: nothing is held while publishing.
     * A message whose publisher stopped is reclaimed once its lease expires.
     */
    public List<OutboxMessage> claim(int batchSize, int maxAttempts, Instant now, Instant lockedUntil) {
        return jdbc.sql("""
                WITH candidates AS (
                    SELECT id FROM message_outbox
                     WHERE attempts < :maxAttempts
                       AND available_at <= :now
                       AND (status = 'PENDING' OR (status = 'PROCESSING' AND locked_until < :now))
                     ORDER BY created_at
                     FOR UPDATE SKIP LOCKED
                     LIMIT :batchSize
                )
                UPDATE message_outbox outbox
                   SET status = 'PROCESSING', locked_until = :lockedUntil
                  FROM candidates
                 WHERE outbox.id = candidates.id
                RETURNING outbox.id, outbox.exchange, outbox.routing_key, outbox.message_type, outbox.message_id,
                          outbox.payload, outbox.attempts
                """)
                .param("maxAttempts", maxAttempts)
                .param("now", Timestamp.from(now))
                .param("lockedUntil", Timestamp.from(lockedUntil))
                .param("batchSize", batchSize)
                .query((rs, row) -> new OutboxMessage(rs.getObject("id", UUID.class), rs.getString("exchange"),
                        rs.getString("routing_key"), rs.getString("message_type"), rs.getString("message_id"),
                        rs.getString("payload"), rs.getInt("attempts")))
                .list();
    }

    public void markPublished(UUID id, Instant now) {
        jdbc.sql("""
                UPDATE message_outbox
                   SET status = 'PUBLISHED', published_at = :now, locked_until = NULL, last_error = NULL
                 WHERE id = :id
                """)
                .param("id", id)
                .param("now", Timestamp.from(now))
                .update();
    }

    public void markFailed(OutboxMessage message, int maxAttempts, String error, Instant now) {
        int attempts = message.attempts() + 1;
        long backoffSeconds = Math.min(60, 1L << Math.min(attempts, 6));
        jdbc.sql("""
                UPDATE message_outbox
                   SET status = :status, attempts = :attempts, available_at = :availableAt,
                       locked_until = NULL, last_error = :error
                 WHERE id = :id
                """)
                .param("id", message.id())
                .param("status", attempts >= maxAttempts ? "FAILED" : "PENDING")
                .param("attempts", attempts)
                .param("availableAt", Timestamp.from(now.plusSeconds(backoffSeconds)))
                .param("error", error == null || error.isBlank() ? "Publication failed"
                        : error.length() <= 2000 ? error : error.substring(0, 2000))
                .update();
    }

    public record OutboxMessage(UUID id, String exchange, String routingKey, String messageType, String messageId,
                                String payload, int attempts) { }
}
