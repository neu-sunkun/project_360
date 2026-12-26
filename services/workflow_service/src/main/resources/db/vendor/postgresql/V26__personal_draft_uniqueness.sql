-- Applies only to the new personal-draft table. Existing single system-draft indexes remain.
CREATE UNIQUE INDEX uq_authoring_owner_active ON application.authoring_draft(definition_type,definition_id,owner_actor)
WHERE state IN ('DRAFT','SUBMITTED');
