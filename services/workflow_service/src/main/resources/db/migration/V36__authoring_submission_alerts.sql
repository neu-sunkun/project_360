CREATE TABLE authoring_submission_alert (
    id UUID PRIMARY KEY,
    draft_id UUID NOT NULL,
    revision BIGINT NOT NULL CHECK (revision >= 1),
    payload TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    lease_token UUID,
    locked_until TIMESTAMP WITH TIME ZONE,
    delivered BOOLEAN NOT NULL DEFAULT FALSE,
    failed BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (draft_id, revision),
    FOREIGN KEY (draft_id, revision) REFERENCES authoring_revision(draft_id, revision)
);
CREATE INDEX ix_authoring_submission_pending ON authoring_submission_alert(delivered, failed, available_at);
