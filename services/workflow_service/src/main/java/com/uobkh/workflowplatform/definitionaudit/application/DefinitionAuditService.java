package com.uobkh.workflowplatform.definitionaudit.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditAction;
import com.uobkh.workflowplatform.definitionaudit.DefinitionAuditType;
import com.uobkh.workflowplatform.definitionaudit.api.DefinitionAuditEventResponse;
import com.uobkh.workflowplatform.definitionaudit.api.DefinitionAuditPageResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class DefinitionAuditService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.live.WorkflowChanges changes;

    public DefinitionAuditService(JdbcTemplate jdbc, ObjectMapper objectMapper, Clock clock) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public void record(DefinitionAuditType type, UUID definitionId, String definitionKey,
                       Integer version, DefinitionAuditAction action, String actor,
                       String summary, Map<String, ?> details) {
        // Snapshot every canonical/system content revision too. No updates/deletes are used for history.
        if(version!=null) {
            String table=type==DefinitionAuditType.WORKFLOW?"workflow_version":"decision_version";
            String owner=type==DefinitionAuditType.WORKFLOW?"workflow_definition_id":"decision_definition_id";
            String content=type==DefinitionAuditType.WORKFLOW?"bpmn_xml":"dmn_xml";
            var rows=jdbc.query("SELECT id,lock_version,"+content+" FROM application."+table+" WHERE "+owner+"=? AND version_number=?",
                    (r,n)->new Object[]{r.getObject(1,UUID.class),r.getLong(2),r.getString(3)},definitionId,version);
            for(var row:rows) {
                String xml=(String)row[2];
                jdbc.update("INSERT INTO application.authoring_system_revision(id,definition_type,definition_id,version_id,lock_version,content,content_sha256,actor,occurred_at) SELECT ?,?,?,?,?,?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM application.authoring_system_revision WHERE definition_type=? AND version_id=? AND lock_version=?)",
                        UUID.randomUUID(),type.name(),definitionId,row[0],row[1],xml,contentSha256(xml),actor,Timestamp.from(clock.instant()),type.name(),row[0],row[1]);
            }
        }
        if(changes!=null&&!java.util.Set.of("PREVIEWED","EXPORTED").contains(java.util.Objects.toString(details.get("event"),"")))
            changes.capture("definition-change",null,actor,definitionId.toString());
        try {
            jdbc.update("""
                    INSERT INTO application.definition_audit(definition_type, definition_id, definition_key,
                        version_number, action, actor, occurred_at, summary, details)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, type.name(), definitionId, definitionKey, version, action.name(), actor,
                    Timestamp.from(clock.instant()), summary, objectMapper.writeValueAsString(details));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize definition audit details", exception);
        }
    }

    @Transactional(readOnly = true)
    public DefinitionAuditPageResponse history(DefinitionAuditType type, UUID definitionId,
                                               int page, int size) {
        long totalElements = Objects.requireNonNullElse(jdbc.queryForObject("""
                SELECT COUNT(*) FROM application.definition_audit
                WHERE definition_type=? AND definition_id=?
                """, Long.class, type.name(), definitionId), 0L);
        long offset = Math.multiplyExact((long) page, size);
        List<DefinitionAuditEventResponse> items = jdbc.query("""
                SELECT id, definition_type, definition_id, definition_key, version_number,
                    action, actor, occurred_at, summary, details
                FROM application.definition_audit
                WHERE definition_type=? AND definition_id=?
                ORDER BY occurred_at DESC, id DESC
                LIMIT ? OFFSET ?
                """, (rs, row) -> new DefinitionAuditEventResponse(
                rs.getLong("id"), rs.getString("definition_type"),
                rs.getObject("definition_id", UUID.class), rs.getString("definition_key"),
                nullableInteger(rs.getObject("version_number")), rs.getString("action"),
                rs.getString("actor"), rs.getTimestamp("occurred_at").toInstant(),
                rs.getString("summary"), readDetails(rs.getString("details"))),
                type.name(), definitionId, size, offset);
        int totalPages = totalElements == 0 ? 0 : Math.toIntExact(((totalElements - 1) / size) + 1);
        return new DefinitionAuditPageResponse(items, page, size, totalElements, totalPages,
                page == 0, totalPages == 0 || page >= totalPages - 1);
    }

    public static String contentSha256(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private Map<String, Object> readDetails(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored definition audit details are invalid", exception);
        }
    }

    private static Integer nullableInteger(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }
}
