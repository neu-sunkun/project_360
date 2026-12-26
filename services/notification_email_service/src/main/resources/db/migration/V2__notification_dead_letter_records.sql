CREATE TABLE notification_dead_letter (
    id UUID PRIMARY KEY,
    fingerprint CHAR(64) NOT NULL UNIQUE,
    notification_id VARCHAR(100),
    message_id VARCHAR(255),
    original_user VARCHAR(255),
    source VARCHAR(100),
    case_id VARCHAR(200),
    case_number VARCHAR(200),
    process_instance_id VARCHAR(200),
    template_key VARCHAR(100),
    template_version INTEGER,
    body BYTEA NOT NULL,
    content_type VARCHAR(200),
    status VARCHAR(30) NOT NULL CHECK (status IN ('AWAITING_RETRY','RETRY_QUEUED','ACCEPTED')),
    reason VARCHAR(1000) NOT NULL,
    capture_count INTEGER NOT NULL DEFAULT 1,
    replay_count INTEGER NOT NULL DEFAULT 0,
    first_seen_at TIMESTAMPTZ NOT NULL,
    last_seen_at TIMESTAMPTZ NOT NULL,
    queued_at TIMESTAMPTZ,
    accepted_at TIMESTAMPTZ
);
CREATE INDEX ix_dead_letter_page ON notification_dead_letter(last_seen_at DESC, id DESC);
CREATE INDEX ix_dead_letter_notification ON notification_dead_letter(notification_id);

-- A rejection is diagnostic context only. A DLQ record exists only after actual broker capture.
CREATE TABLE notification_dead_letter_rejection (
    fingerprint CHAR(64) PRIMARY KEY,
    reason VARCHAR(1000) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE notification_dead_letter_event (
    id BIGSERIAL PRIMARY KEY,
    dead_letter_id UUID NOT NULL REFERENCES notification_dead_letter(id),
    source_key VARCHAR(150) NOT NULL UNIQUE,
    action VARCHAR(30) NOT NULL CHECK (action IN ('CAPTURED','RETRY_REQUESTED','ACCEPTED')),
    actor VARCHAR(200) NOT NULL,
    summary VARCHAR(1000) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_dead_letter_history ON notification_dead_letter_event(dead_letter_id, occurred_at DESC, id DESC);
CREATE FUNCTION reject_dead_letter_event_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Dead-letter event history is append-only'; END;
$$;
CREATE TRIGGER dead_letter_event_immutable BEFORE UPDATE OR DELETE ON notification_dead_letter_event
FOR EACH ROW EXECUTE FUNCTION reject_dead_letter_event_mutation();
