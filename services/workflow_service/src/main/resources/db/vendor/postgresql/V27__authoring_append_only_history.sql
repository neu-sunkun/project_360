-- Protect only the new authoring evidence. Existing application tables and grants are unchanged.
CREATE FUNCTION application.reject_authoring_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Authoring history is append-only'; END;
$$;
CREATE TRIGGER authoring_revision_append_only BEFORE UPDATE OR DELETE ON application.authoring_revision
FOR EACH ROW EXECUTE FUNCTION application.reject_authoring_history_change();
CREATE TRIGGER authoring_system_revision_append_only BEFORE UPDATE OR DELETE ON application.authoring_system_revision
FOR EACH ROW EXECUTE FUNCTION application.reject_authoring_history_change();
CREATE TRIGGER authoring_contributor_append_only BEFORE UPDATE OR DELETE ON application.authoring_contributor
FOR EACH ROW EXECUTE FUNCTION application.reject_authoring_history_change();
