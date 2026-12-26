ALTER TABLE business_case DROP CONSTRAINT ck_business_case_status;
ALTER TABLE business_case ADD CONSTRAINT ck_business_case_status CHECK (status IN (
    'SUBMITTED', 'PENDING_APPROVAL', 'APPROVED', 'PENDING_CLIENT_RESPONSE',
    'PROCESSING', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'CANCELLED'
));

ALTER TABLE case_workflow DROP CONSTRAINT case_workflow_case_id_key;
CREATE INDEX ix_case_workflow_case ON case_workflow(case_id, id DESC);
