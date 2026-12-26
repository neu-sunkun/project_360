-- Exact review commands are persisted with the saved order decision before delivery to Workflow Service.
CREATE TABLE pif_workflow_decision (
    command_id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES pif_order(id),
    decision VARCHAR(20) NOT NULL CHECK (decision IN ('SUBMIT','RETURN')),
    order_version INTEGER NOT NULL,
    note VARCHAR(2000),
    actor VARCHAR(200) NOT NULL,
    process_instance_id VARCHAR(64) NOT NULL,
    case_id BIGINT NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    case_number VARCHAR(40) NOT NULL,
    revision BIGINT NOT NULL,
    variables JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    delivered_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX ux_pif_workflow_decision_order_version ON pif_workflow_decision(order_id, decision, order_version);
CREATE INDEX ix_pif_workflow_decision_retry ON pif_workflow_decision(delivered_at, created_at);
