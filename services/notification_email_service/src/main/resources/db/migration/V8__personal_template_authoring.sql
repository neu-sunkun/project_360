-- Additive owner drafts. Published templates and the retained V7 shared drafts are not rewritten.
CREATE TABLE notification_template_authoring_draft (
    id UUID PRIMARY KEY,
    template_key VARCHAR(100) NOT NULL,
    owner_actor VARCHAR(200) NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    base_version INTEGER NOT NULL CHECK (base_version >= 0),
    state VARCHAR(20) NOT NULL CHECK (state IN ('DRAFT','SUBMITTED','PUBLISHED','DISCARDED')),
    content_json TEXT NOT NULL,
    content_sha256 VARCHAR(64) NOT NULL,
    note VARCHAR(500) NOT NULL,
    published_version INTEGER,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX uq_template_authoring_owner_active
    ON notification_template_authoring_draft(template_key,owner_actor) WHERE state IN ('DRAFT','SUBMITTED');
CREATE INDEX ix_template_authoring_candidates ON notification_template_authoring_draft(state,updated_at,id);
CREATE INDEX ix_template_authoring_owner ON notification_template_authoring_draft(owner_actor,updated_at,id);

CREATE TABLE notification_template_authoring_revision (
    draft_id UUID NOT NULL REFERENCES notification_template_authoring_draft(id),
    revision BIGINT NOT NULL,
    base_version INTEGER NOT NULL,
    state VARCHAR(20) NOT NULL,
    content_json TEXT NOT NULL,
    content_sha256 VARCHAR(64) NOT NULL,
    note VARCHAR(500) NOT NULL,
    published_version INTEGER,
    action VARCHAR(40) NOT NULL,
    actor VARCHAR(200) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY(draft_id,revision)
);
CREATE TABLE notification_template_authoring_contributor (
    draft_id UUID NOT NULL REFERENCES notification_template_authoring_draft(id),
    actor VARCHAR(200) NOT NULL,
    PRIMARY KEY(draft_id,actor)
);
CREATE TABLE notification_template_authoring_publication (
    draft_id UUID NOT NULL REFERENCES notification_template_authoring_draft(id),
    submitted_revision BIGINT NOT NULL,
    template_key VARCHAR(100) NOT NULL,
    version INTEGER NOT NULL,
    content_sha256 VARCHAR(64) NOT NULL,
    owner_actor VARCHAR(200) NOT NULL,
    publisher_actor VARCHAR(200) NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY(template_key,version),
    UNIQUE(draft_id,submitted_revision),
    FOREIGN KEY(draft_id,submitted_revision) REFERENCES notification_template_authoring_revision(draft_id,revision),
    FOREIGN KEY(template_key,version) REFERENCES notification_template(template_key,version),
    CHECK (owner_actor <> publisher_actor)
);
CREATE FUNCTION reject_template_authoring_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Template authoring history is append-only'; END;
$$;
CREATE TRIGGER template_authoring_revision_append_only BEFORE UPDATE OR DELETE ON notification_template_authoring_revision
    FOR EACH ROW EXECUTE FUNCTION reject_template_authoring_history_change();
CREATE TRIGGER template_authoring_contributor_append_only BEFORE UPDATE OR DELETE ON notification_template_authoring_contributor
    FOR EACH ROW EXECUTE FUNCTION reject_template_authoring_history_change();
CREATE TRIGGER template_authoring_publication_append_only BEFORE UPDATE OR DELETE ON notification_template_authoring_publication
    FOR EACH ROW EXECUTE FUNCTION reject_template_authoring_history_change();
