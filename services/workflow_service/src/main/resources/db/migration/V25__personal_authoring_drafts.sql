-- Additive authoring storage. Existing version rows, published content and review work are retained.
CREATE TABLE authoring_draft (
    id UUID PRIMARY KEY,
    definition_type VARCHAR(20) NOT NULL CHECK (definition_type IN ('WORKFLOW','DECISION')),
    definition_id UUID NOT NULL,
    owner_actor VARCHAR(120) NOT NULL,
    base_version INTEGER NOT NULL,
    source_version_id UUID NOT NULL,
    source_lock_version BIGINT NOT NULL,
    content TEXT NOT NULL,
    revision BIGINT NOT NULL,
    state VARCHAR(20) NOT NULL CHECK (state IN ('DRAFT','SUBMITTED','PUBLISHED','DISCARDED')),
    needs_review BOOLEAN NOT NULL DEFAULT FALSE,
    acknowledgements TEXT NOT NULL,
    required_updates TEXT NOT NULL,
    note VARCHAR(500) NOT NULL,
    published_version INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_authoring_definition ON authoring_draft(definition_type,definition_id,updated_at,id);
CREATE TABLE authoring_revision (
    draft_id UUID NOT NULL REFERENCES authoring_draft(id),
    revision BIGINT NOT NULL,
    content TEXT NOT NULL,
    content_sha256 VARCHAR(64) NOT NULL,
    base_version INTEGER NOT NULL,
    state VARCHAR(20) NOT NULL,
    acknowledgements TEXT NOT NULL,
    required_updates TEXT NOT NULL,
    note VARCHAR(500) NOT NULL,
    action VARCHAR(40) NOT NULL,
    actor VARCHAR(120) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY(draft_id,revision)
);
CREATE TABLE authoring_contributor (
    draft_id UUID NOT NULL REFERENCES authoring_draft(id),
    actor VARCHAR(120) NOT NULL,
    PRIMARY KEY(draft_id,actor)
);
CREATE TABLE authoring_system_revision (
    id UUID PRIMARY KEY,
    definition_type VARCHAR(20) NOT NULL,
    definition_id UUID NOT NULL,
    version_id UUID NOT NULL,
    lock_version BIGINT NOT NULL,
    content TEXT NOT NULL,
    content_sha256 VARCHAR(64) NOT NULL,
    actor VARCHAR(120) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE(definition_type,version_id,lock_version)
);
-- Preserve existing unpublished content; historical overwritten XML cannot be reconstructed.
INSERT INTO authoring_system_revision
SELECT id,'WORKFLOW',workflow_definition_id,id,lock_version,bpmn_xml,'',created_by,created_at
FROM workflow_version WHERE status='DRAFT';
INSERT INTO authoring_system_revision
SELECT id,'DECISION',decision_definition_id,id,lock_version,dmn_xml,'',created_by,created_at
FROM decision_version WHERE status='DRAFT';
ALTER TABLE workflow_review_alert ADD COLUMN personal_signal BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE authoring_publication_receipt (
    definition_id UUID NOT NULL,
    dependency_kind VARCHAR(30) NOT NULL,
    dependency_id UUID NOT NULL,
    published_version INTEGER NOT NULL,
    PRIMARY KEY(definition_id,dependency_kind,dependency_id,published_version)
);
