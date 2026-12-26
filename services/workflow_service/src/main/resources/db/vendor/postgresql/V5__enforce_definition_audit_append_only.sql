CREATE OR REPLACE FUNCTION application.reject_definition_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'definition_audit is append-only';
END;
$$;

CREATE TRIGGER definition_audit_append_only
BEFORE UPDATE OR DELETE ON application.definition_audit
FOR EACH ROW EXECUTE FUNCTION application.reject_definition_audit_mutation();
