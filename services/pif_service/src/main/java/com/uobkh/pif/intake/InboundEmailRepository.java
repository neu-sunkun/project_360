package com.uobkh.pif.intake;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class InboundEmailRepository {
    private final JdbcClient jdbc;

    public InboundEmailRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(String messageId) {
        return jdbc.sql("SELECT COUNT(*) FROM inbound_email WHERE message_id = :messageId")
                .param("messageId", messageId).query(Long.class).single() > 0;
    }

    /** Stores the email; a concurrent insert of the same Message-ID fails on the unique constraint. */
    public long insert(InboundEmail email, String mailboxRef, String outcome, String rejectionCode,
                       String rejectionReason, Instant now) {
        return jdbc.sql("""
                INSERT INTO inbound_email(message_id, mailbox_ref, from_address, subject, received_at, raw_mime,
                                          text_body, html_body, outcome, rejection_code, rejection_reason, created_at)
                VALUES (:messageId, :mailboxRef, :from, :subject, :receivedAt, :raw, :text, :html, :outcome, :code,
                        :reason, :now)
                RETURNING id
                """)
                .param("messageId", email.messageId())
                .param("mailboxRef", mailboxRef)
                .param("from", email.from())
                .param("subject", email.subject())
                .param("receivedAt", Timestamp.from(email.receivedAt()))
                .param("raw", email.raw())
                .param("text", email.textBody())
                .param("html", email.htmlBody())
                .param("outcome", outcome)
                .param("code", rejectionCode)
                .param("reason", rejectionReason)
                .param("now", Timestamp.from(now))
                .query(Long.class).single();
    }

    /**
     * Stores a Graph email with its verdict; an accepted one waits for extraction (PENDING). A copy already stored
     * under the same Message-ID (another Graph id for the same email) is kept, and its id returned. A manually
     * uploaded email rejected before extraction may refresh its verdict after the intake gates run again. The same
     * applies to a historical NOT_AN_ORDER with an empty parsed body when re-parsing the same file recovers text.
     * Raw MIME and archive metadata remain the original evidence; only derived body/extraction data are refreshed.
     */
    public long insertGraph(InboundEmail email, String graphMessageId, String outcome, String rejectionCode,
                            String rejectionReason, String dealerCodesJson, Instant now) {
        Optional<Long> inserted = jdbc.sql("""
                INSERT INTO inbound_email(message_id, mailbox_ref, from_address, subject, received_at, raw_mime,
                                          text_body, html_body, outcome, rejection_code, rejection_reason, created_at,
                                          graph_message_id, sender_dealer_codes, extraction_status)
                VALUES (:messageId, :mailboxRef, :from, :subject, :receivedAt, :raw, :text, :html, :outcome, :code,
                        :reason, :now, :graphId, CAST(:dealers AS JSONB), :extraction)
                ON CONFLICT (message_id) DO UPDATE
                   SET outcome = EXCLUDED.outcome, rejection_code = EXCLUDED.rejection_code,
                       rejection_reason = EXCLUDED.rejection_reason,
                       sender_dealer_codes = EXCLUDED.sender_dealer_codes,
                       text_body = EXCLUDED.text_body,
                       html_body = EXCLUDED.html_body,
                       extraction_status = EXCLUDED.extraction_status,
                       extraction_attempts = 0, extraction_claim_token = NULL, extraction_locked_until = NULL,
                       extraction_model = NULL, extraction_reasoning = NULL, extraction_clients = NULL,
                       extraction_warnings = NULL, extraction_raw = NULL, extraction_request = NULL,
                       extraction_error_code = NULL, extraction_error = NULL, extracted_at = NULL,
                       input_tokens = NULL, output_tokens = NULL, cache_read_tokens = NULL, cache_write_tokens = NULL
                 WHERE inbound_email.outcome = 'REJECTED' AND inbound_email.order_id IS NULL
                   AND (inbound_email.extraction_status IS NULL OR
                        (inbound_email.extraction_status = 'DONE' AND inbound_email.rejection_code = 'NOT_AN_ORDER'
                         AND NULLIF(BTRIM(inbound_email.text_body), '') IS NULL
                         AND NULLIF(BTRIM(EXCLUDED.text_body), '') IS NOT NULL))
                   AND inbound_email.message_id LIKE 'manual:%'
                   AND inbound_email.graph_message_id = inbound_email.message_id
                   AND EXCLUDED.graph_message_id = EXCLUDED.message_id
                RETURNING id
                """)
                .param("messageId", email.messageId())
                .param("mailboxRef", "graph:" + graphMessageId.substring(0, Math.min(graphMessageId.length(), 190)))
                .param("from", email.from())
                .param("subject", email.subject())
                .param("receivedAt", Timestamp.from(email.receivedAt()))
                .param("raw", email.raw())
                .param("text", email.textBody())
                .param("html", email.htmlBody())
                .param("outcome", outcome)
                .param("code", rejectionCode)
                .param("reason", rejectionReason)
                .param("now", Timestamp.from(now))
                .param("graphId", graphMessageId)
                .param("dealers", dealerCodesJson)
                .param("extraction", "ACCEPTED".equals(outcome) ? "PENDING" : null)
                .query(Long.class).optional();
        return inserted.orElseGet(() -> jdbc.sql("SELECT id FROM inbound_email WHERE message_id = :messageId")
                .param("messageId", email.messageId()).query(Long.class).single());
    }

    public Optional<StoredEmail> find(long id) {
        return jdbc.sql("""
                SELECT id, from_address, subject, received_at, text_body, html_body, extraction_clients
                  FROM inbound_email WHERE id = :id
                """)
                .param("id", id)
                .query((rs, row) -> new StoredEmail(rs.getLong("id"), rs.getString("from_address"),
                        rs.getString("subject"), rs.getTimestamp("received_at").toInstant(), rs.getString("text_body"),
                        rs.getString("html_body"), rs.getString("extraction_clients")))
                .optional();
    }

    public List<Rejection> rejections(int limit) {
        return jdbc.sql("""
                SELECT id, from_address, subject, received_at, rejection_code, rejection_reason
                  FROM inbound_email WHERE outcome = 'REJECTED' ORDER BY created_at DESC LIMIT :limit
                """)
                .param("limit", limit)
                .query((rs, row) -> new Rejection(rs.getLong("id"), rs.getString("from_address"),
                        rs.getString("subject"), rs.getTimestamp("received_at").toInstant(),
                        rs.getString("rejection_code"), rs.getString("rejection_reason")))
                .list();
    }

    public record StoredEmail(long id, String from, String subject, Instant receivedAt, String textBody,
                              String htmlBody, String extractionClients) {
        public StoredEmail(long id, String from, String subject, Instant receivedAt, String textBody) {
            this(id, from, subject, receivedAt, textBody, null, null);
        }

        public StoredEmail(long id, String from, String subject, Instant receivedAt, String textBody,
                           String htmlBody) {
            this(id, from, subject, receivedAt, textBody, htmlBody, null);
        }
    }

    public record Rejection(long id, String from, String subject, Instant receivedAt, String code, String reason) { }
}
