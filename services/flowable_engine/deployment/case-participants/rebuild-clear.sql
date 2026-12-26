-- Run against Case API's PostgreSQL database with the Workflow rebuild inventory.
BEGIN;
CREATE TEMP TABLE participant_rebuild (
    case_id BIGINT NOT NULL,
    root_process_id VARCHAR(128) NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    PRIMARY KEY (case_id, task_id)
) ON COMMIT DROP;
\copy participant_rebuild FROM 'case-participant-rebuild.csv' WITH (FORMAT csv)

-- Match the Case API intake lock order and verify the saved binding.
SELECT count(*) AS cases_locked FROM (
    SELECT c.id FROM case_application.business_case c
    WHERE EXISTS (SELECT 1 FROM participant_rebuild r WHERE r.case_id=c.id)
    ORDER BY c.id FOR UPDATE
) locked;
DELETE FROM participant_rebuild r
WHERE NOT EXISTS (SELECT 1 FROM case_application.case_workflow_binding b
                  WHERE b.case_id=r.case_id AND b.root_process_id=r.root_process_id);

UPDATE case_application.case_participant_task t SET event_sequence=0
FROM participant_rebuild r
WHERE t.case_id=r.case_id AND t.task_id=r.task_id
  AND t.root_process_id IS NULL;
COMMIT;
