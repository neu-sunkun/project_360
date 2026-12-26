-- An edited batch test prompt, staged before its upload: the zip is the raw request body, so the prompt cannot ride
-- with it. The run copies the text into batch_test_run.prompt; rows older than a day are pruned on the next save.
CREATE TABLE batch_test_prompt (
    id          UUID          PRIMARY KEY,
    created_by  VARCHAR(200)  NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL,
    prompt      TEXT          NOT NULL
);

CREATE INDEX ix_batch_test_prompt_created ON batch_test_prompt (created_at);
