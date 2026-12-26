package com.uobkh.notification.delivery;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

/** SES events and the delivery outcome they set ({@code V6__ses_delivery_events.sql}). */
@Repository
public class DeliveryEventRepository {
    // The order outcomes may move in: an update only ever raises the rank, never lowers it.
    private static final String RANK = """
            CASE %s WHEN 'DELAYED' THEN 1 WHEN 'DELIVERED' THEN 2 WHEN 'BOUNCED' THEN 3 WHEN 'REJECTED' THEN 3
                    WHEN 'COMPLAINED' THEN 4 ELSE 0 END""";

    private final JdbcClient jdbc;

    public DeliveryEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The delivery SES sent as {@code messageId}, with its primary address. */
    public record Target(long deliveryId, String address) { }

    public Optional<Target> target(String messageId) {
        return jdbc.sql("""
                        SELECT id, address FROM notification_delivery
                        WHERE provider_message_id = :messageId ORDER BY id LIMIT 1
                        """)
                .param("messageId", messageId)
                .query((rs, row) -> new Target(rs.getLong("id"), rs.getString("address")))
                .optional();
    }

    /**
     * Stores the event once. Returns false when its key was stored before: the unique key makes a concurrent copy on
     * another replica wait for the first to commit, then insert nothing.
     */
    public boolean insert(SesEvent event, long deliveryId, Instant receivedAt) {
        return jdbc.sql("""
                        INSERT INTO notification_delivery_event (event_key, delivery_ref, provider_message_id, event_type,
                                                                 recipient, detail, occurred_at, received_at)
                        VALUES (:key, :deliveryId, :messageId, :type, :recipient, :detail, :occurredAt, :receivedAt)
                        ON CONFLICT (event_key) DO NOTHING
                        """)
                .param("key", event.key())
                .param("deliveryId", deliveryId)
                .param("messageId", event.messageId())
                .param("type", event.type().name())
                .param("recipient", event.recipient())
                .param("detail", event.detail())
                .param("occurredAt", Timestamp.from(event.occurredAt()))
                .param("receivedAt", Timestamp.from(receivedAt))
                .update() == 1;
    }

    /** Sets the delivery's outcome unless it already has one of the same or a higher rank. */
    public boolean raiseOutcome(long deliveryId, String outcome, String detail, Instant occurredAt, Instant now) {
        return jdbc.sql("""
                        UPDATE notification_delivery
                        SET outcome = :outcome, outcome_detail = :detail, outcome_at = :occurredAt, updated_at = :now
                        WHERE id = :id AND %s < %s
                        """.formatted(RANK.formatted("COALESCE(outcome, '')"), RANK.formatted(":outcome")))
                .param("outcome", outcome)
                .param("detail", detail)
                .param("occurredAt", Timestamp.from(occurredAt))
                .param("now", Timestamp.from(now))
                .param("id", deliveryId)
                .update() == 1;
    }
}
