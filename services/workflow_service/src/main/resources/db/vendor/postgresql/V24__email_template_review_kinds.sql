-- PostgreSQL owns the production review constraint; H2 authoring tests retain their original checks.
ALTER TABLE workflow_dependency_review DROP CONSTRAINT workflow_dependency_review_dependency_kind_check;
ALTER TABLE workflow_dependency_review ADD CONSTRAINT workflow_dependency_review_dependency_kind_check
    CHECK (dependency_kind IN ('DMN','REUSABLE','EMAIL_TEMPLATE','EMAIL_FINAL','EMAIL_OVERRIDE'));
