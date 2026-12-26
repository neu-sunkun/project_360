ALTER TABLE business_case
    ADD COLUMN external_application VARCHAR(40),
    ADD CONSTRAINT business_case_external_application_check
        CHECK (external_application IS NULL OR external_source IS NOT NULL);
