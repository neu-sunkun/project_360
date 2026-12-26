-- Additive only. No historical results are backfilled or case evidence rewritten.
CREATE TABLE case_creator_result_outbox (
    event_id UUID PRIMARY KEY,
    event_order BIGSERIAL NOT NULL UNIQUE,
    case_id BIGINT NOT NULL REFERENCES business_case(id),
    case_number VARCHAR(32) NOT NULL,
    creator_id VARCHAR(120) NOT NULL,
    status VARCHAR(30) NOT NULL CHECK (status IN ('APPROVED','REJECTED','COMPLETED','CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL,
    available_at TIMESTAMPTZ NOT NULL,
    delivered_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0,
    lease_token UUID,
    locked_until TIMESTAMPTZ,
    last_error VARCHAR(64)
);
CREATE INDEX ix_case_creator_result_pending ON case_creator_result_outbox(available_at,created_at)
    WHERE delivered_at IS NULL;
CREATE INDEX ix_case_creator_result_case_pending ON case_creator_result_outbox(case_id,event_order)
    WHERE delivered_at IS NULL;
