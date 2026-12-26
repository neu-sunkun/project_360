ALTER TABLE application.delegation_rule ADD COLUMN department_override_actor VARCHAR(120);

CREATE TABLE application.workflow_change_outbox (
    id UUID PRIMARY KEY,
    event_type VARCHAR(80) NOT NULL,
    process_id VARCHAR(100),
    actor_id VARCHAR(120),
    resource_id VARCHAR(120),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    lease_token UUID,
    locked_until TIMESTAMP WITH TIME ZONE,
    delivered BOOLEAN NOT NULL DEFAULT FALSE,
    attempts INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX workflow_change_due_idx ON application.workflow_change_outbox(delivered,available_at,created_at);
