-- Status-only intake diagnostics replace application-managed RabbitMQ DLQ capture.
-- V1-V4 and their historical records remain intact for rollback and audit.
CREATE TABLE notification_intake_outcome (
    notification_id VARCHAR(100) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    source VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('REJECTED', 'ACCEPTED')),
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (notification_id, request_hash)
);
