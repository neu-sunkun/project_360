package com.uobkh.notification.recipient;

import com.uobkh.notification.recipient.RecipientDtos.Recipient;
import com.uobkh.notification.recipient.RecipientDtos.RecipientGroupResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** SQL access to recipient groups and their members. Callers own the transaction. */
@Repository
public class RecipientGroupRepository {
    private final JdbcClient jdbc;

    public RecipientGroupRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Creates the group, or updates its description and last editor if it exists. */
    public void upsert(String key, String description, String actor, Instant now) {
        jdbc.sql("""
                        INSERT INTO recipient_group(group_key, description, created_by, created_at, updated_by, updated_at)
                        VALUES (:key, :description, :actor, :now, :actor, :now)
                        ON CONFLICT (group_key) DO UPDATE
                        SET description=EXCLUDED.description, updated_by=EXCLUDED.updated_by, updated_at=EXCLUDED.updated_at
                        """)
                .param("key", key)
                .param("description", description)
                .param("actor", actor)
                .param("now", Timestamp.from(now))
                .update();
    }

    /** Replaces all members of the group with the given ones, which must already be normalized and unique. */
    public void replaceMembers(String key, List<Recipient> members) {
        jdbc.sql("DELETE FROM recipient_group_member WHERE group_key=:key").param("key", key).update();
        members.forEach(member -> jdbc.sql("""
                        INSERT INTO recipient_group_member(group_key, email, display_name) VALUES (:key, :email, :name)
                        """)
                .param("key", key)
                .param("email", member.email())
                .param("name", member.name())
                .update());
    }

    public List<RecipientGroupResponse> findAll() {
        return jdbc.sql("SELECT * FROM recipient_group ORDER BY group_key")
                .query((rs, row) -> map(rs))
                .list();
    }

    public Optional<RecipientGroupResponse> findByKey(String key) {
        return jdbc.sql("SELECT * FROM recipient_group WHERE group_key=:key")
                .param("key", key)
                .query((rs, row) -> map(rs))
                .optional();
    }

    public boolean exists(String key) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM recipient_group WHERE group_key=:key)")
                .param("key", key)
                .query(Boolean.class)
                .single();
    }

    public List<Recipient> members(String key) {
        return jdbc.sql("SELECT email, display_name FROM recipient_group_member WHERE group_key=:key ORDER BY email")
                .param("key", key)
                .query((rs, row) -> new Recipient(rs.getString("email"), rs.getString("display_name")))
                .list();
    }

    private RecipientGroupResponse map(ResultSet rs) throws SQLException {
        String key = rs.getString("group_key");
        return new RecipientGroupResponse(key, rs.getString("description"), members(key),
                rs.getString("updated_by"), rs.getTimestamp("updated_at").toInstant());
    }
}
