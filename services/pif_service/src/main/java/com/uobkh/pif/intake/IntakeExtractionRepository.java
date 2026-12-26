package com.uobkh.pif.intake;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The extraction queue on inbound_email for mailbox intake: an accepted Graph email waits PENDING, a runner claims it
 * (SKIP LOCKED, lease, per-claim token), and Bedrock's answer or failure is stored on the row. An email that Bedrock
 * found no order in is set aside as NOT_AN_ORDER. Order creation then picks up DONE emails without an order, while
 * failed accepted extractions are also turned into empty drafts for review.
 */
@Repository
public class IntakeExtractionRepository {
    private final JdbcClient jdbc;

    public IntakeExtractionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Claim(long id, UUID token, String subject, String textBody) { }

    /** An accepted email waiting for its order: who sent it, optional dealer codes and the extracted clients (JSON). */
    public record Extracted(long id, String from, String subject, String dealerCodesJson, String clientsJson,
                            String extractionStatus, String extractionErrorCode) {
        public boolean extractionFailed() { return "FAILED".equals(extractionStatus); }
    }

    /** Every column the result needs, as JSON text where it is JSON. */
    public record Stored(String model, String reasoningJson, String clientsJson, String warningsJson, String rawOutput,
                         String requestJson, int inputTokens, int outputTokens, int cacheReadTokens,
                         int cacheWriteTokens) { }

    @Transactional
    public List<Claim> claim(int limit, int maxAttempts, Instant now, Instant lockedUntil) {
        jdbc.sql("""
                UPDATE inbound_email
                   SET extraction_status = 'FAILED', extraction_locked_until = NULL, extraction_claim_token = NULL,
                       extraction_error_code = 'ABANDONED',
                       extraction_error = 'The extraction was interrupted ' || extraction_attempts || ' times'
                 WHERE extraction_status = 'RUNNING' AND extraction_locked_until < :now
                   AND extraction_attempts >= :max
                """)
                .param("now", Timestamp.from(now)).param("max", maxAttempts).update();
        return jdbc.sql("""
                WITH due AS (
                    SELECT id FROM inbound_email
                     WHERE extraction_status = 'PENDING'
                        OR (extraction_status = 'RUNNING' AND extraction_locked_until < :now)
                     ORDER BY created_at
                     FOR UPDATE SKIP LOCKED
                     LIMIT :limit
                )
                UPDATE inbound_email e
                   SET extraction_status = 'RUNNING', extraction_attempts = e.extraction_attempts + 1,
                       extraction_claim_token = gen_random_uuid(), extraction_locked_until = :lockedUntil
                  FROM due
                 WHERE e.id = due.id
                RETURNING e.id, e.extraction_claim_token, e.subject, e.text_body
                """)
                .param("now", Timestamp.from(now)).param("lockedUntil", Timestamp.from(lockedUntil))
                .param("limit", limit)
                .query((rs, row) -> new Claim(rs.getLong("id"), rs.getObject("extraction_claim_token", UUID.class),
                        rs.getString("subject"), rs.getString("text_body")))
                .list();
    }

    /** Stores Bedrock's answer for the current claim only; no clients means no order: the email is set aside. */
    public boolean complete(Claim claim, Stored result, boolean notAnOrder, Instant now) {
        return jdbc.sql("""
                UPDATE inbound_email
                   SET extraction_status = 'DONE', extraction_locked_until = NULL, extracted_at = :now,
                       extraction_model = :model, extraction_reasoning = CAST(:reasoning AS JSONB),
                       extraction_clients = CAST(:clients AS JSONB), extraction_warnings = CAST(:warnings AS JSONB),
                       extraction_raw = :raw, extraction_request = CAST(:request AS JSONB),
                       input_tokens = :input, output_tokens = :output, cache_read_tokens = :cacheRead,
                       cache_write_tokens = :cacheWrite, extraction_error_code = NULL, extraction_error = NULL,
                       outcome = CASE WHEN :notAnOrder THEN 'REJECTED' ELSE outcome END,
                       rejection_code = CASE WHEN :notAnOrder THEN 'NOT_AN_ORDER' ELSE rejection_code END,
                       rejection_reason = CASE WHEN :notAnOrder THEN 'Bedrock found no order in the email'
                                               ELSE rejection_reason END
                 WHERE id = :id AND extraction_status = 'RUNNING' AND extraction_claim_token = :token
                """)
                .param("now", Timestamp.from(now)).param("model", result.model())
                .param("reasoning", result.reasoningJson()).param("clients", result.clientsJson())
                .param("warnings", result.warningsJson()).param("raw", result.rawOutput())
                .param("request", result.requestJson()).param("input", result.inputTokens())
                .param("output", result.outputTokens()).param("cacheRead", result.cacheReadTokens())
                .param("cacheWrite", result.cacheWriteTokens()).param("notAnOrder", notAnOrder)
                .param("id", claim.id()).param("token", claim.token())
                .update() == 1;
    }

    /** A failed extraction keeps the code, the message, a refused reply and the request, for the reviewer. */
    public boolean fail(Claim claim, String model, String code, String message, String rawOutput, String requestJson,
                        Instant now) {
        return jdbc.sql("""
                UPDATE inbound_email
                   SET extraction_status = 'FAILED', extraction_locked_until = NULL, extracted_at = :now,
                       extraction_model = :model, extraction_error_code = :code, extraction_error = :message,
                       extraction_raw = :raw, extraction_request = CAST(:request AS JSONB)
                 WHERE id = :id AND extraction_status = 'RUNNING' AND extraction_claim_token = :token
                """)
                .param("now", Timestamp.from(now)).param("model", model).param("code", code)
                .param("message", message.length() <= 2000 ? message : message.substring(0, 2000))
                .param("raw", rawOutput).param("request", requestJson)
                .param("id", claim.id()).param("token", claim.token())
                .update() == 1;
    }

    /** Puts a failed extraction back in the queue; false when it is not FAILED. */
    public boolean retry(long id) {
        return jdbc.sql("""
                UPDATE inbound_email SET extraction_status = 'PENDING', extraction_attempts = 0,
                       extraction_error_code = NULL, extraction_error = NULL
                 WHERE id = :id AND extraction_status = 'FAILED' AND order_id IS NULL
                """).param("id", id).update() == 1;
    }

    /** Accepted order emails that have no order yet, oldest first, including failed extractions. */
    public List<Long> awaitingOrder(int limit) {
        return jdbc.sql("""
                SELECT id FROM inbound_email
                 WHERE extraction_status IN ('DONE', 'FAILED') AND outcome = 'ACCEPTED' AND order_id IS NULL
                 ORDER BY created_at LIMIT :limit
                """).param("limit", limit).query(Long.class).list();
    }

    public Optional<Extracted> extracted(long id) {
        return jdbc.sql("""
                SELECT id, from_address, subject, sender_dealer_codes, extraction_clients,
                       extraction_status, extraction_error_code
                  FROM inbound_email
                 WHERE id = :id AND extraction_status IN ('DONE', 'FAILED')
                   AND outcome = 'ACCEPTED' AND order_id IS NULL
                """)
                .param("id", id)
                .query((rs, row) -> new Extracted(rs.getLong("id"), rs.getString("from_address"), rs.getString("subject"),
                        rs.getString("sender_dealer_codes"), rs.getString("extraction_clients"),
                        rs.getString("extraction_status"), rs.getString("extraction_error_code")))
                .optional();
    }

    /**
     * Mailbox orders still waiting for their case (it failed to open, or the replica stopped first). Orders without a
     * sender dealer code are included only when {@code includeUnresolvedOwner} (EKS dev testing).
     */
    public List<UUID> ordersWithoutCase(Instant createdBefore, int limit, boolean includeUnresolvedOwner) {
        return jdbc.sql("""
                SELECT o.id FROM pif_order o JOIN inbound_email e ON e.order_id = o.id
                 WHERE o.process_instance_id IS NULL AND o.status = 'RECEIVED'
                   AND (o.tr_code IS NOT NULL OR :includeUnresolved)
                   AND o.created_at < :before
                 ORDER BY o.created_at LIMIT :limit
                """)
                .param("before", Timestamp.from(createdBefore)).param("limit", limit)
                .param("includeUnresolved", includeUnresolvedOwner)
                .query((rs, row) -> rs.getObject("id", UUID.class)).list();
    }

    /** Links the email to its order in the order's transaction; false when another replica made one first. */
    public boolean attachOrder(long id, UUID orderId) {
        return jdbc.sql("UPDATE inbound_email SET order_id = :order WHERE id = :id AND order_id IS NULL")
                .param("order", orderId).param("id", id).update() == 1;
    }
}
