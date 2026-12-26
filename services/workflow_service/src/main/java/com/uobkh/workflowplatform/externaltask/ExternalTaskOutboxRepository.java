package com.uobkh.workflowplatform.externaltask;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code application.external_task_outbox} (V28): requests waiting to be published to workflow.tasks. */
@Repository
public class ExternalTaskOutboxRepository {
    private static final Duration CLAIM_TIMEOUT = Duration.ofSeconds(30);

    private final JdbcClient jdbcClient;
    private final Clock clock;

    public ExternalTaskOutboxRepository(JdbcClient jdbcClient, Clock clock) {
        this.jdbcClient = jdbcClient;
        this.clock = clock;
    }

    /** Joins the caller's transaction: the Flowable job that runs the EXTERNAL_TASK step. */
    public void add(UUID requestId, String topic, String executionId, String processInstanceId, String payload) {
        Instant now = clock.instant();
        jdbcClient.sql("""
                INSERT INTO application.external_task_outbox(
                    id, topic, execution_id, process_instance_id, payload, status, publish_attempts,
                    available_at, created_at
                ) VALUES (:id, :topic, :executionId, :processInstanceId, :payload, 'PENDING', 0, :now, :now)
                """)
                .param("id", requestId)
                .param("topic", topic)
                .param("executionId", executionId)
                .param("processInstanceId", processInstanceId)
                .param("payload", payload)
                .param("now", Timestamp.from(now))
                .update();
    }

    /**
     * Claims due requests in one statement, which commits on its own: nothing is locked while publishing. A request
     * whose publisher stopped is claimed again once its lease expires.
     */
    public List<OutboxMessage> claim(int batchSize, int maxAttempts) {
        Instant now = clock.instant();
        return jdbcClient.sql("""
                WITH candidates AS (
                    SELECT id
                      FROM application.external_task_outbox
                     WHERE publish_attempts < :maxAttempts
                       AND available_at <= :now
                       AND (status = 'PENDING' OR (status = 'PROCESSING' AND locked_until < :now))
                     ORDER BY created_at
                     FOR UPDATE SKIP LOCKED
                     LIMIT :batchSize
                )
                UPDATE application.external_task_outbox outbox
                   SET status = 'PROCESSING', locked_until = :lockedUntil
                  FROM candidates
                 WHERE outbox.id = candidates.id
                RETURNING outbox.id, outbox.topic, outbox.payload, outbox.publish_attempts
                """)
                .param("maxAttempts", maxAttempts)
                .param("now", Timestamp.from(now))
                .param("lockedUntil", Timestamp.from(now.plus(CLAIM_TIMEOUT)))
                .param("batchSize", batchSize)
                .query((rs, rowNum) -> new OutboxMessage(rs.getObject("id", UUID.class), rs.getString("topic"),
                        rs.getString("payload"), rs.getInt("publish_attempts")))
                .list();
    }

    public void markPublished(UUID id) {
        jdbcClient.sql("""
                UPDATE application.external_task_outbox
                   SET status = 'PUBLISHED', published_at = :now, locked_until = NULL, last_error = NULL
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
                UPDATE application.external_task_outbox
                   SET status = :status, publish_attempts = :attempts,
                       available_at = :availableAt, locked_until = NULL, last_error = :lastError
                 WHERE id = :id
                """)
                .param("id", message.id())
                .param("status", attempts >= maxAttempts ? "FAILED" : "PENDING")
                .param("attempts", attempts)
                .param("availableAt", Timestamp.from(clock.instant().plusSeconds(backoffSeconds)))
                .param("lastError", safeError == null || safeError.isBlank() ? "RabbitMQ publication failed"
                        : safeError.length() <= 2000 ? safeError : safeError.substring(0, 2000))
                .update();
    }

    /** Publishes the same request again from scratch: same requestId and payload. False if there is no such request. */
    public boolean requeue(UUID id) {
        return jdbcClient.sql("""
                UPDATE application.external_task_outbox
                   SET status = 'PENDING', publish_attempts = 0, available_at = :now, locked_until = NULL,
                       last_error = NULL, published_at = NULL
                 WHERE id = :id
                """)
                .param("id", id)
                .param("now", Timestamp.from(clock.instant()))
                .update() == 1;
    }

    public record OutboxMessage(UUID id, String topic, String payload, int publishAttempts) { }
}
