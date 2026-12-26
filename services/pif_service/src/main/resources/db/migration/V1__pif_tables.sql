-- Every email read from the order mailbox, accepted or set aside. The raw MIME is kept for audit.
CREATE TABLE inbound_email (
    id               BIGSERIAL PRIMARY KEY,
    message_id       VARCHAR(998)  NOT NULL,
    mailbox_ref      VARCHAR(200)  NOT NULL,
    from_address     VARCHAR(320)  NOT NULL,
    subject          VARCHAR(998),
    received_at      TIMESTAMPTZ   NOT NULL,
    raw_mime         BYTEA         NOT NULL,
    text_body        TEXT          NOT NULL,
    outcome          VARCHAR(20)   NOT NULL
        CONSTRAINT ck_inbound_email_outcome CHECK (outcome IN ('ACCEPTED', 'REJECTED')),
    rejection_code   VARCHAR(50),
    rejection_reason VARCHAR(500),
    created_at       TIMESTAMPTZ   NOT NULL,
    -- Replicas may read the same message; the first insert wins.
    CONSTRAINT uq_inbound_email_message_id UNIQUE (message_id)
);

CREATE INDEX ix_inbound_email_rejected ON inbound_email (created_at DESC) WHERE outcome = 'REJECTED';

CREATE TABLE pif_order (
    id                  UUID          PRIMARY KEY,
    inbound_email_id    BIGINT        NOT NULL REFERENCES inbound_email (id),
    tr_code             VARCHAR(20)   NOT NULL,
    tr_name             VARCHAR(200)  NOT NULL,
    tr_email            VARCHAR(320)  NOT NULL,
    status              VARCHAR(30)   NOT NULL
        CONSTRAINT ck_pif_order_status CHECK (status IN
            ('RECEIVED', 'AWAITING_VERIFICATION', 'SUBMITTED', 'SENT', 'RETURNED')),
    -- Incremented on every change; edits must name the version they were made on.
    version             INTEGER       NOT NULL CHECK (version > 0),
    -- {fieldKey: {value, source}} where source is PASTED_QUOTE, FREE_TEXT or EDITED.
    fields              JSONB         NOT NULL,
    -- [{ticker, name, spot, source}]: the underlyings and their initial spot reference prices.
    underlyings         JSONB         NOT NULL,
    -- [{accountNumber, name, email, trCode, registered, currency, amount}]: name, email and ownership come from
    -- the client register, never the email; currency and amount are the amount placed for that client.
    clients             JSONB         NOT NULL,
    -- Internal fee, upfront and reoffer remarks: Products Desk email only, never a client's.
    fee_remarks         VARCHAR(2000),
    -- {templateKey: version} accepted at Submit; the send uses exactly these versions.
    template_versions   JSONB,
    case_id             BIGINT,
    case_number         VARCHAR(40),
    process_instance_id VARCHAR(64),
    case_error          VARCHAR(2000),
    submitted_version   INTEGER,
    submitted_by        VARCHAR(200),
    submitted_at        TIMESTAMPTZ,
    return_note         VARCHAR(2000),
    sent_at             TIMESTAMPTZ,
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_pif_order_inbound_email UNIQUE (inbound_email_id)
);

CREATE INDEX ix_pif_order_queue ON pif_order (created_at DESC);
CREATE INDEX ix_pif_order_process ON pif_order (process_instance_id);

-- Append-only history of each order: received, extracted, edited, submitted, returned, sent.
CREATE TABLE order_audit_event (
    id          BIGSERIAL    PRIMARY KEY,
    order_id    UUID         NOT NULL REFERENCES pif_order (id),
    event_type  VARCHAR(40)  NOT NULL,
    actor       VARCHAR(200) NOT NULL,
    occurred_at TIMESTAMPTZ  NOT NULL,
    details     JSONB        NOT NULL
);

CREATE INDEX ix_order_audit_event_order ON order_audit_event (order_id, id);

-- Workflow task requests already handled, so a redelivered request gets the same result again. Keyed by the
-- request id: the task id is the waiting Flowable execution, which repeats when a process loops back to a step.
CREATE TABLE handled_task (
    request_id VARCHAR(100) PRIMARY KEY,
    task_id    VARCHAR(64)  NOT NULL,
    topic      VARCHAR(100) NOT NULL,
    order_id   UUID,
    result     JSONB        NOT NULL,
    handled_at TIMESTAMPTZ  NOT NULL
);

-- Transactional outbox: notification commands and task results, published after commit with broker confirms.
CREATE TABLE message_outbox (
    id           UUID          PRIMARY KEY,
    exchange     VARCHAR(200)  NOT NULL,
    routing_key  VARCHAR(200)  NOT NULL,
    message_type VARCHAR(100)  NOT NULL,
    message_id   VARCHAR(200)  NOT NULL,
    payload      TEXT          NOT NULL,
    status       VARCHAR(20)   NOT NULL
        CONSTRAINT ck_message_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED')),
    attempts     INTEGER       NOT NULL DEFAULT 0,
    available_at TIMESTAMPTZ   NOT NULL,
    locked_until TIMESTAMPTZ,
    last_error   VARCHAR(2000),
    created_at   TIMESTAMPTZ   NOT NULL,
    published_at TIMESTAMPTZ
);

CREATE INDEX ix_message_outbox_dispatch ON message_outbox (status, available_at, created_at);
