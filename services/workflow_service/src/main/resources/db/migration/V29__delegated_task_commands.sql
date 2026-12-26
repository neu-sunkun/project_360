CREATE TABLE application.delegated_task_command (
    command_id UUID PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    task_definition_key VARCHAR(120) NOT NULL,
    process_instance_id VARCHAR(64) NOT NULL,
    revision BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_delegated_task_command_task ON application.delegated_task_command(task_id);
