package com.uobkh.notification.template;

import com.uobkh.notification.common.Channel;
import com.uobkh.notification.template.TemplateDtos.CreateTemplateVersionRequest;
import com.uobkh.notification.template.TemplateDtos.TemplateSummaryResponse;
import com.uobkh.notification.template.TemplateDtos.TemplateVersionResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** SQL access to versioned templates. Callers own the transaction. */
@Repository
public class TemplateRepository {
    private final JdbcClient jdbc;

    public TemplateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Holds a transaction-scoped lock on the key, so concurrent version creation for it runs one at a time. */
    public void lock(String key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:lockKey))")
                .param("lockKey", "template:" + key)
                .query()
                .singleColumn();
    }

    public int nextVersion(String key) {
        return jdbc.sql("SELECT COALESCE(MAX(version), 0) + 1 FROM notification_template WHERE template_key=:key")
                .param("key", key)
                .query(Integer.class)
                .single();
    }

    public void insert(String key, int version, CreateTemplateVersionRequest request, String actor, Instant now) {
        jdbc.sql("""
                        INSERT INTO notification_template(template_key, version, description, subject_template,
                            text_template, html_template, created_by, created_at)
                        VALUES (:key, :version, :description, :subject, :textBody, :htmlBody, :actor, :createdAt)
                        """)
                .param("key", key)
                .param("version", version)
                .param("description", request.description())
                .param("subject", request.subject())
                .param("textBody", request.textBody())
                .param("htmlBody", request.htmlBody())
                .param("actor", actor)
                .param("createdAt", Timestamp.from(now))
                .update();
    }

    /** The latest version of every template. */
    public List<TemplateSummaryResponse> findLatestOfEach() {
        return jdbc.sql("""
                        SELECT DISTINCT ON (template_key) template_key, version, description, created_at
                        FROM notification_template ORDER BY template_key, version DESC
                        """)
                .query((rs, row) -> new TemplateSummaryResponse(rs.getString("template_key"), rs.getInt("version"),
                        rs.getString("description"), rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    /** All versions of one template, newest first. */
    public List<TemplateVersionResponse> findVersions(String key) {
        return jdbc.sql("SELECT * FROM notification_template WHERE template_key=:key ORDER BY version DESC")
                .param("key", key)
                .query((rs, row) -> map(rs))
                .list();
    }

    /** Keyset sweep of latest published metadata, with portable ASCII key ordering. */
    public List<TemplateSummaryResponse> publishedPage(String afterKey, int size) {
        return jdbc.sql("""
                SELECT DISTINCT ON (template_key COLLATE "C") template_key, version, description, created_at
                FROM notification_template WHERE template_key COLLATE "C">:afterKey
                ORDER BY template_key COLLATE "C", version DESC LIMIT :size
                """).param("afterKey",afterKey).param("size",size)
                .query((rs,row)->new TemplateSummaryResponse(rs.getString("template_key"),rs.getInt("version"),
                        rs.getString("description"),rs.getTimestamp("created_at").toInstant())).list();
    }

    public Optional<TemplateVersionResponse> find(String key, int version) {
        return jdbc.sql("SELECT * FROM notification_template WHERE template_key=:key AND version=:version")
                .param("key", key)
                .param("version", version)
                .query((rs, row) -> map(rs))
                .optional();
    }

    public Optional<TemplateVersionResponse> findLatest(String key) {
        return jdbc.sql("SELECT * FROM notification_template WHERE template_key=:key ORDER BY version DESC LIMIT 1")
                .param("key", key)
                .query((rs, row) -> map(rs))
                .optional();
    }

    private TemplateVersionResponse map(ResultSet rs) throws SQLException {
        return new TemplateVersionResponse(rs.getString("template_key"), rs.getInt("version"),
                Channel.valueOf(rs.getString("channel")),
                rs.getString("description"), rs.getString("subject_template"), rs.getString("text_template"),
                rs.getString("html_template"), rs.getString("created_by"), rs.getTimestamp("created_at").toInstant());
    }
}
