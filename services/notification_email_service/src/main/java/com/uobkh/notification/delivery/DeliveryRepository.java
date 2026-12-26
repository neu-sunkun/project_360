package com.uobkh.notification.delivery;

import com.uobkh.notification.common.Channel;
import com.uobkh.notification.delivery.ClaimedDelivery.Copy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * The delivery work queue. Rows are claimed with {@code FOR UPDATE SKIP LOCKED} and a lease, and every write after
 * the claim is guarded by {@code status='SENDING'} and the claim's own {@code attempts}, so it matches nothing once
 * another worker has reclaimed the row.
 */
@Repository
public class DeliveryRepository {
    private final JdbcClient jdbc;

    public DeliveryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Fails rows whose lease expired on their last allowed attempt, and returns how many. */
    public int failExhaustedLeases(Instant now, int maxAttempts, String error) {
        return jdbc.sql("""
                        UPDATE notification_delivery
                        SET status='FAILED', lease_until=NULL, next_attempt_at=NULL, last_error=:error, updated_at=:now
                        WHERE status='SENDING' AND lease_until < :now AND attempts >= :maxAttempts
                        """)
                .param("error", error)
                .param("now", Timestamp.from(now))
                .param("maxAttempts", maxAttempts)
                .update();
    }

    /** Claims up to {@code batchSize} due rows, and expired leases with attempts left, incrementing each attempt. */
    public List<ClaimedDelivery> claim(Instant now, Instant leaseUntil, int maxAttempts, int batchSize) {
        return jdbc.sql("""
                        UPDATE notification_delivery d
                        SET status='SENDING', attempts=d.attempts + 1, lease_until=:leaseUntil, updated_at=:now
                        WHERE d.id IN (
                            SELECT id FROM notification_delivery
                            WHERE (status='PENDING' AND next_attempt_at <= :now)
                               OR (status='SENDING' AND lease_until < :now AND attempts < :maxAttempts)
                            ORDER BY id LIMIT :batchSize FOR UPDATE SKIP LOCKED)
                        RETURNING d.id, d.channel, d.address, d.recipient_name, d.subject, d.text_body, d.html_body,
                            d.attempts,
                            (SELECT n.notification_id FROM notification n WHERE n.id = d.notification_ref) AS notification_id
                        """)
                .param("leaseUntil", Timestamp.from(leaseUntil))
                .param("now", Timestamp.from(now))
                .param("maxAttempts", maxAttempts)
                .param("batchSize", batchSize)
                .query((rs, row) -> new ClaimedDelivery(rs.getLong("id"), rs.getString("notification_id"),
                        Channel.valueOf(rs.getString("channel")), rs.getString("address"),
                        rs.getString("recipient_name"), rs.getString("subject"), rs.getString("text_body"),
                        rs.getString("html_body"), rs.getInt("attempts")))
                .list();
    }

    /** Extends this claim's lease, or returns false if the row is no longer this claim. */
    public boolean renewLease(ClaimedDelivery delivery, Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        UPDATE notification_delivery SET lease_until=:leaseUntil, updated_at=:now
                        WHERE id=:id AND status='SENDING' AND attempts=:attempts
                        """)
                .param("leaseUntil", Timestamp.from(leaseUntil))
                .param("now", Timestamp.from(now))
                .param("id", delivery.id())
                .param("attempts", delivery.attempts())
                .update() == 1;
    }

    /** CC and BCC copies of the delivery that are still to be sent, CC first. */
    public List<Copy> pendingCopies(long deliveryId) {
        return jdbc.sql("""
                        SELECT kind, address, name FROM notification_delivery_copy
                        WHERE delivery_ref=:deliveryRef AND status='PENDING' ORDER BY kind DESC, address
                        """)
                .param("deliveryRef", deliveryId)
                .query(Copy.class)
                .list();
    }

    /** Marks the delivery sent and its pending copies sent, or rejected if listed, in one statement. */
    public void markSent(ClaimedDelivery delivery, String providerMessageId, List<String> rejectedCopies, Instant now) {
        jdbc.sql("""
                        WITH sent AS (
                            UPDATE notification_delivery
                            SET status='SENT', sent_at=:now, provider_message_id=:providerMessageId, lease_until=NULL,
                                next_attempt_at=NULL, last_error=NULL, updated_at=:now
                            WHERE id=:id AND status='SENDING' AND attempts=:attempts
                            RETURNING id)
                        UPDATE notification_delivery_copy
                        SET status = CASE WHEN address = ANY (:rejected) THEN 'REJECTED' ELSE 'SENT' END
                        WHERE delivery_ref IN (SELECT id FROM sent) AND status='PENDING'
                        """)
                .param("now", Timestamp.from(now))
                .param("providerMessageId", providerMessageId)
                .param("id", delivery.id())
                .param("attempts", delivery.attempts())
                .param("rejected", new SqlArrayValue("varchar", rejectedCopies.toArray()))
                .update();
    }

    /** Marks the given copies sent or rejected while this claim still holds the row. */
    public void markCopies(ClaimedDelivery delivery, List<String> accepted, List<String> refused) {
        jdbc.sql("""
                        UPDATE notification_delivery_copy
                        SET status = CASE WHEN address = ANY (:accepted) THEN 'SENT' ELSE 'REJECTED' END
                        WHERE delivery_ref=:id AND status='PENDING'
                          AND (address = ANY (:accepted) OR address = ANY (:refused))
                          AND EXISTS (SELECT 1 FROM notification_delivery
                                      WHERE id=:id AND status='SENDING' AND attempts=:attempts)
                        """)
                .param("accepted", new SqlArrayValue("varchar", accepted.toArray()))
                .param("refused", new SqlArrayValue("varchar", refused.toArray()))
                .param("id", delivery.id())
                .param("attempts", delivery.attempts())
                .update();
    }

    public void markFailed(ClaimedDelivery delivery, String error, Instant now) {
        jdbc.sql("""
                        UPDATE notification_delivery
                        SET status='FAILED', lease_until=NULL, next_attempt_at=NULL, last_error=:error, updated_at=:now
                        WHERE id=:id AND status='SENDING' AND attempts=:attempts
                        """)
                .param("error", error)
                .param("now", Timestamp.from(now))
                .param("id", delivery.id())
                .param("attempts", delivery.attempts())
                .update();
    }

    /** Returns the delivery to the queue, due at {@code nextAttemptAt}. */
    public void reschedule(ClaimedDelivery delivery, Instant nextAttemptAt, String error, Instant now) {
        jdbc.sql("""
                        UPDATE notification_delivery
                        SET status='PENDING', lease_until=NULL, next_attempt_at=:nextAttemptAt, last_error=:error,
                            updated_at=:now
                        WHERE id=:id AND status='SENDING' AND attempts=:attempts
                        """)
                .param("nextAttemptAt", Timestamp.from(nextAttemptAt))
                .param("error", error)
                .param("now", Timestamp.from(now))
                .param("id", delivery.id())
                .param("attempts", delivery.attempts())
                .update();
    }
}
