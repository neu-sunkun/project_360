-- Raw MIME is a durable staging copy until a worker verifies the S3 object. Existing rows are backfilled when
-- archiving is enabled. Metadata and extraction/review data stay in PostgreSQL.
ALTER TABLE inbound_email
    ADD COLUMN archive_status VARCHAR(10) NOT NULL DEFAULT 'PENDING'
        CHECK (archive_status IN ('PENDING', 'RUNNING', 'ARCHIVED')),
    ADD COLUMN archive_bucket VARCHAR(63),
    ADD COLUMN archive_key TEXT,
    ADD COLUMN archive_sha256 VARCHAR(64),
    ADD COLUMN archive_bytes BIGINT CHECK (archive_bytes >= 0),
    ADD COLUMN archive_version_id TEXT,
    ADD COLUMN archive_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN archive_claim_token UUID,
    ADD COLUMN archive_locked_until TIMESTAMPTZ,
    ADD COLUMN archive_retry_at TIMESTAMPTZ,
    ADD COLUMN archive_error_code VARCHAR(80),
    ADD COLUMN archived_at TIMESTAMPTZ,
    ALTER COLUMN raw_mime DROP NOT NULL;

ALTER TABLE inbound_email ADD CONSTRAINT ck_email_archive_complete CHECK (
    archive_status <> 'ARCHIVED' OR
    (archive_bucket IS NOT NULL AND archive_key IS NOT NULL AND archive_sha256 IS NOT NULL
     AND archive_bytes IS NOT NULL AND archived_at IS NOT NULL)
);
ALTER TABLE inbound_email ADD CONSTRAINT ck_email_raw_or_archive CHECK (
    raw_mime IS NOT NULL OR archive_status = 'ARCHIVED'
);
CREATE INDEX ix_inbound_email_archive_due ON inbound_email (id)
    WHERE archive_status IN ('PENDING', 'RUNNING');
