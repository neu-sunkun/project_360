CREATE INDEX ix_authoring_submitted_candidates
    ON authoring_draft(definition_type, definition_id, updated_at DESC, id)
    WHERE state='SUBMITTED';
