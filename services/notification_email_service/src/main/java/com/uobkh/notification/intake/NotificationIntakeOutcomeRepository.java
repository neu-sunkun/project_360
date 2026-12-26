package com.uobkh.notification.intake;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;

@Repository
public class NotificationIntakeOutcomeRepository {
    private final JdbcTemplate jdbc;
    public NotificationIntakeOutcomeRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void record(String id, String requestHash, String source, String status, Instant now) {
        jdbc.update("""
                INSERT INTO notification_intake_outcome(notification_id,request_hash,source,status,updated_at)
                VALUES (?,?,?,?,?) ON CONFLICT(notification_id,request_hash) DO UPDATE
                SET status=EXCLUDED.status,updated_at=EXCLUDED.updated_at
                WHERE notification_intake_outcome.status<>EXCLUDED.status
                """, id, requestHash, source, status, Timestamp.from(now));
    }
}
