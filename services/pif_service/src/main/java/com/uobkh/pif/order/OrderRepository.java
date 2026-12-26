package com.uobkh.pif.order;

import com.uobkh.pif.order.PifOrder.Client;
import com.uobkh.pif.order.PifOrder.Field;
import com.uobkh.pif.order.PifOrder.Status;
import com.uobkh.pif.order.PifOrder.Underlying;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class OrderRepository {
    private static final TypeReference<Map<String, Field>> FIELDS = new TypeReference<>() { };
    private static final TypeReference<List<Underlying>> UNDERLYINGS = new TypeReference<>() { };
    private static final TypeReference<List<Client>> CLIENTS = new TypeReference<>() { };
    private static final TypeReference<Map<String, Integer>> VERSIONS = new TypeReference<>() { };
    private static final String SELECT = """
            SELECT id, inbound_email_id, tr_code, tr_name, tr_email, status, version, fields, underlyings, clients,
                   fee_remarks, case_id, case_number, process_instance_id, case_error, submitted_version, submitted_by,
                   submitted_at, template_versions, return_note, sent_at, created_at, updated_at
              FROM pif_order
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public OrderRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void insert(PifOrder order) {
        jdbc.sql("""
                INSERT INTO pif_order(id, inbound_email_id, tr_code, tr_name, tr_email, status, version, fields,
                                      underlyings, clients, fee_remarks, created_at, updated_at)
                VALUES (:id, :emailId, :trCode, :trName, :trEmail, :status, :version, CAST(:fields AS jsonb),
                        CAST(:underlyings AS jsonb), CAST(:clients AS jsonb), :feeRemarks, :now, :now)
                """)
                .param("id", order.id())
                .param("emailId", order.inboundEmailId())
                .param("trCode", order.trCode())
                .param("trName", order.trName())
                .param("trEmail", order.trEmail())
                .param("status", order.status().name())
                .param("version", order.version())
                .param("fields", json.writeValueAsString(order.fields()))
                .param("underlyings", json.writeValueAsString(order.underlyings()))
                .param("clients", json.writeValueAsString(order.clients()))
                .param("feeRemarks", order.feeRemarks())
                .param("now", Timestamp.from(order.createdAt()))
                .update();
    }

    public Optional<PifOrder> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(this::map).optional();
    }

    public String reference(UUID id) {
        return jdbc.sql("SELECT reference FROM pif_order WHERE id = :id")
                .param("id", id).query(String.class).single();
    }

    /** The order's TR code and, for an email uploaded through the test intake, who uploaded it. */
    public Optional<OrderAccess.Owner> owner(UUID id) {
        return jdbc.sql("""
                SELECT o.tr_code, e.uploaded_by FROM pif_order o JOIN inbound_email e ON e.id = o.inbound_email_id
                 WHERE o.id = :id
                """).param("id", id)
                .query((rs, row) -> new OrderAccess.Owner(rs.getString("tr_code"), rs.getString("uploaded_by")))
                .optional();
    }

    /** Locks the row for the rest of the transaction, so concurrent decisions on one order are serialised. */
    public Optional<PifOrder> lock(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id FOR UPDATE").param("id", id).query(this::map).optional();
    }

    /** Newest first; an empty status set means every status. */
    public List<PifOrder> list(Collection<Status> statuses, int limit, int offset) {
        return jdbc.sql(SELECT + where(statuses) + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .param("statuses", names(statuses)).param("limit", limit).param("offset", offset)
                .query(this::map).list();
    }

    /** Submitted or returned orders unchanged since before {@code before}, oldest first: candidates for PIF ops. */
    public List<PifOrder> unchangedSince(Collection<Status> statuses, Instant before, int limit) {
        return jdbc.sql(SELECT + where(statuses) + " AND updated_at < :before ORDER BY updated_at, id LIMIT :limit")
                .param("statuses", names(statuses)).param("before", Timestamp.from(before)).param("limit", limit)
                .query(this::map).list();
    }

    public long count(Collection<Status> statuses) {
        return jdbc.sql("SELECT COUNT(*) FROM pif_order" + where(statuses))
                .param("statuses", names(statuses)).query(Long.class).single();
    }

    /** Applies edited content only if the order is still at {@code expectedVersion}; returns false otherwise. */
    public boolean updateContent(PifOrder edited, int expectedVersion, Instant now) {
        return jdbc.sql("""
                UPDATE pif_order
                   SET fields = CAST(:fields AS jsonb), underlyings = CAST(:underlyings AS jsonb),
                       clients = CAST(:clients AS jsonb), fee_remarks = :feeRemarks,
                       status = CASE WHEN status = 'RETURNED' THEN 'AWAITING_VERIFICATION' ELSE status END,
                       version = version + 1, updated_at = :now
                 WHERE id = :id AND version = :version
                """)
                .param("id", edited.id())
                .param("version", expectedVersion)
                .param("fields", json.writeValueAsString(edited.fields()))
                .param("underlyings", json.writeValueAsString(edited.underlyings()))
                .param("clients", json.writeValueAsString(edited.clients()))
                .param("feeRemarks", edited.feeRemarks())
                .param("now", Timestamp.from(now))
                .update() == 1;
    }

    public void attachCase(UUID id, long caseId, String caseNumber, String processInstanceId, String caseError,
                           Instant now) {
        jdbc.sql("""
                UPDATE pif_order
                   SET case_id = :caseId, case_number = :caseNumber, process_instance_id = :processInstanceId,
                       case_error = :caseError, updated_at = :now,
                       status = CASE WHEN status = 'RECEIVED' AND CAST(:processInstanceId AS varchar) IS NOT NULL
                                     THEN 'AWAITING_VERIFICATION' ELSE status END
                 WHERE id = :id
                """)
                .param("id", id)
                .param("caseId", caseId)
                .param("caseNumber", caseNumber)
                .param("processInstanceId", processInstanceId)
                .param("caseError", caseError)
                .param("now", Timestamp.from(now))
                .update();
    }

    public void recordCaseError(UUID id, String error, Instant now) {
        jdbc.sql("UPDATE pif_order SET case_error = :error, updated_at = :now WHERE id = :id")
                .param("id", id)
                .param("error", error.length() <= 2000 ? error : error.substring(0, 2000))
                .param("now", Timestamp.from(now))
                .update();
    }

    public void markSubmitted(UUID id, int version, String actor, Map<String, Integer> templateVersions,
                              Instant now) {
        jdbc.sql("""
                UPDATE pif_order SET status = 'SUBMITTED', submitted_version = :version, submitted_by = :actor,
                                     submitted_at = :now, template_versions = CAST(:templates AS jsonb),
                                     updated_at = :now
                 WHERE id = :id
                """)
                .param("id", id).param("version", version).param("actor", actor)
                .param("templates", json.writeValueAsString(templateVersions)).param("now", Timestamp.from(now))
                .update();
    }

    public void markReturned(UUID id, String note, Instant now) {
        jdbc.sql("UPDATE pif_order SET status = 'RETURNED', return_note = :note, updated_at = :now WHERE id = :id")
                .param("id", id).param("note", note).param("now", Timestamp.from(now))
                .update();
    }

    public void markCancelled(UUID id, Instant now) {
        jdbc.sql("UPDATE pif_order SET status = 'CANCELLED', updated_at = :now WHERE id = :id")
                .param("id", id).param("now", Timestamp.from(now))
                .update();
    }

    public void markSent(UUID id, Instant now) {
        jdbc.sql("UPDATE pif_order SET status = 'SENT', sent_at = :now, updated_at = :now WHERE id = :id")
                .param("id", id).param("now", Timestamp.from(now))
                .update();
    }

    private static String where(Collection<Status> statuses) {
        return statuses.isEmpty() ? "" : " WHERE status IN (:statuses)";
    }

    private static List<String> names(Collection<Status> statuses) {
        // IN () is not valid SQL; the parameter is unused when the set is empty.
        return statuses.isEmpty() ? List.of("") : statuses.stream().map(Status::name).toList();
    }

    private PifOrder map(ResultSet rs, int row) throws SQLException {
        String templates = rs.getString("template_versions");
        return new PifOrder(rs.getObject("id", UUID.class), rs.getLong("inbound_email_id"), rs.getString("tr_code"),
                rs.getString("tr_name"), rs.getString("tr_email"), Status.valueOf(rs.getString("status")),
                rs.getInt("version"), json.readValue(rs.getString("fields"), FIELDS),
                json.readValue(rs.getString("underlyings"), UNDERLYINGS),
                json.readValue(rs.getString("clients"), CLIENTS), rs.getString("fee_remarks"),
                rs.getObject("case_id", Long.class), rs.getString("case_number"), rs.getString("process_instance_id"),
                rs.getString("case_error"), rs.getObject("submitted_version", Integer.class),
                rs.getString("submitted_by"), instant(rs, "submitted_at"),
                templates == null ? null : json.readValue(templates, VERSIONS), rs.getString("return_note"),
                instant(rs, "sent_at"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
