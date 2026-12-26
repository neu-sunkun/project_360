ALTER TABLE configuration_audit ADD COLUMN request_type_id BIGINT;

UPDATE configuration_audit
SET request_type_id = CASE
    WHEN entity_type = 'REQUEST_TYPE' THEN entity_id
    WHEN entity_type = 'NUMBERING_SCHEME' THEN (details ->> 'requestTypeId')::BIGINT
END;

ALTER TABLE configuration_audit
    ALTER COLUMN request_type_id SET NOT NULL,
    ADD CONSTRAINT fk_configuration_audit_request_type
        FOREIGN KEY (request_type_id) REFERENCES request_type(id);

CREATE INDEX ix_configuration_audit_request_type
    ON configuration_audit(request_type_id, changed_at DESC, id DESC);
