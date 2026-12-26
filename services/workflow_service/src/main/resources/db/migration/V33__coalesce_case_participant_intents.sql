CREATE TABLE case_participant_intent (
    id UUID NOT NULL UNIQUE,
    task_id VARCHAR(64) PRIMARY KEY,
    case_id BIGINT NOT NULL CHECK (case_id > 0),
    root_process_id VARCHAR(64) NOT NULL,
    generation BIGINT NOT NULL,
    completed_actor VARCHAR(80),
    backfill BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PROCESSING','DELIVERED','SKIPPED')),
    attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    lease UUID,
    locked_until TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(100)
);

CREATE INDEX ix_case_participant_intent_pending ON case_participant_intent(backfill,status,available_at,created_at);

INSERT INTO case_participant_intent
    (id,task_id,case_id,root_process_id,generation,completed_actor,backfill,available_at,created_at)
SELECT latest.id,latest.task_id,latest.case_id,latest.root_process_id,summary.generation,summary.completed_actor,
       TRUE,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP
FROM case_participant_outbox latest
JOIN (
    SELECT task_id,MAX(sequence_no) sequence_no,COUNT(*)+1 generation,MAX(completed_actor) completed_actor
    FROM case_participant_outbox GROUP BY task_id
) summary ON summary.sequence_no=latest.sequence_no;
