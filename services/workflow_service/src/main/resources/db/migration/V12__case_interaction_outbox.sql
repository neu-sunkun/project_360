CREATE TABLE case_interaction_outbox (
    id UUID PRIMARY KEY,
    sequence_no BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    locked_until TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(100),
    CONSTRAINT ck_case_interaction_status CHECK (status IN ('PENDING','PROCESSING','DELIVERED','SKIPPED'))
);
CREATE INDEX ix_case_interaction_pending ON case_interaction_outbox(status, available_at, sequence_no);
CREATE INDEX ix_case_interaction_task ON case_interaction_outbox(task_id, sequence_no);
