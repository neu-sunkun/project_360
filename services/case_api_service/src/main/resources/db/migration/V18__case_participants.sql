CREATE TABLE case_participant_task (
    case_id BIGINT NOT NULL REFERENCES business_case(id),
    task_id VARCHAR(64) NOT NULL,
    event_sequence BIGINT NOT NULL CHECK (event_sequence >= 0),
    PRIMARY KEY (case_id, task_id)
);

CREATE TABLE case_participant (
    case_id BIGINT NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    principal_type VARCHAR(5) NOT NULL,
    principal_id VARCHAR(100) NOT NULL,
    role VARCHAR(16) NOT NULL,
    active BOOLEAN NOT NULL,
    display_name VARCHAR(255),
    email VARCHAR(320),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (case_id, task_id, principal_type, principal_id, role),
    FOREIGN KEY (case_id, task_id) REFERENCES case_participant_task(case_id, task_id),
    CHECK ((principal_type = 'GROUP' AND role = 'CANDIDATE_GROUP') OR
           (principal_type = 'USER' AND role IN ('ASSIGNEE', 'CANDIDATE', 'DELEGATOR', 'DELEGATE', 'COMPLETED_BY'))),
    CHECK (role <> 'COMPLETED_BY' OR active)
);

CREATE INDEX ix_case_participant_principal
    ON case_participant(principal_type, principal_id, active, case_id);
