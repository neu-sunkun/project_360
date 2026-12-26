CREATE TABLE workflow_review_state (
    workflow_definition_id UUID PRIMARY KEY REFERENCES workflow_definition(id) ON DELETE CASCADE,
    draft_version INTEGER NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    author_editing BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE workflow_dependency_review (
    workflow_definition_id UUID NOT NULL REFERENCES workflow_definition(id) ON DELETE CASCADE,
    draft_version INTEGER NOT NULL,
    element_id VARCHAR(128) NOT NULL,
    dependency_kind VARCHAR(20) NOT NULL CHECK (dependency_kind IN ('DMN','REUSABLE')),
    dependency_id UUID NOT NULL,
    dependency_name VARCHAR(200) NOT NULL,
    previous_version INTEGER NOT NULL,
    target_version INTEGER NOT NULL,
    pending BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (workflow_definition_id, draft_version, element_id, dependency_kind, dependency_id)
);
CREATE INDEX ix_dependency_review_pending ON workflow_dependency_review(workflow_definition_id, draft_version, pending);
-- Publication commands capture durable work in their own successful transaction.
CREATE TABLE workflow_dependency_publication (
    id UUID PRIMARY KEY,
    dependency_kind VARCHAR(20) NOT NULL,
    dependency_id UUID NOT NULL,
    published_version INTEGER NOT NULL,
    cursor_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    lease_token UUID,
    locked_until TIMESTAMP WITH TIME ZONE,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE(dependency_kind, dependency_id, published_version)
);
CREATE INDEX ix_dependency_publication_pending ON workflow_dependency_publication(completed, available_at);
CREATE TABLE workflow_review_alert (
    id UUID PRIMARY KEY,
    workflow_definition_id UUID NOT NULL,
    workflow_name VARCHAR(200) NOT NULL,
    draft_version INTEGER NOT NULL,
    review_revision BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    lease_token UUID,
    locked_until TIMESTAMP WITH TIME ZONE,
    delivered BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE(workflow_definition_id, draft_version, review_revision)
);
CREATE INDEX ix_workflow_review_alert_pending ON workflow_review_alert(delivered, available_at);
