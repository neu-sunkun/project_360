package com.uobkh.notification.intake;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.notification.common.Channel;
import com.uobkh.notification.intake.NotificationDtos.CopyResponse;
import com.uobkh.notification.intake.NotificationDtos.Correlation;
import com.uobkh.notification.intake.NotificationDtos.DeliveryResponse;
import com.uobkh.notification.intake.NotificationDtos.IntakeChannel;
import com.uobkh.notification.template.TemplateDtos.RenderedMessage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL access to accepted notifications, their deliveries and CC/BCC copies. Callers own the transaction. */
@Repository
public class NotificationRepository {
    private static final String DELIVERY_COLUMNS = """
            d.id, n.notification_id, d.channel, d.address, d.recipient_name, d.recipient_source, d.status,
            d.attempts, d.subject, d.next_attempt_at, d.last_error, d.sent_at, d.updated_at, d.outcome, d.outcome_detail,
            d.outcome_at
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public NotificationRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** A notification row, without its deliveries. */
    public record StoredNotification(long ref, String notificationId, String templateKey, int templateVersion,
                                     IntakeChannel intakeChannel, Map<String, Object> correlation, String createdBy,
                                     Instant createdAt) { }

    /** One delivery row to insert; {@code nextAttemptAt} and {@code lastError} may be null. */
    public record NewDelivery(long notificationRef, Channel channel, String address, String name, String source,
                              RenderedMessage message, String status, Instant nextAttemptAt, String lastError) { }

    public Optional<String> findRequestHash(String notificationId) {
        return jdbc.sql("SELECT request_hash FROM notification WHERE notification_id=:notificationId")
                .param("notificationId", notificationId)
                .query(String.class)
                .optional();
    }

    /** Inserts the notification and returns its row id, or empty if its notificationId already exists. */
    public Optional<Long> insertIfAbsent(String notificationId, String hash, IntakeChannel intakeChannel,
                                         Correlation correlation, String templateKey, int templateVersion,
                                         String actor, Instant now) {
        return jdbc.sql("""
                        INSERT INTO notification(notification_id, request_hash, intake_channel, source, template_key,
                            template_version, correlation, created_by, created_at)
                        VALUES (:notificationId, :hash, :intakeChannel, :source, :templateKey, :templateVersion,
                            CAST(:correlation AS jsonb), :actor, :now)
                        ON CONFLICT (notification_id) DO NOTHING RETURNING id
                        """)
                .param("notificationId", notificationId)
                .param("hash", hash)
                .param("intakeChannel", intakeChannel.name())
                .param("source", correlation.source())
                .param("templateKey", templateKey)
                .param("templateVersion", templateVersion)
                .param("correlation", json(correlation))
                .param("actor", actor)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .optional();
    }

    /** Inserts a delivery and returns its row id. */
    public long insertDelivery(NewDelivery delivery, Instant now) {
        return jdbc.sql("""
                        INSERT INTO notification_delivery(notification_ref, channel, address, recipient_name,
                            recipient_source, subject, text_body, html_body, status, next_attempt_at, last_error,
                            created_at, updated_at)
                        VALUES (:notificationRef, :channel, :address, :name, :source, :subject, :textBody,
                            :htmlBody, :status, :nextAttemptAt, :lastError, :now, :now)
                        RETURNING id
                        """)
                .param("notificationRef", delivery.notificationRef())
                .param("channel", delivery.channel().name())
                .param("address", delivery.address())
                .param("name", delivery.name())
                .param("source", delivery.source())
                .param("subject", delivery.message().subject())
                .param("textBody", delivery.message().textBody())
                .param("htmlBody", delivery.message().htmlBody())
                .param("status", delivery.status())
                .param("nextAttemptAt", delivery.nextAttemptAt() == null ? null : Timestamp.from(delivery.nextAttemptAt()))
                .param("lastError", delivery.lastError())
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .single();
    }

    public void insertCopy(long deliveryRef, String kind, String address, String name, String status) {
        jdbc.sql("""
                        INSERT INTO notification_delivery_copy(delivery_ref, kind, address, name, status)
                        VALUES (:deliveryRef, :kind, :address, :name, :status)
                        """)
                .param("deliveryRef", deliveryRef)
                .param("kind", kind)
                .param("address", address)
                .param("name", name)
                .param("status", status)
                .update();
    }

    public Optional<StoredNotification> findNotification(String notificationId) {
        return jdbc.sql("SELECT * FROM notification WHERE notification_id=:notificationId")
                .param("notificationId", notificationId)
                .query((rs, row) -> new StoredNotification(rs.getLong("id"), rs.getString("notification_id"),
                        rs.getString("template_key"), rs.getInt("template_version"),
                        IntakeChannel.valueOf(rs.getString("intake_channel")), correlation(rs.getString("correlation")),
                        rs.getString("created_by"), rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    /** Deliveries of one notification with their copies, in insertion order. */
    public List<DeliveryResponse> findDeliveries(long notificationRef) {
        return withCopies(jdbc.sql("SELECT " + DELIVERY_COLUMNS
                        + " FROM notification_delivery d JOIN notification n ON n.id = d.notification_ref"
                        + " WHERE d.notification_ref=:notificationRef ORDER BY d.id")
                .param("notificationRef", notificationRef)
                .query((rs, row) -> mapDelivery(rs))
                .list());
    }

    public Optional<DeliveryResponse> findDelivery(long deliveryId) {
        return withCopies(jdbc.sql("SELECT " + DELIVERY_COLUMNS
                        + " FROM notification_delivery d JOIN notification n ON n.id = d.notification_ref WHERE d.id=:id")
                .param("id", deliveryId)
                .query((rs, row) -> mapDelivery(rs))
                .list()).stream().findFirst();
    }

    /** Number of deliveries, optionally only those in {@code status}. */
    public long countDeliveries(String status) {
        return jdbc.sql("SELECT COUNT(*) FROM notification_delivery d" + statusFilter(status))
                .param("status", status)
                .query(Long.class)
                .single();
    }

    /** One page of deliveries with their copies, newest first, optionally only those in {@code status}. */
    public List<DeliveryResponse> findDeliveryPage(String status, int limit, long offset) {
        return withCopies(jdbc.sql("SELECT " + DELIVERY_COLUMNS
                        + " FROM notification_delivery d JOIN notification n ON n.id = d.notification_ref"
                        + statusFilter(status) + " ORDER BY d.id DESC LIMIT :limit OFFSET :offset")
                .param("status", status)
                .param("limit", limit)
                .param("offset", offset)
                .query((rs, row) -> mapDelivery(rs))
                .list());
    }

    /** Re-queues a FAILED delivery with a fresh attempt budget; returns false if it is not FAILED. */
    public boolean requeueFailed(long deliveryId, Instant now) {
        return jdbc.sql("""
                        UPDATE notification_delivery SET status='PENDING', attempts=0, next_attempt_at=:now, updated_at=:now
                        WHERE id=:id AND status='FAILED'
                        """)
                .param("now", Timestamp.from(now))
                .param("id", deliveryId)
                .update() == 1;
    }

    /** A fixed fragment: the status value itself is always bound, and unused parameters are ignored. */
    private static String statusFilter(String status) {
        return status == null ? "" : " WHERE d.status=:status";
    }

    private DeliveryResponse mapDelivery(ResultSet rs) throws SQLException {
        return new DeliveryResponse(rs.getLong("id"), rs.getString("notification_id"),
                Channel.valueOf(rs.getString("channel")), rs.getString("address"),
                rs.getString("recipient_name"), rs.getString("recipient_source"), rs.getString("status"),
                rs.getInt("attempts"), rs.getString("subject"), instant(rs, "next_attempt_at"),
                rs.getString("last_error"), instant(rs, "sent_at"), instant(rs, "updated_at"), rs.getString("outcome"),
                rs.getString("outcome_detail"), instant(rs, "outcome_at"), List.of());
    }

    /** Loads the CC and BCC copies of all given deliveries in one query. */
    private List<DeliveryResponse> withCopies(List<DeliveryResponse> deliveries) {
        if (deliveries.isEmpty()) return deliveries;
        Map<Long, List<CopyResponse>> copies = new HashMap<>();
        jdbc.sql("""
                        SELECT delivery_ref, kind, address, name, status FROM notification_delivery_copy
                        WHERE delivery_ref = ANY (:ids) ORDER BY delivery_ref, kind DESC, address
                        """)
                .param("ids", new SqlArrayValue("bigint", deliveries.stream().map(DeliveryResponse::id).toArray()))
                .query(rs -> {
                    copies.computeIfAbsent(rs.getLong("delivery_ref"), key -> new ArrayList<>()).add(
                            new CopyResponse(rs.getString("kind"), rs.getString("address"), rs.getString("name"),
                                    rs.getString("status")));
                });
        return deliveries.stream()
                .map(delivery -> delivery.withCopies(copies.getOrDefault(delivery.id(), List.of())))
                .toList();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private String json(Correlation correlation) {
        try {
            return objectMapper.writeValueAsString(correlation);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Correlation is not serializable", exception);
        }
    }

    private Map<String, Object> correlation(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored correlation is not valid JSON", exception);
        }
    }
}
