-- Drafts are separate from immutable published versions. Existing rows and pins stay unchanged.
-- A revision is never reused after publishing/removing a draft, so old editors cannot target its successor.
CREATE SEQUENCE notification_template_draft_revision_seq;
CREATE TABLE notification_template_draft (
    template_key VARCHAR(100) PRIMARY KEY,
    base_version INTEGER CHECK (base_version > 0),
    description VARCHAR(500),
    subject_template VARCHAR(1000) NOT NULL,
    text_template TEXT NOT NULL CHECK (length(text_template) <= 100000),
    html_template TEXT CHECK (length(html_template) <= 200000),
    lock_version BIGINT NOT NULL DEFAULT nextval('notification_template_draft_revision_seq') CHECK (lock_version > 0),
    created_by VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(200) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);
