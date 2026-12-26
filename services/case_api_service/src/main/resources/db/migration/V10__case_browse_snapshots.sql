-- Private, short-lived list projections. Case payloads and task authority are not copied.
CREATE TABLE case_browse_snapshot (
    id UUID PRIMARY KEY,
    actor VARCHAR(120) NOT NULL,
    session_id UUID NOT NULL,
    query_key TEXT NOT NULL,
    revision VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    session_checked_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_case_browse_snapshot_expiry ON case_browse_snapshot(expires_at);
CREATE INDEX ix_case_browse_snapshot_actor ON case_browse_snapshot(actor,created_at);
CREATE TABLE case_browse_snapshot_row (
    snapshot_id UUID NOT NULL REFERENCES case_browse_snapshot(id) ON DELETE CASCADE,
    position BIGINT NOT NULL,
    case_id BIGINT NOT NULL,
    projection JSONB NOT NULL,
    PRIMARY KEY(snapshot_id,position)
);
