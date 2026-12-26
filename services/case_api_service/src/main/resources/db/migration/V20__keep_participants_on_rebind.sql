CREATE OR REPLACE FUNCTION remember_case_workflow_binding() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.workflow_instance_id IS NOT NULL THEN
        INSERT INTO case_workflow_binding(case_id, root_process_id)
        VALUES (NEW.case_id, NEW.workflow_instance_id)
        ON CONFLICT (case_id, root_process_id) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$;
