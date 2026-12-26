package com.uobkh.pif.archive;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class EmailArchiveRepository {
    private final JdbcClient jdbc;

    public EmailArchiveRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    public record Target(String bucket, String key, String sha256, long bytes) { }
    public record Claim(long id, UUID token, byte[] raw, Target target) { }

    /** Commit the lease before S3 I/O. Expired claims can be taken over by any replica. */
    @Transactional
    public Optional<Claim> claim(Instant now, Instant until) {
        return jdbc.sql("""
                WITH due AS (
                    SELECT id FROM inbound_email
                     WHERE raw_mime IS NOT NULL
                       AND ((archive_status = 'PENDING' AND (archive_retry_at IS NULL OR archive_retry_at <= :now))
                         OR (archive_status = 'RUNNING' AND archive_locked_until < :now))
                     ORDER BY id FOR UPDATE SKIP LOCKED LIMIT 1
                )
                UPDATE inbound_email e SET archive_status = 'RUNNING', archive_claim_token = gen_random_uuid(),
                       archive_locked_until = :until, archive_attempts = e.archive_attempts + 1
                  FROM due WHERE e.id = due.id
                RETURNING e.id, e.archive_claim_token, e.raw_mime, e.archive_bucket, e.archive_key,
                          e.archive_sha256, e.archive_bytes
                """)
                .param("now", Timestamp.from(now)).param("until", Timestamp.from(until))
                .query((rs, row) -> new Claim(rs.getLong("id"), rs.getObject("archive_claim_token", UUID.class),
                        rs.getBytes("raw_mime"), rs.getString("archive_bucket") == null ? null :
                        new Target(rs.getString("archive_bucket"), rs.getString("archive_key"),
                                rs.getString("archive_sha256"), rs.getLong("archive_bytes"))))
                .optional();
    }

    /** Pin the destination before upload so a retry never silently changes bucket/prefix. */
    public boolean pin(Claim claim, Target target) {
        return jdbc.sql("""
                UPDATE inbound_email SET archive_bucket = :bucket, archive_key = :key,
                       archive_sha256 = :sha, archive_bytes = :bytes
                 WHERE id = :id AND archive_status = 'RUNNING' AND archive_claim_token = :token
                   AND (archive_bucket IS NULL OR
                       (archive_bucket = :bucket AND archive_key = :key AND archive_sha256 = :sha AND archive_bytes = :bytes))
                """)
                .param("bucket", target.bucket()).param("key", target.key()).param("sha", target.sha256())
                .param("bytes", target.bytes()).param("id", claim.id()).param("token", claim.token()).update() == 1;
    }

    /** MIME can only be released after verification; a stale worker cannot complete another worker's claim. */
    public boolean complete(Claim claim, Target target, String versionId, boolean retain, Instant now) {
        return jdbc.sql("""
                UPDATE inbound_email SET archive_status = 'ARCHIVED', archived_at = :now,
                       archive_version_id = :version, archive_claim_token = NULL, archive_locked_until = NULL,
                       archive_retry_at = NULL, archive_error_code = NULL,
                       raw_mime = CASE WHEN :retain THEN raw_mime ELSE NULL END
                 WHERE id = :id AND archive_status = 'RUNNING' AND archive_claim_token = :token
                   AND archive_bucket = :bucket AND archive_key = :key AND archive_sha256 = :sha AND archive_bytes = :bytes
                """)
                .param("now", Timestamp.from(now)).param("version", versionId).param("retain", retain)
                .param("id", claim.id()).param("token", claim.token()).param("bucket", target.bucket())
                .param("key", target.key()).param("sha", target.sha256()).param("bytes", target.bytes()).update() == 1;
    }

    public void retry(Claim claim, Instant when, String code) {
        jdbc.sql("""
                UPDATE inbound_email SET archive_status = 'PENDING', archive_retry_at = :when,
                       archive_claim_token = NULL, archive_locked_until = NULL, archive_error_code = :code
                 WHERE id = :id AND archive_status = 'RUNNING' AND archive_claim_token = :token
                """).param("when", Timestamp.from(when)).param("code", code)
                .param("id", claim.id()).param("token", claim.token()).update();
    }
}
