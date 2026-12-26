-- Additive, payload-free recovery metadata. Existing cases/definitions/history are unchanged.
CREATE TABLE case_live_revision (
    case_id BIGINT PRIMARY KEY REFERENCES business_case(id),
    revision BIGINT NOT NULL CHECK (revision > 0),
    notified_revision BIGINT NOT NULL DEFAULT 0,
    CHECK (notified_revision >= 0 AND notified_revision <= revision)
);
CREATE TABLE case_live_work (
    event_id UUID PRIMARY KEY,
    case_id BIGINT NOT NULL REFERENCES business_case(id),
    created_at TIMESTAMPTZ NOT NULL,
    available_at TIMESTAMPTZ NOT NULL,
    processed_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0,
    lease_token UUID,
    locked_until TIMESTAMPTZ
);
CREATE INDEX ix_case_live_work_pending ON case_live_work(available_at, created_at)
    WHERE processed_at IS NULL;
CREATE INDEX ix_case_live_work_completed ON case_live_work(processed_at)
    WHERE processed_at IS NOT NULL;
