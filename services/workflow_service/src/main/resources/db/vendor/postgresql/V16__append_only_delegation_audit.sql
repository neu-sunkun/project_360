CREATE FUNCTION reject_delegation_audit_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'delegation_audit_event is append-only'; END;
$$;
CREATE TRIGGER delegation_audit_no_update_delete BEFORE UPDATE OR DELETE ON delegation_audit_event
FOR EACH ROW EXECUTE FUNCTION reject_delegation_audit_mutation();
CREATE TRIGGER delegation_audit_no_truncate BEFORE TRUNCATE ON delegation_audit_event
FOR EACH STATEMENT EXECUTE FUNCTION reject_delegation_audit_mutation();
CREATE UNIQUE INDEX ix_delegation_work_one_pending ON delegation_work(task_id) WHERE status IN ('PENDING','PROCESSING');
CREATE UNIQUE INDEX ix_delegation_rule_one_primary ON delegation_rule(period_id,group_id) WHERE retired=FALSE;
