package com.uobkh.pif.order;

import com.uobkh.pif.workflow.TaskHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The EAM / client approvals of sent orders (dev-only approval test stage, V22): one per order and kind. */
@Repository
public class ApprovalRepository {
    // The handled task is committed with the request email commands. It identifies the submitted version of
    // an order on the shared approval route without asking Workflow Service about every recent non-EAM order.
    private static final String REQUESTS_QUEUED = """
            EXISTS (SELECT 1 FROM handled_task h
                    WHERE h.order_id = o.id AND h.order_version = o.submitted_version AND h.topic = :approvalTopic
                      AND h.result -> 'variables' ->> 'pifEamApprovalEmailOutcome' = 'QUEUED')
            """;
    private final JdbcClient jdbc;

    public ApprovalRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    public Optional<Approval> find(UUID orderId, ApprovalKind kind) {
        return jdbc.sql("SELECT approved_by, approved_at FROM pif_order_approval WHERE order_id = :orderId AND kind = :kind")
                .param("orderId", orderId).param("kind", kind.name())
                .query((rs, row) -> new Approval(rs.getString("approved_by"), rs.getTimestamp("approved_at").toInstant()))
                .optional();
    }

    public void insert(UUID orderId, ApprovalKind kind, String approvedBy, Instant now) {
        jdbc.sql("""
                INSERT INTO pif_order_approval(order_id, kind, approved_by, approved_at)
                VALUES (:orderId, :kind, :approvedBy, :now)
                """).param("orderId", orderId).param("kind", kind.name()).param("approvedBy", approvedBy)
                .param("now", Timestamp.from(now)).update();
    }

    /** The existing V12 business marker: set once, by the first client approval. */
    public void markClientAccepted(UUID orderId, Instant now) {
        jdbc.sql("UPDATE pif_order SET client_accepted_at = COALESCE(client_accepted_at, :now) WHERE id = :orderId")
                .param("orderId", orderId).param("now", Timestamp.from(now)).update();
    }

    public boolean eamApprovalRequestsQueued(UUID orderId) {
        return jdbc.sql("SELECT " + REQUESTS_QUEUED + " FROM pif_order o WHERE o.id = :orderId")
                .param("approvalTopic", TaskHandler.SEND_EAM_APPROVAL_REQUEST)
                .param("orderId", orderId).query(Boolean.class).single();
    }

    /**
     * Recent candidates for one route, newest first. A shared approval can only be taken once, by either kind.
     * Workflow Service confirms whether a candidate actually has the task open.
     */
    public List<Candidate> unapprovedSent(ApprovalKind kind, boolean shared, int limit) {
        return jdbc.sql("""
                SELECT o.id, o.reference, o.case_number, o.case_id, o.process_instance_id, o.sent_at, o.version,
                       (SELECT string_agg(COALESCE(NULLIF(c.value ->> 'name', ''), c.value ->> 'accountNumber'), ', '
                                          ORDER BY c.ordinality)
                          FROM jsonb_array_elements(o.clients) WITH ORDINALITY AS c(value, ordinality)) AS client_names
                  FROM pif_order o
                 WHERE o.status = 'SENT' AND o.case_id IS NOT NULL AND o.process_instance_id IS NOT NULL
                   AND :shared = %s
                   AND NOT EXISTS (SELECT 1 FROM pif_order_approval a
                                   WHERE a.order_id = o.id AND (:shared OR a.kind = :kind))
                 ORDER BY o.sent_at DESC NULLS LAST, o.id DESC
                 LIMIT :limit
                """.formatted(REQUESTS_QUEUED))
                .param("approvalTopic", TaskHandler.SEND_EAM_APPROVAL_REQUEST)
                .param("kind", kind.name()).param("shared", shared).param("limit", limit)
                .query((rs, row) -> new Candidate(rs.getObject("id", UUID.class), rs.getString("reference"),
                        rs.getString("case_number"), rs.getLong("case_id"), rs.getString("process_instance_id"),
                        rs.getString("client_names"),
                        rs.getTimestamp("sent_at") == null ? null : rs.getTimestamp("sent_at").toInstant(),
                        rs.getInt("version")))
                .list();
    }

    public record Approval(String approvedBy, Instant approvedAt) { }

    public record Candidate(UUID orderId, String reference, String caseNumber, long caseId, String processInstanceId,
                            String clientNames, Instant sentAt, int version) { }
}
