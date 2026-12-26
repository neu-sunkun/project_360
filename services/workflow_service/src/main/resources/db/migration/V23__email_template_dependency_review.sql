-- Published template metadata only; email content and authoring drafts remain Notification-owned.
CREATE TABLE workflow_email_template_publication (
    dependency_id UUID PRIMARY KEY,
    template_key VARCHAR(100) NOT NULL UNIQUE,
    published_version INTEGER NOT NULL CHECK (published_version>0),
    published_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE workflow_email_template_scan (
    id INTEGER PRIMARY KEY CHECK (id=1),
    after_key VARCHAR(100) NOT NULL DEFAULT '',
    available_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease_token UUID,
    locked_until TIMESTAMP WITH TIME ZONE
);
INSERT INTO workflow_email_template_scan(id) VALUES(1);
