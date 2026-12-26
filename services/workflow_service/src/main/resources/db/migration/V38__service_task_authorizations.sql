ALTER TABLE application.case_start_identity ADD COLUMN external_source VARCHAR(100);
ALTER TABLE application.case_start_identity ADD COLUMN external_application VARCHAR(100);
ALTER TABLE application.case_start_identity ADD COLUMN origin_classified BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE application.used_user_proof (
    jti VARCHAR(64) PRIMARY KEY,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX used_user_proof_expiry_idx ON application.used_user_proof (expires_at);

CREATE TABLE application.service_task_authorization (
    command_id UUID PRIMARY KEY,
    caller_service VARCHAR(100) NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    revision BIGINT NOT NULL,
    human_actor VARCHAR(120) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    proof_jti VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
