-- workflow.task.v1 requests written by EXTERNAL_TASK steps, in the same transaction as the step, and published to the
-- workflow.tasks exchange by ExternalTaskDispatcher. Kept apart from notification_outbox, whose outcome reconciler and
-- incident queries treat every row as an email. id is the request's requestId.
CREATE TABLE external_task_outbox (
    id                  UUID PRIMARY KEY,
    topic               VARCHAR(200) NOT NULL,
    execution_id        VARCHAR(64) NOT NULL,
    process_instance_id VARCHAR(64) NOT NULL,
    payload             TEXT NOT NULL,
    status              VARCHAR(20) NOT NULL,
    publish_attempts    INTEGER NOT NULL DEFAULT 0,
    available_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    locked_until        TIMESTAMP WITH TIME ZONE,
    last_error          VARCHAR(2000),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at        TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_external_task_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX ix_external_task_outbox_dispatch ON external_task_outbox(status, available_at, created_at);
CREATE INDEX ix_external_task_outbox_process ON external_task_outbox(process_instance_id);
