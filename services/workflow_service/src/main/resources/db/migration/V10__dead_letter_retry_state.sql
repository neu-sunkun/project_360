ALTER TABLE execution_incident DROP CONSTRAINT ck_execution_incident_status;
ALTER TABLE execution_incident ADD CONSTRAINT ck_execution_incident_status
    CHECK (status IN ('OPEN', 'RESOLVED', 'DEAD_LETTERED', 'RETRY_QUEUED'));
ALTER TABLE execution_incident_event DROP CONSTRAINT ck_execution_incident_event_action;
ALTER TABLE execution_incident_event ADD CONSTRAINT ck_execution_incident_event_action
    CHECK (action IN ('OPENED', 'RECURRED', 'RESOLVED', 'DEAD_LETTERED', 'RETRY_REQUESTED'));
