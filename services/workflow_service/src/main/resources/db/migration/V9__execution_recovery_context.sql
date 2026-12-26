ALTER TABLE execution_incident ADD COLUMN start_origin VARCHAR(20);
ALTER TABLE execution_incident ADD COLUMN start_origin_reference VARCHAR(255);
ALTER TABLE execution_incident ADD COLUMN recovery_process_instance_id VARCHAR(128);
CREATE INDEX ix_execution_incident_failed_start ON execution_incident(category, status, last_occurred_at DESC, id DESC);
CREATE TABLE execution_recovery_case_lock (case_reference VARCHAR(255) PRIMARY KEY);
