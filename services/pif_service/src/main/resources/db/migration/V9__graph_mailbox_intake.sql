-- Microsoft Graph mailbox intake. A webhook notification or the delta poll records each new Graph message id as an
-- event (first insert wins); a worker claims it, fetches the message and checks the sender. An accepted email then
-- waits on inbound_email for Bedrock extraction, and the order and its case follow.
CREATE TABLE mailbox_event (
    id               UUID          PRIMARY KEY,
    graph_message_id VARCHAR(500)  NOT NULL,
    source           VARCHAR(10)   NOT NULL
        CONSTRAINT ck_mailbox_event_source CHECK (source IN ('WEBHOOK', 'DELTA')),
    status           VARCHAR(10)   NOT NULL
        CONSTRAINT ck_mailbox_event_status CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'GONE', 'FAILED')),
    attempts         INTEGER       NOT NULL DEFAULT 0,
    claim_token      UUID,
    locked_until     TIMESTAMPTZ,
    error            VARCHAR(500),
    inbound_email_id BIGINT        REFERENCES inbound_email (id),
    created_at       TIMESTAMPTZ   NOT NULL,
    completed_at     TIMESTAMPTZ,
    CONSTRAINT uq_mailbox_event_message UNIQUE (graph_message_id)
);

CREATE INDEX ix_mailbox_event_due ON mailbox_event (created_at) WHERE status IN ('PENDING', 'RUNNING');

-- One row per watched mailbox: the delta cursor and the Graph change-notification subscription. The two leases let
-- one replica at a time poll or renew; a replica that dies holds its lease only until it runs out.
CREATE TABLE mailbox_state (
    mailbox                   VARCHAR(320)  PRIMARY KEY,
    delta_link                TEXT,
    delta_at                  TIMESTAMPTZ,
    delta_locked_until        TIMESTAMPTZ,
    subscription_id           VARCHAR(100),
    subscription_expires_at   TIMESTAMPTZ,
    subscription_locked_until TIMESTAMPTZ,
    updated_at                TIMESTAMPTZ   NOT NULL
);

-- Graph intake's extraction stage. NULL extraction_status: an email from the Mailpit path, extracted on receipt.
ALTER TABLE inbound_email
    ADD COLUMN graph_message_id        VARCHAR(500),
    ADD COLUMN sender_dealer_codes     JSONB,
    ADD COLUMN extraction_status       VARCHAR(10)
        CONSTRAINT ck_inbound_email_extraction CHECK (extraction_status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED')),
    ADD COLUMN extraction_attempts     INTEGER       NOT NULL DEFAULT 0,
    ADD COLUMN extraction_claim_token  UUID,
    ADD COLUMN extraction_locked_until TIMESTAMPTZ,
    ADD COLUMN extraction_model        VARCHAR(500),
    ADD COLUMN extraction_reasoning    JSONB,
    ADD COLUMN extraction_clients      JSONB,
    ADD COLUMN extraction_warnings     JSONB,
    ADD COLUMN extraction_raw          TEXT,
    ADD COLUMN extraction_request      JSONB,
    ADD COLUMN extraction_error_code   VARCHAR(100),
    ADD COLUMN extraction_error        VARCHAR(2000),
    ADD COLUMN input_tokens            INTEGER,
    ADD COLUMN output_tokens           INTEGER,
    ADD COLUMN cache_read_tokens       INTEGER,
    ADD COLUMN cache_write_tokens      INTEGER,
    ADD COLUMN extracted_at            TIMESTAMPTZ,
    ADD COLUMN order_id                UUID;

CREATE INDEX ix_inbound_email_extraction_due ON inbound_email (created_at)
    WHERE extraction_status IN ('PENDING', 'RUNNING');
