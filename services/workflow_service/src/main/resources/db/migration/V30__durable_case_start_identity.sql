-- One durable start command per native Case API reference.  The row is locked while Flowable starts,
-- so retries and concurrent replicas cannot both pass a history lookup and create two processes.
CREATE TABLE application.case_start_identity (
    origin_reference VARCHAR(255) PRIMARY KEY,
    workflow_key VARCHAR(120) NOT NULL,
    workflow_version INTEGER NOT NULL,
    business_key VARCHAR(255) NOT NULL,
    request_hash VARCHAR(256) NOT NULL,
    process_instance_id VARCHAR(64),
    status VARCHAR(20) NOT NULL CHECK (status IN ('STARTING','COMPLETED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
-- Both PostgreSQL and H2 allow multiple NULLs in a unique index, so no partial-index syntax is needed.
CREATE UNIQUE INDEX ux_case_start_identity_process ON application.case_start_identity(process_instance_id);
