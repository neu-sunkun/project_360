-- Additive authoring storage. Operational request types, numbering and existing cases stay intact.
CREATE TABLE configuration_authoring_resource (
    resource_key VARCHAR(40) PRIMARY KEY,
    latest_version INTEGER NOT NULL DEFAULT 0 CHECK (latest_version >= 0)
);
CREATE TABLE configuration_authoring_publication (
    resource_key VARCHAR(40) NOT NULL REFERENCES configuration_authoring_resource(resource_key),
    version INTEGER NOT NULL CHECK (version > 0),
    content TEXT NOT NULL,
    content_sha256 VARCHAR(64) NOT NULL,
    actor VARCHAR(120) NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL,
    draft_id UUID,
    revision BIGINT,
    PRIMARY KEY(resource_key,version)
);
CREATE TABLE configuration_authoring_draft (
    id UUID PRIMARY KEY,
    resource_key VARCHAR(40) NOT NULL REFERENCES configuration_authoring_resource(resource_key),
    owner_actor VARCHAR(120) NOT NULL,
    base_version INTEGER NOT NULL CHECK (base_version >= 0),
    content TEXT NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    state VARCHAR(20) NOT NULL CHECK (state IN ('DRAFT','SUBMITTED','PUBLISHED','DISCARDED')),
    note VARCHAR(500) NOT NULL,
    published_version INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE UNIQUE INDEX uq_configuration_authoring_active_owner
    ON configuration_authoring_draft(resource_key,owner_actor) WHERE state IN ('DRAFT','SUBMITTED');
CREATE INDEX ix_configuration_authoring_candidates ON configuration_authoring_draft(state,updated_at,id);
CREATE INDEX ix_configuration_authoring_owner ON configuration_authoring_draft(owner_actor,updated_at DESC,id);
CREATE TABLE configuration_authoring_revision (
    draft_id UUID NOT NULL REFERENCES configuration_authoring_draft(id),
    revision BIGINT NOT NULL,
    base_version INTEGER NOT NULL,
    content TEXT NOT NULL,
    content_sha256 VARCHAR(64) NOT NULL,
    state VARCHAR(20) NOT NULL,
    note VARCHAR(500) NOT NULL,
    action VARCHAR(40) NOT NULL,
    actor VARCHAR(120) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY(draft_id,revision)
);
CREATE TABLE configuration_authoring_contributor (
    draft_id UUID NOT NULL REFERENCES configuration_authoring_draft(id),
    actor VARCHAR(120) NOT NULL,
    PRIMARY KEY(draft_id,actor)
);
ALTER TABLE configuration_authoring_publication
    ADD CONSTRAINT fk_configuration_authoring_publication_revision
    FOREIGN KEY(draft_id,revision) REFERENCES configuration_authoring_revision(draft_id,revision) MATCH FULL;
-- Capture exact current legacy configuration as V1 without rewriting operational rows.
INSERT INTO configuration_authoring_resource(resource_key,latest_version)
SELECT code,1 FROM request_type;
INSERT INTO configuration_authoring_publication(resource_key,version,content,content_sha256,actor,published_at)
SELECT rt.code,1,snapshot.content,encode(sha256(convert_to(snapshot.content,'UTF8')),'hex'),rt.updated_by,rt.updated_at
FROM request_type rt LEFT JOIN LATERAL (
    SELECT id,prefix,effective_from,effective_to FROM numbering_scheme
    WHERE request_type_id=rt.id ORDER BY version_number DESC LIMIT 1
) ns ON TRUE
CROSS JOIN LATERAL (
    SELECT jsonb_build_object('code',rt.code,'name',rt.name,'description',rt.description,
        'workflowDefinitionKey',rt.workflow_definition_key,
        'numberingScheme',CASE WHEN ns.id IS NOT NULL THEN jsonb_build_object('prefix',ns.prefix,
            'effectiveFrom',ns.effective_from,'effectiveTo',ns.effective_to) END)::text AS content
) snapshot;
CREATE FUNCTION case_application.reject_configuration_authoring_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Configuration authoring history is append-only'; END;
$$;
CREATE TRIGGER configuration_authoring_revision_append_only BEFORE UPDATE OR DELETE ON configuration_authoring_revision
FOR EACH ROW EXECUTE FUNCTION case_application.reject_configuration_authoring_history_change();
CREATE TRIGGER configuration_authoring_contributor_append_only BEFORE UPDATE OR DELETE ON configuration_authoring_contributor
FOR EACH ROW EXECUTE FUNCTION case_application.reject_configuration_authoring_history_change();
CREATE TRIGGER configuration_authoring_publication_append_only BEFORE UPDATE OR DELETE ON configuration_authoring_publication
FOR EACH ROW EXECUTE FUNCTION case_application.reject_configuration_authoring_history_change();
