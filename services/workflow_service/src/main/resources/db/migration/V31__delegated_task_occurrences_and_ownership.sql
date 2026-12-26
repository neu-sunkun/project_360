CREATE TABLE application.delegated_task_occurrence (
    occurrence_revision BIGSERIAL PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    process_instance_id VARCHAR(64) NOT NULL,
    task_definition_key VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_delegated_task_occurrence UNIQUE (task_id, created_at)
);
ALTER TABLE application.delegated_task_command
    ADD COLUMN caller_service VARCHAR(120);
ALTER TABLE application.delegated_task_command
    ADD COLUMN case_reference VARCHAR(255);
ALTER TABLE application.delegated_task_command
    ADD COLUMN case_number VARCHAR(255);
UPDATE application.delegated_task_command SET caller_service='migration-unknown', case_reference='migration-unknown'
    WHERE caller_service IS NULL;
ALTER TABLE application.delegated_task_command
    ALTER COLUMN caller_service SET NOT NULL;
ALTER TABLE application.delegated_task_command
    ALTER COLUMN case_reference SET NOT NULL;
CREATE INDEX ix_delegated_task_command_caller ON application.delegated_task_command(caller_service, command_id);
