CREATE TABLE decision_definition (
    id UUID PRIMARY KEY,
    decision_key VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    status VARCHAR(20) NOT NULL,
    latest_draft_version INTEGER,
    latest_published_version INTEGER,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    lock_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_decision_definition_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED'))
);

CREATE TABLE decision_version (
    id UUID PRIMARY KEY,
    decision_definition_id UUID NOT NULL REFERENCES decision_definition(id),
    version_number INTEGER NOT NULL,
    dmn_xml TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by VARCHAR(120) NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    published_by VARCHAR(120),
    flowable_deployment_id VARCHAR(128),
    flowable_decision_id VARCHAR(128),
    flowable_decision_key VARCHAR(160),
    lock_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_decision_version UNIQUE (decision_definition_id, version_number),
    CONSTRAINT ck_decision_version_status CHECK (status IN ('DRAFT', 'PUBLISHED'))
);

CREATE INDEX ix_decision_version_definition ON decision_version(decision_definition_id);
CREATE UNIQUE INDEX uq_decision_version_flowable_id ON decision_version(flowable_decision_id);
