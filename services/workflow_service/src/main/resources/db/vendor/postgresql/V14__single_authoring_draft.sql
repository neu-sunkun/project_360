-- Fail safely on legacy duplicates; never delete author content to satisfy the index.
CREATE UNIQUE INDEX uq_workflow_single_draft ON application.workflow_version(workflow_definition_id) WHERE status='DRAFT';
CREATE UNIQUE INDEX uq_decision_single_draft ON application.decision_version(decision_definition_id) WHERE status='DRAFT';
