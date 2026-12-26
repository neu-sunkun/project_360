CREATE TABLE case_workflow_binding (
    case_id BIGINT NOT NULL REFERENCES business_case(id),
    root_process_id VARCHAR(128) NOT NULL UNIQUE,
    PRIMARY KEY (case_id, root_process_id)
);

INSERT INTO case_workflow_binding (case_id, root_process_id)
SELECT DISTINCT case_id, workflow_instance_id FROM case_workflow WHERE workflow_instance_id IS NOT NULL;

ALTER TABLE case_participant_task ADD COLUMN root_process_id VARCHAR(128);

-- V18 recorded no task root; the V33 replay restores only proven current assignments.
UPDATE case_participant SET active=FALSE, updated_at=CURRENT_TIMESTAMP
WHERE active AND role NOT IN ('COMPLETED_BY','CANDIDATE_GROUP');

ALTER TABLE case_participant_task ADD FOREIGN KEY (case_id, root_process_id)
REFERENCES case_workflow_binding(case_id, root_process_id);

CREATE FUNCTION remember_case_workflow_binding() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.workflow_instance_id IS NOT NULL THEN
        INSERT INTO case_workflow_binding(case_id, root_process_id)
        VALUES (NEW.case_id, NEW.workflow_instance_id)
        ON CONFLICT (case_id, root_process_id) DO NOTHING;
    END IF;
    IF TG_OP = 'UPDATE' AND OLD.workflow_instance_id IS NOT DISTINCT FROM NEW.workflow_instance_id THEN
        RETURN NEW;
    END IF;
    UPDATE case_participant p SET active = FALSE, updated_at = CURRENT_TIMESTAMP
    FROM case_participant_task t
    WHERE p.case_id = NEW.case_id AND p.case_id = t.case_id AND p.task_id = t.task_id
      AND (t.root_process_id IS NULL OR t.root_process_id IS DISTINCT FROM
          (SELECT w.workflow_instance_id FROM case_workflow w WHERE w.case_id = NEW.case_id ORDER BY w.id DESC LIMIT 1))
      AND p.active AND p.role NOT IN ('COMPLETED_BY','CANDIDATE_GROUP');
    RETURN NEW;
END;
$$;

CREATE TRIGGER case_workflow_binding_history
AFTER INSERT OR UPDATE OF workflow_instance_id ON case_workflow
FOR EACH ROW EXECUTE FUNCTION remember_case_workflow_binding();
