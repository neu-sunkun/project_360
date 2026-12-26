package com.uobkh.pif.extraction;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;

/** The saved prompt and contract (table bedrock_test_instruction): append-only, the newest row per name is current. */
@Repository
public class InstructionsRepository implements Instructions.Store {
    private final JdbcClient jdbc;

    public InstructionsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Instructions.Saved> latest(Instructions.Kind kind) {
        return jdbc.sql("""
                SELECT id, value, saved_by, saved_at FROM bedrock_test_instruction
                 WHERE name = :name
                 ORDER BY saved_at DESC, id
                 LIMIT 1
                """)
                .param("name", kind.name())
                .query((rs, row) -> new Instructions.Saved(rs.getObject("id", UUID.class), rs.getString("value"),
                        rs.getString("saved_by"), rs.getTimestamp("saved_at").toInstant()))
                .optional();
    }

    /**
     * Appends a version, unless another save landed since the one the editor started from (basedOn, null for the
     * built-in text): then empty, and nothing is written. The advisory lock serialises saves of the same name across
     * replicas, so the check and the insert cannot interleave.
     */
    @Override
    @Transactional
    public Optional<Instructions.Saved> save(Instructions.Kind kind, UUID basedOn, Instructions.Saved version) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:key))").param("key", "bedrock_test_instruction:" + kind.name())
                .query((rs, row) -> 1).single();
        UUID current = latest(kind).map(Instructions.Saved::id).orElse(null);
        if (!java.util.Objects.equals(current, basedOn)) return Optional.empty();
        jdbc.sql("""
                INSERT INTO bedrock_test_instruction(id, name, value, saved_by, saved_at)
                VALUES (:id, :name, :value, :savedBy, :savedAt)
                """)
                .param("id", version.id()).param("name", kind.name()).param("value", version.value())
                .param("savedBy", version.savedBy()).param("savedAt", Timestamp.from(version.savedAt()))
                .update();
        return Optional.of(version);
    }
}
