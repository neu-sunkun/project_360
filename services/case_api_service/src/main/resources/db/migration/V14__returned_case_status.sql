-- RETURNED: the case ended because the work was sent back to its originator to correct and resubmit (for example a
-- PIF order returned to the TR). Unlike REJECTED, nothing was refused; a resubmission starts a new case.
ALTER TABLE business_case DROP CONSTRAINT ck_business_case_status;
ALTER TABLE business_case ADD CONSTRAINT ck_business_case_status CHECK (status IN (
    'SUBMITTED', 'PENDING_APPROVAL', 'APPROVED', 'PENDING_CLIENT_RESPONSE',
    'PROCESSING', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'CANCELLED', 'RETURNED'
));
