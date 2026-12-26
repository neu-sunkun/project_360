-- Temporary PIF batch test (package bedrocktest): a .zip of sample order emails, each run through Bedrock with the
-- same prompt and model. Drop these tables with the package when Graph intake replaces it.
CREATE TABLE batch_test_run (
    id           UUID          PRIMARY KEY,
    file_name    VARCHAR(255)  NOT NULL,
    uploaded_by  VARCHAR(200)  NOT NULL,
    uploaded_at  TIMESTAMPTZ   NOT NULL,
    model        VARCHAR(200)  NOT NULL,
    region       VARCHAR(50)   NOT NULL,
    -- The instructions sent with every email of this run, so results stay comparable after the default changes.
    prompt       TEXT          NOT NULL
);

CREATE INDEX ix_batch_test_run_uploaded ON batch_test_run (uploaded_at DESC);

CREATE TABLE batch_test_email (
    id             UUID          PRIMARY KEY,
    run_id         UUID          NOT NULL REFERENCES batch_test_run (id) ON DELETE CASCADE,
    -- Order within the archive, and the entry's path in it.
    position       INTEGER       NOT NULL,
    file_name      VARCHAR(1000) NOT NULL,
    from_address   VARCHAR(1000),
    subject        VARCHAR(1000),
    sent_at        TIMESTAMPTZ,
    -- The text the model receives; attachments are listed by name only and never sent.
    text_body      TEXT,
    attachments    JSONB         NOT NULL DEFAULT '[]',
    status         VARCHAR(20)   NOT NULL
        CONSTRAINT ck_batch_test_email_status CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED', 'SKIPPED')),
    -- Claims so far, and the current claim: a result is only stored by the claim that is still current.
    attempts       INTEGER       NOT NULL DEFAULT 0,
    claim_token    UUID,
    -- A RUNNING row whose lease has passed (its replica stopped) is claimed again.
    locked_until   TIMESTAMPTZ,
    -- [{values: {fieldKey: value|null}, missing: [fieldKey]}], one per client, as the model returned them.
    clients        JSONB,
    warnings       JSONB,
    raw_output     TEXT,
    input_tokens   INTEGER,
    output_tokens  INTEGER,
    elapsed_ms     BIGINT,
    error_code     VARCHAR(100),
    error_message  VARCHAR(2000),
    completed_at   TIMESTAMPTZ,
    CONSTRAINT uq_batch_test_email_position UNIQUE (run_id, position)
);

CREATE INDEX ix_batch_test_email_due ON batch_test_email (status, locked_until) WHERE status IN ('PENDING', 'RUNNING');
