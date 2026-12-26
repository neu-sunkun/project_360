package com.uobkh.notification.template.authoring;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Persistence for personal drafts and append-only authoring evidence; callers own transactions and policy. */
@Repository
public class TemplateAuthoringRepository {
    private final JdbcClient jdbc;

    public TemplateAuthoringRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    record Draft(UUID id, String key, String owner, long revision, int base, String state,
            String content, String hash, String note, Integer publishedVersion, Instant createdAt, Instant updatedAt) { }
    record SummaryRow(UUID id, String key, String owner, long revision, int base, String state,
            String note, Instant updatedAt, Integer publishedVersion, int latest) { }
    record RevisionRow(long revision, int base, String state, String note, Integer publishedVersion,
            Instant occurredAt, String hash, String action, String actor) { }

    private static final String SUMMARY_SQL = """
            SELECT d.id,d.template_key,d.owner_actor,d.revision,d.base_version,d.state,d.note,d.published_version,d.updated_at,
                COALESCE((SELECT MAX(p.version) FROM notification_template p WHERE p.template_key=d.template_key),0) AS latest
            FROM notification_template_authoring_draft d
            """;

    long countByOwner(String actor) {
        return jdbc.sql("SELECT count(*) FROM notification_template_authoring_draft WHERE owner_actor=:actor")
                .param("actor", actor).query(Long.class).single();
    }

    List<SummaryRow> findByOwner(String actor, int size, long offset) {
        return jdbc.sql(SUMMARY_SQL + " WHERE d.owner_actor=:actor ORDER BY d.updated_at DESC,d.id LIMIT :size OFFSET :offset")
                .param("actor", actor).param("size", size).param("offset", offset)
                .query((rs, row) -> mapSummary(rs)).list();
    }

    long countSubmitted() {
        return jdbc.sql("SELECT count(*) FROM notification_template_authoring_draft WHERE state='SUBMITTED'").query(Long.class).single();
    }

    List<SummaryRow> findSubmitted(int size, long offset) {
        return jdbc.sql(SUMMARY_SQL + " WHERE d.state='SUBMITTED' ORDER BY d.updated_at DESC,d.id LIMIT :size OFFSET :offset")
                .param("size", size).param("offset", offset).query((rs, row) -> mapSummary(rs)).list();
    }

    Optional<Draft> findActive(String key, String owner) {
        return jdbc.sql("SELECT * FROM notification_template_authoring_draft WHERE template_key=:key AND owner_actor=:owner AND state IN ('DRAFT','SUBMITTED')")
                .param("key", key).param("owner", owner).query((rs, row) -> map(rs)).optional();
    }

    long countActive(String key) {
        return jdbc.sql("SELECT count(*) FROM notification_template_authoring_draft WHERE template_key=:key AND state IN ('DRAFT','SUBMITTED')")
                .param("key", key).query(Long.class).single();
    }

    void create(UUID id, String key, String owner, int base, String content, String hash, Instant now) {
        jdbc.sql("""
                INSERT INTO notification_template_authoring_draft(id,template_key,owner_actor,revision,base_version,state,
                    content_json,content_sha256,note,created_at,updated_at)
                VALUES(:id,:key,:owner,1,:base,'DRAFT',:content,:hash,'',:now,:now)
                """).param("id", id).param("key", key).param("owner", owner).param("base", base)
                .param("content", content).param("hash", hash).param("now", Timestamp.from(now)).update();
    }

    long countRevisions(UUID id, boolean includePrivate) {
        return jdbc.sql("SELECT count(*) FROM notification_template_authoring_revision WHERE draft_id=:id" + visible(includePrivate))
                .param("id", id).query(Long.class).single();
    }

    List<RevisionRow> findRevisions(UUID id, boolean includePrivate, int size, long offset) {
        return jdbc.sql("""
                SELECT revision,base_version,state,note,published_version,action,actor,occurred_at,content_sha256
                FROM notification_template_authoring_revision WHERE draft_id=:id
                """ + visible(includePrivate) + " ORDER BY revision DESC LIMIT :size OFFSET :offset")
                .param("id", id).param("size", size).param("offset", offset)
                .query((rs, row) -> new RevisionRow(rs.getLong("revision"), rs.getInt("base_version"), rs.getString("state"),
                        rs.getString("note"), rs.getObject("published_version", Integer.class), rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("content_sha256"), rs.getString("action"), rs.getString("actor"))).list();
    }

    private static String visible(boolean includePrivate) {
        return includePrivate ? "" : " AND state IN ('SUBMITTED','PUBLISHED')";
    }

    void recordPublication(Draft draft, int version, String actor, Instant now) {
        jdbc.sql("""
                INSERT INTO notification_template_authoring_publication(draft_id,submitted_revision,template_key,version,
                    content_sha256,owner_actor,publisher_actor,published_at)
                VALUES(:id,:revision,:key,:version,:hash,:owner,:actor,:now)
                """).param("id", draft.id()).param("revision", draft.revision()).param("key", draft.key()).param("version", version)
                .param("hash", draft.hash()).param("owner", draft.owner()).param("actor", actor).param("now", Timestamp.from(now)).update();
    }

    int update(Draft draft, String content, String hash, int base, String state, String note, Integer version, Instant now) {
        return jdbc.sql("""
                UPDATE notification_template_authoring_draft SET revision=revision+1,base_version=:base,state=:state,
                    content_json=:content,content_sha256=:hash,note=:note,published_version=:version,updated_at=:now
                WHERE id=:id AND revision=:revision
                """).param("base", base).param("state", state).param("content", content).param("hash", hash).param("note", note)
                .param("version", version).param("now", Timestamp.from(now)).param("id", draft.id()).param("revision", draft.revision()).update();
    }

    void recordRevision(Draft draft, String action, String actor) {
        jdbc.sql("""
                INSERT INTO notification_template_authoring_revision(draft_id,revision,base_version,state,content_json,
                    content_sha256,note,published_version,action,actor,occurred_at)
                VALUES(:id,:revision,:base,:state,:content,:hash,:note,:version,:action,:actor,:now)
                """).param("id", draft.id()).param("revision", draft.revision()).param("base", draft.base()).param("state", draft.state())
                .param("content", draft.content()).param("hash", draft.hash()).param("note", draft.note()).param("version", draft.publishedVersion())
                .param("action", action).param("actor", actor).param("now", Timestamp.from(draft.updatedAt())).update();
    }

    void addContributor(UUID id, String actor) {
        jdbc.sql("INSERT INTO notification_template_authoring_contributor(draft_id,actor) VALUES(:id,:actor) ON CONFLICT DO NOTHING")
                .param("id", id).param("actor", actor).update();
    }

    void inheritContributors(UUID id, String key, long legacyRevision) {
        // Audit IDs bound this to the retained shared draft's lifecycle, even if the key had earlier drafts.
        jdbc.sql("""
                INSERT INTO notification_template_authoring_contributor(draft_id,actor)
                SELECT DISTINCT CAST(:id AS uuid),actor FROM configuration_audit
                WHERE entity_type='TEMPLATE' AND entity_key=:key AND action IN ('DRAFT_CREATED','DRAFT_SAVED')
                  AND id >= (SELECT MAX(id) FROM configuration_audit
                             WHERE entity_type='TEMPLATE' AND entity_key=:key AND action='DRAFT_CREATED')
                  AND id <= (SELECT MAX(id) FROM configuration_audit
                             WHERE entity_type='TEMPLATE' AND entity_key=:key AND action IN ('DRAFT_CREATED','DRAFT_SAVED')
                               AND details->>'lockVersion'=:legacyRevision)
                ON CONFLICT DO NOTHING
                """).param("id", id).param("key", key).param("legacyRevision", Long.toString(legacyRevision)).update();
    }

    List<String> contributors(UUID id) {
        return jdbc.sql("SELECT actor FROM notification_template_authoring_contributor WHERE draft_id=:id ORDER BY actor")
                .param("id", id).query(String.class).list();
    }

    Optional<Draft> find(UUID id) {
        return jdbc.sql("SELECT * FROM notification_template_authoring_draft WHERE id=:id").param("id", id)
                .query((rs, row) -> map(rs)).optional();
    }

    Optional<Draft> findRevision(Draft draft, long revision) {
        return jdbc.sql("SELECT * FROM notification_template_authoring_revision WHERE draft_id=:id AND revision=:revision")
                .param("id", draft.id()).param("revision", revision).query((rs, row) -> new Draft(draft.id(), draft.key(), draft.owner(),
                        rs.getLong("revision"), rs.getInt("base_version"), rs.getString("state"), rs.getString("content_json"),
                        rs.getString("content_sha256"), rs.getString("note"), rs.getObject("published_version", Integer.class),
                        draft.createdAt(), rs.getTimestamp("occurred_at").toInstant())).optional();
    }

    private static SummaryRow mapSummary(ResultSet rs) throws SQLException {
        return new SummaryRow(rs.getObject("id", UUID.class), rs.getString("template_key"), rs.getString("owner_actor"),
                rs.getLong("revision"), rs.getInt("base_version"), rs.getString("state"), rs.getString("note"),
                rs.getTimestamp("updated_at").toInstant(), rs.getObject("published_version", Integer.class), rs.getInt("latest"));
    }

    private static Draft map(ResultSet rs) throws SQLException {
        return new Draft(rs.getObject("id", UUID.class), rs.getString("template_key"), rs.getString("owner_actor"), rs.getLong("revision"),
                rs.getInt("base_version"), rs.getString("state"), rs.getString("content_json"), rs.getString("content_sha256"), rs.getString("note"),
                rs.getObject("published_version", Integer.class), rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    }
}
