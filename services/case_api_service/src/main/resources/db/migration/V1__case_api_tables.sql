CREATE TABLE request_type (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    description VARCHAR(1000),
    workflow_definition_key VARCHAR(120) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE numbering_scheme (
    id BIGSERIAL PRIMARY KEY,
    request_type_id BIGINT NOT NULL REFERENCES request_type(id),
    version_number INTEGER NOT NULL,
    prefix VARCHAR(5) NOT NULL,
    sequence_length INTEGER NOT NULL DEFAULT 7,
    reset_frequency VARCHAR(20) NOT NULL DEFAULT 'YEARLY',
    effective_from DATE NOT NULL,
    effective_to DATE,
    previous_version_id BIGINT REFERENCES numbering_scheme(id),
    change_reason VARCHAR(500),
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_numbering_scheme_version UNIQUE (request_type_id, version_number),
    CONSTRAINT ck_numbering_scheme_prefix CHECK (prefix ~ '^[A-Z0-9]{1,5}$'),
    CONSTRAINT ck_numbering_scheme_length CHECK (sequence_length = 7),
    CONSTRAINT ck_numbering_scheme_reset CHECK (reset_frequency = 'YEARLY'),
    CONSTRAINT ck_numbering_scheme_dates CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

CREATE TABLE case_number_counter (
    numbering_scheme_id BIGINT NOT NULL REFERENCES numbering_scheme(id),
    counter_year INTEGER NOT NULL,
    current_value BIGINT NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (numbering_scheme_id, counter_year),
    CONSTRAINT ck_case_number_counter_positive CHECK (current_value > 0 AND current_value <= 9999999)
);

CREATE TABLE business_case (
    id BIGSERIAL PRIMARY KEY,
    case_number VARCHAR(32) NOT NULL UNIQUE,
    request_type_id BIGINT NOT NULL REFERENCES request_type(id),
    numbering_scheme_id BIGINT NOT NULL REFERENCES numbering_scheme(id),
    numbering_scheme_version INTEGER NOT NULL,
    status VARCHAR(30) NOT NULL,
    current_step VARCHAR(160),
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_business_case_status CHECK (status IN ('SUBMITTED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'))
);

CREATE TABLE case_workflow (
    id BIGSERIAL PRIMARY KEY,
    case_id BIGINT NOT NULL UNIQUE REFERENCES business_case(id),
    workflow_definition_key VARCHAR(120) NOT NULL,
    workflow_definition_version INTEGER,
    workflow_instance_id VARCHAR(128),
    workflow_status VARCHAR(30) NOT NULL,
    last_error VARCHAR(2000),
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_case_workflow_status CHECK (workflow_status IN ('PENDING_START', 'RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE TABLE case_status_history (
    id BIGSERIAL PRIMARY KEY,
    case_id BIGINT NOT NULL REFERENCES business_case(id),
    status VARCHAR(30) NOT NULL,
    workflow_status VARCHAR(30) NOT NULL,
    changed_by VARCHAR(120) NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    note VARCHAR(1000)
);

CREATE TABLE configuration_audit (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(40) NOT NULL,
    entity_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    actor VARCHAR(120) NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    details JSONB NOT NULL
);

CREATE INDEX ix_numbering_scheme_effective ON numbering_scheme(request_type_id, effective_from, effective_to);
CREATE INDEX ix_business_case_request_type ON business_case(request_type_id);
CREATE INDEX ix_business_case_created_at ON business_case(created_at DESC);
CREATE INDEX ix_case_status_history_case ON case_status_history(case_id, changed_at);
