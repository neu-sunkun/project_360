CREATE TABLE notification_template (
    id               BIGSERIAL PRIMARY KEY,
    template_key     VARCHAR(100)  NOT NULL,
    version          INTEGER       NOT NULL CHECK (version > 0),
    -- Only EMAIL has a sender today: widen this check together with adding a sender for a new channel.
    channel          VARCHAR(10)   NOT NULL DEFAULT 'EMAIL'
        CONSTRAINT ck_notification_template_channel CHECK (channel IN ('EMAIL')),
    description      VARCHAR(500),
    subject_template VARCHAR(1000) NOT NULL,
    text_template    TEXT          NOT NULL,
    html_template    TEXT,
    created_by       VARCHAR(200)  NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_notification_template_version UNIQUE (template_key, version)
);

CREATE TABLE recipient_group (
    group_key   VARCHAR(100) PRIMARY KEY,
    description VARCHAR(500),
    created_by  VARCHAR(200) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_by  VARCHAR(200) NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE recipient_group_member (
    group_key    VARCHAR(100) NOT NULL REFERENCES recipient_group (group_key) ON DELETE CASCADE,
    email        VARCHAR(320) NOT NULL,
    display_name VARCHAR(200),
    PRIMARY KEY (group_key, email)
);

CREATE TABLE notification (
    id               BIGSERIAL PRIMARY KEY,
    notification_id  VARCHAR(100) NOT NULL,
    request_hash     CHAR(64)     NOT NULL,
    intake_channel   VARCHAR(10)  NOT NULL CHECK (intake_channel IN ('HTTP', 'AMQP')),
    source           VARCHAR(100) NOT NULL,
    template_key     VARCHAR(100) NOT NULL,
    template_version INTEGER      NOT NULL,
    correlation      JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_by       VARCHAR(200) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_notification_notification_id UNIQUE (notification_id)
);

-- One row per recipient: the unit of delivery, retry and audit.
CREATE TABLE notification_delivery (
    id                  BIGSERIAL PRIMARY KEY,
    notification_ref    BIGINT        NOT NULL REFERENCES notification (id),
    -- Copied from the template at intake. address is channel-neutral: an email address for EMAIL.
    channel             VARCHAR(10)   NOT NULL
        CONSTRAINT ck_notification_delivery_channel CHECK (channel IN ('EMAIL')),
    address             VARCHAR(320)  NOT NULL,
    recipient_name      VARCHAR(200),
    recipient_source    VARCHAR(120)  NOT NULL,
    subject             VARCHAR(1000) NOT NULL,
    text_body           TEXT          NOT NULL,
    html_body           TEXT,
    status              VARCHAR(12)   NOT NULL
        CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'FAILED', 'SUPPRESSED')),
    attempts            INTEGER       NOT NULL DEFAULT 0,
    next_attempt_at     TIMESTAMPTZ,
    lease_until         TIMESTAMPTZ,
    last_error          VARCHAR(1000),
    provider_message_id VARCHAR(300),
    sent_at             TIMESTAMPTZ,
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_notification_delivery_recipient UNIQUE (notification_ref, address)
);

-- CC and BCC copies of one delivery. The delivery's status tracks its primary recipient. A copy is PENDING until the
-- SMTP server accepts (SENT) or refuses (REJECTED) it; SUPPRESSED copies are never sent. A retry sends only the
-- copies still PENDING, so nobody receives the email twice.
CREATE TABLE notification_delivery_copy (
    delivery_ref BIGINT       NOT NULL REFERENCES notification_delivery (id) ON DELETE CASCADE,
    kind         VARCHAR(3)   NOT NULL CHECK (kind IN ('CC', 'BCC')),
    address      VARCHAR(320) NOT NULL,
    name         VARCHAR(200),
    status       VARCHAR(10)  NOT NULL CHECK (status IN ('PENDING', 'SENT', 'SUPPRESSED', 'REJECTED')),
    PRIMARY KEY (delivery_ref, address)
);

CREATE INDEX ix_delivery_due ON notification_delivery (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX ix_delivery_lease ON notification_delivery (lease_until) WHERE status = 'SENDING';
CREATE INDEX ix_delivery_status ON notification_delivery (status, id);

CREATE TABLE configuration_audit (
    id          BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(40)  NOT NULL,
    entity_key  VARCHAR(100) NOT NULL,
    action      VARCHAR(40)  NOT NULL,
    actor       VARCHAR(200) NOT NULL,
    details     JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at  TIMESTAMPTZ  NOT NULL
);
