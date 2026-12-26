package com.uobkh.notification.template;

import com.uobkh.notification.template.TemplateDtos.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class TemplateDraftRepository {
    private final JdbcClient jdbc;

    public TemplateDraftRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    public Optional<TemplateDraftResponse> find(String key) {
        return jdbc.sql("SELECT * FROM notification_template_draft WHERE template_key=:key")
                .param("key", key).query((rs, row) -> new TemplateDraftResponse(rs.getString("template_key"),
                        rs.getObject("base_version", Integer.class), rs.getLong("lock_version"), rs.getString("description"),
                        rs.getString("subject_template"), rs.getString("text_template"), rs.getString("html_template"),
                        rs.getString("created_by"), rs.getTimestamp("created_at").toInstant(),
                        rs.getString("updated_by"), rs.getTimestamp("updated_at").toInstant())).optional();
    }

    /** The caller holds TemplateRepository's transaction-scoped key lock and has checked the revision. */
    public void save(String key, SaveDraftRequest request, String actor, Instant now, boolean exists) {
        var statement = jdbc.sql(exists ? """
                UPDATE notification_template_draft SET description=:description, subject_template=:subject,
                    text_template=:text, html_template=:html, updated_by=:actor, updated_at=:now,
                    lock_version=nextval('notification_template_draft_revision_seq') WHERE template_key=:key
                """ : """
                INSERT INTO notification_template_draft(template_key, base_version, description, subject_template,
                    text_template, html_template, created_by, created_at, updated_by, updated_at)
                VALUES(:key, :base, :description, :subject, :text, :html, :actor, :now, :actor, :now)
                """);
        if (!exists) statement.param("base", request.baseVersion());
        statement.param("key", key).param("description", request.description()).param("subject", request.subject())
                .param("text", request.textBody()).param("html", request.htmlBody()).param("actor", actor)
                .param("now", Timestamp.from(now)).update();
    }

    public void delete(String key) {
        jdbc.sql("DELETE FROM notification_template_draft WHERE template_key=:key").param("key", key).update();
    }

    public List<TemplateAuthoringSummaryResponse> catalogue() {
        return jdbc.sql("""
                WITH published AS (
                    SELECT DISTINCT ON (template_key) template_key, version, description, created_at
                    FROM notification_template ORDER BY template_key, version DESC
                )
                SELECT COALESCE(p.template_key,d.template_key) AS template_key, COALESCE(p.version,0) AS version,
                    CASE WHEN d.template_key IS NOT NULL THEN d.description ELSE p.description END AS description,
                    GREATEST(p.created_at,d.updated_at) AS updated_at, d.template_key IS NOT NULL AS has_draft
                FROM published p FULL OUTER JOIN notification_template_draft d USING(template_key)
                ORDER BY template_key
                """).query((rs, row) -> new TemplateAuthoringSummaryResponse(rs.getString("template_key"), rs.getInt("version"),
                        rs.getString("description"), rs.getTimestamp("updated_at").toInstant(), rs.getBoolean("has_draft"))).list();
    }
}
