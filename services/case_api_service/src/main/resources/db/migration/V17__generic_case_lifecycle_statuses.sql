ALTER TABLE business_case DROP CONSTRAINT ck_business_case_status;
ALTER TABLE business_case ADD CONSTRAINT ck_business_case_status CHECK (status ~ '^[A-Z][A-Z0-9_]{1,29}$');
