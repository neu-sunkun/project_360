ALTER TABLE case_workflow
    DROP CONSTRAINT ck_case_workflow_status;

ALTER TABLE case_workflow
    ADD CONSTRAINT ck_case_workflow_status
        CHECK (workflow_status IN ('PENDING_START', 'RUNNING', 'SUSPENDED', 'COMPLETED', 'FAILED'));
