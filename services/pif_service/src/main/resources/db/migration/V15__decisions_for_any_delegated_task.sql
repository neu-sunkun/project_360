-- Decisions are delivered to whichever delegated task the workflow is waiting at: verifyOrder (SUBMIT/RETURN),
-- correctOrder (CORRECT, the first saved edit of a returned order) and the PIF ops timeout tasks (OPS_*).
ALTER TABLE pif_workflow_decision ADD COLUMN task_key VARCHAR(120);
UPDATE pif_workflow_decision SET task_key = 'verifyOrder' WHERE task_key IS NULL;
ALTER TABLE pif_workflow_decision ALTER COLUMN task_key SET NOT NULL;

ALTER TABLE pif_workflow_decision DROP CONSTRAINT pif_workflow_decision_decision_check;
ALTER TABLE pif_workflow_decision ADD CONSTRAINT pif_workflow_decision_decision_check
    CHECK (decision IN ('SUBMIT', 'RETURN', 'CORRECT', 'OPS_RETRY', 'OPS_MARK_HANDLED', 'OPS_CANCEL'));

-- One decision per task occurrence. An order version can now have several decisions of the same kind, e.g. a send that
-- times out, is retried and times out again.
DROP INDEX ux_pif_workflow_decision_order_version;
CREATE UNIQUE INDEX ux_pif_workflow_decision_task ON pif_workflow_decision(task_id);
