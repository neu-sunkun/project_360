CREATE TABLE case_participant_outbox (
    id UUID PRIMARY KEY,
    sequence_no BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE NOT NULL,
    case_id BIGINT NOT NULL CHECK (case_id > 0),
    root_process_id VARCHAR(64) NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    completed_actor VARCHAR(80),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PROCESSING','DELIVERED','SKIPPED')),
    attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    locked_until TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(100)
);

CREATE INDEX ix_case_participant_outbox_pending ON case_participant_outbox(status, available_at, sequence_no);
CREATE INDEX ix_case_participant_outbox_task ON case_participant_outbox(task_id, case_id);
