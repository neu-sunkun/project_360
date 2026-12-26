package com.uobkh.pif.workflow;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class HandledTaskRepository {
    private final JdbcClient jdbc;

    public HandledTaskRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The stored result JSON of a request already handled. */
    public Optional<String> result(String requestId) {
        return jdbc.sql("SELECT result FROM handled_task WHERE request_id = :requestId")
                .param("requestId", requestId).query(String.class).optional();
    }

    /** Successful business result, including requests with another requestId, read under the order lock. */
    public Optional<String> successfulResult(UUID orderId, String topic, int orderVersion) {
        return jdbc.sql("""
                SELECT result FROM handled_task
                 WHERE order_id = :orderId AND topic = :topic AND order_version = :version
                   AND (result -> 'variables' ->> 'pifReturnOutcome' = 'RETURNED'
                        OR result -> 'variables' ->> 'pifSendOutcome' = 'SENT'
                        OR result -> 'variables' ->> 'pifEamApprovalEmailOutcome' = 'QUEUED')
                 ORDER BY handled_at LIMIT 1
                """)
                .param("orderId", orderId).param("topic", topic).param("version", orderVersion)
                .query(String.class).optional();
    }

    public void insert(String requestId, String taskId, String topic, UUID orderId, Integer orderVersion,
                       String resultJson, Instant now) {
        jdbc.sql("""
                INSERT INTO handled_task(request_id, task_id, topic, order_id, order_version, result, handled_at)
                VALUES (:requestId, :taskId, :topic, :orderId, :orderVersion, CAST(:result AS jsonb), :now)
                """)
                .param("requestId", requestId)
                .param("taskId", taskId)
                .param("topic", topic)
                .param("orderId", orderId)
                .param("orderVersion", orderVersion)
                .param("result", resultJson)
                .param("now", Timestamp.from(now))
                .update();
    }
}
