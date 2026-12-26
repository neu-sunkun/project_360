-- Original body markup for display only; model requests continue using text_body.
-- Existing runs retain NULL because the original MIME/MSG was not stored.
ALTER TABLE batch_test_email ADD COLUMN html_body TEXT;
