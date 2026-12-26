CREATE SCHEMA IF NOT EXISTS flowable;

CREATE TABLE workflow_definition (
    id UUID PRIMARY KEY,
    workflow_key VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    workflow_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    latest_draft_version INTEGER,
    latest_published_version INTEGER,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    lock_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_workflow_definition_type CHECK (workflow_type IN ('MAIN', 'REUSABLE')),
    CONSTRAINT ck_workflow_definition_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED'))
);

CREATE TABLE workflow_version (
    id UUID PRIMARY KEY,
    workflow_definition_id UUID NOT NULL REFERENCES workflow_definition(id),
    version_number INTEGER NOT NULL,
    bpmn_xml TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by VARCHAR(120) NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    published_by VARCHAR(120),
    flowable_deployment_id VARCHAR(128),
    flowable_process_definition_id VARCHAR(128),
    lock_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_workflow_version UNIQUE (workflow_definition_id, version_number),
    CONSTRAINT ck_workflow_version_status CHECK (status IN ('DRAFT', 'PUBLISHED'))
);

CREATE TABLE workflow_dependency (
    id UUID PRIMARY KEY,
    parent_workflow_definition_id UUID NOT NULL REFERENCES workflow_definition(id),
    parent_workflow_version INTEGER NOT NULL,
    call_activity_element_id VARCHAR(128) NOT NULL,
    child_workflow_definition_id UUID NOT NULL REFERENCES workflow_definition(id),
    child_workflow_version INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_workflow_dependency UNIQUE (
        parent_workflow_definition_id,
        parent_workflow_version,
        call_activity_element_id
    )
);

CREATE INDEX ix_workflow_version_definition ON workflow_version(workflow_definition_id);
CREATE INDEX ix_workflow_dependency_parent ON workflow_dependency(parent_workflow_definition_id);
CREATE INDEX ix_workflow_dependency_child ON workflow_dependency(child_workflow_definition_id);
