-- Run against Workflow Service's PostgreSQL database after V35 and Case API V20.
\if :{?case_id}
\else
\set case_id 0
\endif
BEGIN;
CREATE TEMP TABLE participant_case_binding (
    case_id BIGINT NOT NULL,
    root_process_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (case_id,root_process_id)
) ON COMMIT DROP;
\copy participant_case_binding FROM 'case-participant-bindings.csv' WITH (FORMAT csv)

CREATE TEMP TABLE participant_history ON COMMIT DROP AS
WITH RECURSIVE case_processes(root_id,process_id,case_id) AS (
    SELECT h.proc_inst_id_,h.proc_inst_id_,b.case_id
    FROM flowable.act_hi_procinst h
    JOIN participant_case_binding b ON b.root_process_id=h.proc_inst_id_ AND b.case_id::text=h.reference_id_
    WHERE h.super_process_instance_id_ IS NULL AND h.reference_type_='CASE' AND (:case_id=0 OR b.case_id=:case_id)
    UNION ALL
    SELECT p.root_id,child.proc_inst_id_,p.case_id
    FROM case_processes p
    JOIN flowable.act_hi_procinst child ON child.super_process_instance_id_=p.process_id
)
SELECT p.case_id,p.root_id,t.id_ AS task_id,
       (t.end_time_ IS NOT NULL AND t.delete_reason_ IS NULL AND t.state_='completed') AS completed,
       CASE WHEN t.completed_by_ ~ '^entra-[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}-[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$'
            AND NOT EXISTS (SELECT 1 FROM application.delegated_task_command d WHERE d.task_id=t.id_
                            AND d.verified_completer IS DISTINCT FROM t.completed_by_)
            THEN t.completed_by_ END AS verified_completer
FROM case_processes p
JOIN flowable.act_hi_taskinst t ON t.proc_inst_id_=p.process_id;

CREATE TEMP TABLE participant_purged ON COMMIT DROP AS
SELECT i.case_id,i.root_process_id AS root_id,i.task_id
FROM application.case_participant_intent i
JOIN participant_case_binding b ON b.case_id=i.case_id AND b.root_process_id=i.root_process_id
WHERE (:case_id=0 OR i.case_id=:case_id)
  AND NOT EXISTS (SELECT 1 FROM participant_history h WHERE h.task_id=i.task_id);

-- Both sets must have their legacy Case API watermarks reset before replay.
\if :{?manifest}
\copy (SELECT case_id, root_id, task_id FROM participant_history UNION SELECT case_id, root_id, task_id FROM participant_purged) TO 'case-participant-rebuild.csv' WITH (FORMAT csv)
ROLLBACK;
\quit
\endif

SELECT COUNT(*) AS unconfirmed_case_roots_skipped
FROM flowable.act_hi_procinst h
WHERE h.super_process_instance_id_ IS NULL AND h.reference_type_='CASE'
  AND NOT EXISTS (SELECT 1 FROM participant_case_binding b
      WHERE b.root_process_id=h.proc_inst_id_ AND b.case_id::text=h.reference_id_);

SELECT case_id, COUNT(*) AS legacy_completions_omitted
FROM participant_history
WHERE completed AND verified_completer IS NULL
GROUP BY case_id ORDER BY case_id;

INSERT INTO application.case_participant_intent AS intent
    (id,task_id,case_id,root_process_id,generation,completed_actor,backfill,available_at,created_at)
SELECT md5('case-participant-backfill/v1/' || h.case_id || '/' || h.task_id)::uuid,
       h.task_id,h.case_id,h.root_id,1,CASE WHEN h.completed THEN h.verified_completer END,TRUE,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP
FROM participant_history h
WHERE :{?rebuild} OR :case_id<>0
   OR NOT EXISTS (SELECT 1 FROM application.case_participant_intent i WHERE i.task_id=h.task_id)
ON CONFLICT (task_id) DO UPDATE SET
    generation=intent.generation+1,completed_actor=COALESCE(intent.completed_actor,EXCLUDED.completed_actor),
    backfill=intent.backfill OR intent.status NOT IN ('PENDING','PROCESSING'),
    status='PENDING',attempts=0,available_at=CURRENT_TIMESTAMP,lease=NULL,locked_until=NULL,last_error=NULL
WHERE (:{?rebuild} OR :case_id<>0) AND intent.case_id=EXCLUDED.case_id AND intent.root_process_id=EXCLUDED.root_process_id;

-- Include known tasks whose engine history has since been purged.
UPDATE application.case_participant_intent i
SET generation=i.generation+1,backfill=i.backfill OR i.status NOT IN ('PENDING','PROCESSING'),
    status='PENDING',attempts=0,available_at=CURRENT_TIMESTAMP,lease=NULL,locked_until=NULL,last_error=NULL
FROM participant_purged p
WHERE (:{?rebuild} OR :case_id<>0) AND p.task_id=i.task_id AND p.case_id=i.case_id AND p.root_id=i.root_process_id;
COMMIT;
