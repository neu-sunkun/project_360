package com.uobkh.pif.intake.graph;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Graph mailbox events (one per message id, first insert wins) and the mailbox's delta cursor and subscription. Claims
 * and leases make every job safe on every replica at once.
 */
@Repository
public class MailboxEventRepository {
    private final JdbcClient jdbc;

    public MailboxEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Claim(UUID id, UUID token, String graphMessageId, int attempts) { }

    public record State(String deltaLink, Instant deltaAt, String subscriptionId, Instant subscriptionExpires) { }

    /** Records each id once; returns how many were new. */
    public int record(List<String> graphMessageIds, String source, Instant now) {
        int added = 0;
        for (String id : graphMessageIds) {
            added += jdbc.sql("""
                    INSERT INTO mailbox_event(id, graph_message_id, source, status, created_at)
                    VALUES (:id, :message, :source, 'PENDING', :now)
                    ON CONFLICT (graph_message_id) DO NOTHING
                    """)
                    .param("id", UUID.randomUUID()).param("message", id).param("source", source)
                    .param("now", Timestamp.from(now))
                    .update();
        }
        return added;
    }

    /**
     * Claims due events, oldest first, committing at once so no lock is held while Graph answers. A RUNNING event
     * whose lease passed is claimed again until its attempts run out; then it is failed here.
     */
    @Transactional
    public List<Claim> claim(int limit, int maxAttempts, Instant now, Instant lockedUntil) {
        jdbc.sql("""
                UPDATE mailbox_event
                   SET status = 'FAILED', locked_until = NULL, claim_token = NULL, completed_at = :now,
                       error = COALESCE(error, 'Interrupted ' || attempts || ' times')
                 WHERE status IN ('PENDING', 'RUNNING') AND attempts >= :max
                   AND (status = 'PENDING' OR locked_until < :now)
                """)
                .param("now", Timestamp.from(now)).param("max", maxAttempts).update();
        return jdbc.sql("""
                WITH due AS (
                    SELECT id FROM mailbox_event
                     WHERE (status = 'PENDING' AND (locked_until IS NULL OR locked_until < :now))
                        OR (status = 'RUNNING' AND locked_until < :now)
                     ORDER BY created_at
                     FOR UPDATE SKIP LOCKED
                     LIMIT :limit
                )
                UPDATE mailbox_event e
                   SET status = 'RUNNING', attempts = e.attempts + 1, claim_token = gen_random_uuid(),
                       locked_until = :lockedUntil
                  FROM due
                 WHERE e.id = due.id
                RETURNING e.id, e.claim_token, e.graph_message_id, e.attempts
                """)
                .param("now", Timestamp.from(now)).param("lockedUntil", Timestamp.from(lockedUntil))
                .param("limit", limit)
                .query((rs, row) -> new Claim(rs.getObject("id", UUID.class), rs.getObject("claim_token", UUID.class),
                        rs.getString("graph_message_id"), rs.getInt("attempts")))
                .list();
    }

    /** Ends a claim (DONE, GONE); false when the claim was taken over. */
    public boolean finish(Claim claim, String status, Long inboundEmailId, Instant now) {
        return jdbc.sql("""
                UPDATE mailbox_event
                   SET status = :status, inbound_email_id = :email, locked_until = NULL, completed_at = :now,
                       error = NULL
                 WHERE id = :id AND status = 'RUNNING' AND claim_token = :token
                """)
                .param("status", status).param("email", inboundEmailId).param("now", Timestamp.from(now))
                .param("id", claim.id()).param("token", claim.token())
                .update() == 1;
    }

    /** Puts a claim back to wait (Graph or the directory unavailable), to be tried again after the delay. */
    public void retryLater(Claim claim, String error, Instant retryAt) {
        jdbc.sql("""
                UPDATE mailbox_event SET status = 'PENDING', locked_until = :retryAt, error = :error
                 WHERE id = :id AND status = 'RUNNING' AND claim_token = :token
                """)
                .param("retryAt", Timestamp.from(retryAt)).param("error", clip(error))
                .param("id", claim.id()).param("token", claim.token())
                .update();
    }

    public Optional<State> state(String mailbox) {
        return jdbc.sql("SELECT delta_link, delta_at, subscription_id, subscription_expires_at FROM mailbox_state WHERE mailbox = :m")
                .param("m", mailbox)
                .query((rs, row) -> new State(rs.getString("delta_link"), instant(rs.getTimestamp("delta_at")), rs.getString("subscription_id"),
                        instant(rs.getTimestamp("subscription_expires_at"))))
                .optional();
    }

    /** Takes the delta or subscription lease for this mailbox; false while another replica holds it. */
    public boolean lease(String mailbox, String which, Instant now, Instant until) {
        String column = switch (which) {
            case "delta" -> "delta_locked_until";
            case "subscription" -> "subscription_locked_until";
            default -> throw new IllegalArgumentException(which);
        };
        jdbc.sql("INSERT INTO mailbox_state(mailbox, updated_at) VALUES (:m, :now) ON CONFLICT (mailbox) DO NOTHING")
                .param("m", mailbox).param("now", Timestamp.from(now)).update();
        return jdbc.sql("UPDATE mailbox_state SET " + column + " = :until, updated_at = :now WHERE mailbox = :m AND ("
                        + column + " IS NULL OR " + column + " < :now)")
                .param("m", mailbox).param("until", Timestamp.from(until)).param("now", Timestamp.from(now))
                .update() == 1;
    }

    public void release(String mailbox, String which) {
        String column = "delta".equals(which) ? "delta_locked_until" : "subscription_locked_until";
        jdbc.sql("UPDATE mailbox_state SET " + column + " = NULL WHERE mailbox = :m").param("m", mailbox).update();
    }

    public void saveDelta(String mailbox, String deltaLink, Instant now) {
        jdbc.sql("UPDATE mailbox_state SET delta_link = :link, delta_at = :now, updated_at = :now WHERE mailbox = :m")
                .param("link", deltaLink).param("now", Timestamp.from(now)).param("m", mailbox).update();
    }

    public void saveSubscription(String mailbox, String id, Instant expires, Instant now) {
        jdbc.sql("""
                UPDATE mailbox_state SET subscription_id = :id, subscription_expires_at = :expires, updated_at = :now
                 WHERE mailbox = :m
                """)
                .param("id", id).param("expires", expires == null ? null : Timestamp.from(expires))
                .param("now", Timestamp.from(now)).param("m", mailbox).update();
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static String clip(String text) {
        return text == null || text.length() <= 500 ? text : text.substring(0, 500);
    }
}
