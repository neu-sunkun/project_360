-- PIF pins version 1. A version collision fails the migration rather than substituting other content.
INSERT INTO notification_template
    (template_key, version, description, subject_template, text_template, created_by, created_at)
VALUES
    ('pif.eam-approval-request', 1, 'Request approval of a PIF order from the EAM or client',
     'Approval requested for PIF order {{orderReference}}',
     $$PIF order {{orderReference}} is awaiting approval. This request is addressed to the {{approver}}.

Either the EAM or the client can approve the order. Once either party approves, no further action is needed.$$,
     'migration:V10', CURRENT_TIMESTAMP);
