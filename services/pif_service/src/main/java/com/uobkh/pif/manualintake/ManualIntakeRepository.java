package com.uobkh.pif.manualintake;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/** Read-only polling view for manual uploads; email bodies and model output never leave the repository. */
@Repository
public class ManualIntakeRepository {
    private final JdbcClient jdbc;

    public ManualIntakeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Status> find(long id) {
        return jdbc.sql("""
                SELECT e.id, e.outcome, e.rejection_code, e.rejection_reason, e.extraction_status,
                       e.extraction_error_code, o.id AS order_id, o.status AS order_status,
                       o.case_number, o.case_error
                  FROM inbound_email e
                  LEFT JOIN pif_order o ON o.id = e.order_id
                 WHERE e.id = :id
                """)
                .param("id", id)
                .query((rs, row) -> new Status(rs.getLong("id"), rs.getString("outcome"),
                        rs.getString("rejection_code"), rs.getString("rejection_reason"),
                        rs.getString("extraction_status"), rs.getString("extraction_error_code"),
                        rs.getObject("order_id", UUID.class), rs.getString("order_status"),
                        rs.getString("case_number"), rs.getString("case_error")))
                .optional();
    }

    /** Records who uploaded the email; the first uploader keeps it. */
    public void recordUploader(long id, String uploadedBy) {
        jdbc.sql("UPDATE inbound_email SET uploaded_by = :uploadedBy WHERE id = :id AND uploaded_by IS NULL")
                .param("uploadedBy", uploadedBy).param("id", id).update();
    }

    public record Status(long inboundEmailId, String outcome, String rejectionCode, String rejectionReason,
                         String extractionStatus, String extractionErrorCode, UUID orderId, String orderStatus,
                         String caseNumber, String caseError) { }
}
