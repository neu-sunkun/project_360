package com.uobkh.pif.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Append-only order history: rows are inserted, never updated or deleted. */
@Repository
public class OrderAuditRepository {
    private static final TypeReference<Map<String, Object>> DETAILS = new TypeReference<>() { };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public OrderAuditRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void record(UUID orderId, String eventType, String actor, Map<String, ?> details, Instant now) {
        jdbc.sql("""
                INSERT INTO order_audit_event(order_id, event_type, actor, occurred_at, details)
                VALUES (:orderId, :eventType, :actor, :now, CAST(:details AS jsonb))
                """)
                .param("orderId", orderId)
                .param("eventType", eventType)
                .param("actor", actor)
                .param("now", Timestamp.from(now))
                .param("details", json.writeValueAsString(details))
                .update();
    }

    /** Ops already told the TR for this version; a late workflow request must not notify again. */
    public boolean returnNoticeHandledManually(UUID orderId, int version) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM order_audit_event
                 WHERE order_id = :orderId AND event_type = 'RETURN_NOTICE_MANUAL'
                   AND details ->> 'version' = :version)
                """)
                .param("orderId", orderId).param("version", Integer.toString(version))
                .query(Boolean.class).single();
    }

    public List<AuditEvent> list(UUID orderId) {
        return jdbc.sql("""
                SELECT event_type, actor, occurred_at, details FROM order_audit_event
                 WHERE order_id = :orderId ORDER BY id
                """)
                .param("orderId", orderId)
                .query((rs, row) -> new AuditEvent(rs.getString("event_type"), rs.getString("actor"),
                        rs.getTimestamp("occurred_at").toInstant(), json.readValue(rs.getString("details"), DETAILS)))
                .list();
    }

    public record AuditEvent(String eventType, String actor, Instant occurredAt, Map<String, Object> details) { }
}
