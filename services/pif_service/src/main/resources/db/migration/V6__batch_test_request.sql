-- The Converse request exactly as sent for the email's last attempt (system prompt and contract, cache point, user
-- message, model, inference settings), for the reviewer. NULL on rows run before this column.
ALTER TABLE batch_test_email
    ADD COLUMN request JSONB;
