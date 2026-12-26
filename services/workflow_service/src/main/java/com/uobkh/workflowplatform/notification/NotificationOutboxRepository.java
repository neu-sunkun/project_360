package com.uobkh.workflowplatform.notification;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

@Repository
public class NotificationOutboxRepository {
    private static final Duration CLAIM_TIMEOUT = Duration.ofSeconds(30);

    private final JdbcClient jdbcClient;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private org.springframework.context.ApplicationEventPublisher events;

    public NotificationOutboxRepository(JdbcClient jdbcClient, Clock clock) {
        this.jdbcClient = jdbcClient;
        this.clock = clock;
    }

    public void add(UUID id, String eventType, int schemaVersion,
                    String aggregateId, String payload) {
        Instant now = clock.instant();
        jdbcClient.sql("""
                INSERT INTO application.notification_outbox(
                    id, event_type, schema_version, aggregate_type, aggregate_id, payload,
                    status, publish_attempts, available_at, created_at
                ) VALUES (:id, :eventType, :schemaVersion, 'PROCESS_INSTANCE', :aggregateId,
                          :payload, 'PENDING', 0, :now, :now)
                """)
                .param("id", id)
                .param("eventType", eventType)
                .param("schemaVersion", schemaVersion)
                .param("aggregateId", aggregateId)
                .param("payload", payload)
                .param("now", Timestamp.from(now))
                .update();
        if(events!=null)events.publishEvent(new com.uobkh.workflowplatform.live.WorkflowWakeups.Work("email"));
    }

    public List<OutboxMessage> claim(int batchSize, int maxAttempts) {
        Instant now = clock.instant();
        return jdbcClient.sql("""
                WITH candidates AS (
                    SELECT id
                      FROM application.notification_outbox
                     WHERE publish_attempts < :maxAttempts
                       AND available_at <= :now
                       AND (status = 'PENDING' OR (status = 'PROCESSING' AND locked_until < :now))
                     ORDER BY created_at
                     FOR UPDATE SKIP LOCKED
                     LIMIT :batchSize
                )
                UPDATE application.notification_outbox outbox
                   SET status = 'PROCESSING', locked_until = :lockedUntil
                  FROM candidates
                 WHERE outbox.id = candidates.id
                RETURNING outbox.id, outbox.event_type, outbox.payload, outbox.publish_attempts
                """)
                .param("maxAttempts", maxAttempts)
                .param("now", Timestamp.from(now))
                .param("lockedUntil", Timestamp.from(now.plus(CLAIM_TIMEOUT)))
                .param("batchSize", batchSize)
                .query((rs, rowNum) -> new OutboxMessage(
                        rs.getObject("id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        rs.getInt("publish_attempts")))
                .list();
    }

    public void markPublished(UUID id) {
        jdbcClient.sql("""
                UPDATE application.notification_outbox
                   SET status = 'PUBLISHED', published_at = :now, locked_until = NULL,
                       last_error = NULL
                 WHERE id = :id
                """)
                .param("id", id)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    public void markPublishFailed(OutboxMessage message, int maxAttempts, String safeError) {
        int attempts = message.publishAttempts() + 1;
        long backoffSeconds = Math.min(60, 1L << Math.min(attempts, 6));
        jdbcClient.sql("""
                UPDATE application.notification_outbox
                   SET status = :status, publish_attempts = :attempts,
                       available_at = :availableAt, locked_until = NULL, last_error = :lastError
                 WHERE id = :id
                """)
                .param("id", message.id())
                .param("status", attempts >= maxAttempts ? "FAILED" : "PENDING")
                .param("attempts", attempts)
                .param("availableAt", Timestamp.from(clock.instant().plusSeconds(backoffSeconds)))
                .param("lastError", truncate(safeError))
                .update();
    }

    private String truncate(String value) {
        if (value == null || value.isBlank()) return "RabbitMQ publication failed";
        return value.length() <= 2000 ? value : value.substring(0, 2000);
    }

    public record OutboxMessage(
            UUID id,
            String eventType,
            String payload,
            int publishAttempts
    ) { }
}
