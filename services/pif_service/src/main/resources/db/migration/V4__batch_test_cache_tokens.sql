-- Bedrock prompt caching: input_tokens is now the uncached part of the input only, so the tokens a call read are
-- input_tokens + cache_read_tokens + cache_write_tokens. NULL on rows completed before caching.
ALTER TABLE batch_test_email
    ADD COLUMN cache_read_tokens  INTEGER,
    ADD COLUMN cache_write_tokens INTEGER;
