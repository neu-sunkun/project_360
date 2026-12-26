package com.uobkh.notification.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Map;

/** Append-only record of who changed templates, recipient groups or deliveries, and when. */
@Repository
public class ConfigurationAuditRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ConfigurationAuditRepository(JdbcClient jdbc, ObjectMapper objectMapper, Clock clock) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public void record(String entityType, String entityKey, String action, String actor, Map<String, ?> details) {
        jdbc.sql("""
                        INSERT INTO configuration_audit(entity_type, entity_key, action, actor, details, created_at)
                        VALUES (:entityType, :entityKey, :action, :actor, CAST(:details AS jsonb), :createdAt)
                        """)
                .param("entityType", entityType)
                .param("entityKey", entityKey)
                .param("action", action)
                .param("actor", actor)
                .param("details", json(details))
                .param("createdAt", Timestamp.from(clock.instant()))
                .update();
    }

    private String json(Map<String, ?> details) {
        try {
            return objectMapper.writeValueAsString(details);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Audit details are not serializable", exception);
        }
    }
}
