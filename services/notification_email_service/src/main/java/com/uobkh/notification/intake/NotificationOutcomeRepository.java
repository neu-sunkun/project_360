package com.uobkh.notification.intake;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Repository
public class NotificationOutcomeRepository {
    private final JdbcTemplate jdbc;
    public NotificationOutcomeRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Snapshot find(List<String> ids) {
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        var deliveries = jdbc.queryForList("""
                SELECT n.notification_id,n.request_hash,d.status,d.last_error,d.updated_at,d.attempts
                FROM notification n JOIN notification_delivery d ON d.notification_ref=n.id
                WHERE n.notification_id IN (
                """ + placeholders + ") ORDER BY d.id", ids.toArray());
        // Historical records are retained for status compatibility, never consumed or replayed.
        var legacy = jdbc.queryForList("SELECT notification_id,status,original_user,source,body,capture_count,replay_count,last_seen_at FROM notification_dead_letter WHERE notification_id IN (" + placeholders + ") ORDER BY id", ids.toArray());
        var intake = jdbc.queryForList("SELECT notification_id,request_hash,source,status,updated_at FROM notification_intake_outcome WHERE notification_id IN (" + placeholders + ") ORDER BY request_hash", ids.toArray());
        return new Snapshot(deliveries, legacy, intake);
    }

    public record Snapshot(List<Map<String, Object>> deliveries, List<Map<String, Object>> legacy, List<Map<String, Object>> intake) { }
}
