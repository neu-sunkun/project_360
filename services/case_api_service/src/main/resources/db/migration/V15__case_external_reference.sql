-- A case opened by another service on behalf of an external item (a PIF order from the mailbox) records that item, so
-- a repeated request returns the same case instead of opening a second one. Both are NULL for cases a user opens;
-- PostgreSQL treats NULLs as distinct, so the unique index only constrains service-opened cases. Additive only.
ALTER TABLE business_case ADD COLUMN external_source VARCHAR(40);
ALTER TABLE business_case ADD COLUMN external_ref VARCHAR(100);
ALTER TABLE business_case ADD CONSTRAINT ck_business_case_external_ref
    CHECK ((external_source IS NULL) = (external_ref IS NULL));
CREATE UNIQUE INDEX ux_business_case_external_ref ON business_case(external_source, external_ref);
