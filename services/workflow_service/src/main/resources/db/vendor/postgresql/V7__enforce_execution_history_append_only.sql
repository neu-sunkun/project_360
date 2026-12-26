CREATE OR REPLACE FUNCTION application.reject_execution_history_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END;
$$;

CREATE TRIGGER execution_audit_event_append_only
BEFORE UPDATE OR DELETE ON application.execution_audit_event
FOR EACH ROW EXECUTE FUNCTION application.reject_execution_history_mutation();

CREATE TRIGGER execution_incident_event_append_only
BEFORE UPDATE OR DELETE ON application.execution_incident_event
FOR EACH ROW EXECUTE FUNCTION application.reject_execution_history_mutation();
