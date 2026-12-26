-- The Bedrock and batch tests' saved instructions: the prompt and the output contract, saved from the Workbench
-- pages. Append-only history: the newest row per name is current, and no row means the built-in text.
CREATE TABLE bedrock_test_instruction (
    id        UUID          PRIMARY KEY,
    name      VARCHAR(20)   NOT NULL CHECK (name IN ('PROMPT', 'CONTRACT')),
    value     TEXT          NOT NULL,
    saved_by  VARCHAR(200)  NOT NULL,
    saved_at  TIMESTAMPTZ   NOT NULL
);

CREATE INDEX ix_bedrock_test_instruction_latest ON bedrock_test_instruction (name, saved_at DESC);

-- The contract each run used, beside its prompt, and an edited contract staged with an edited prompt. NULL on rows
-- from before: those ran with the built-in contract of the time.
ALTER TABLE batch_test_run ADD COLUMN contract TEXT;
ALTER TABLE batch_test_prompt ADD COLUMN contract TEXT;
