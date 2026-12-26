-- What Amazon SES reported after it accepted an email: its configuration set publishes events to SNS, SNS delivers
-- them to an SQS queue, and SesEventPoller records them here. status stays SENT (SES took the email); outcome is
-- what happened next for the primary recipient, and only ever moves up DELAYED < DELIVERED < BOUNCED / REJECTED <
-- COMPLAINED, so a late or repeated event never undoes a later one.
ALTER TABLE notification_delivery
    ADD COLUMN outcome        VARCHAR(12)
        CONSTRAINT ck_notification_delivery_outcome
            CHECK (outcome IN ('DELAYED', 'DELIVERED', 'BOUNCED', 'REJECTED', 'COMPLAINED')),
    ADD COLUMN outcome_detail VARCHAR(1000),
    ADD COLUMN outcome_at     TIMESTAMPTZ;

-- SES events name the message by the ID SendEmail returned.
CREATE INDEX ix_delivery_provider_message ON notification_delivery (provider_message_id)
    WHERE provider_message_id IS NOT NULL;

-- Every SES event, per recipient (the primary address or a CC/BCC copy), append-only. event_key is the same in every
-- copy SQS or SNS delivers of one event, so a duplicate inserts nothing and changes nothing.
CREATE TABLE notification_delivery_event (
    id                  BIGSERIAL PRIMARY KEY,
    event_key           VARCHAR(700)  NOT NULL,
    delivery_ref        BIGINT        NOT NULL REFERENCES notification_delivery (id),
    provider_message_id VARCHAR(300)  NOT NULL,
    event_type          VARCHAR(16)   NOT NULL
        CONSTRAINT ck_notification_delivery_event_type
            CHECK (event_type IN ('DELIVERY', 'BOUNCE', 'COMPLAINT', 'DELIVERY_DELAY', 'REJECT')),
    recipient           VARCHAR(320),
    detail              VARCHAR(1000),
    occurred_at         TIMESTAMPTZ   NOT NULL,
    received_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_notification_delivery_event_key UNIQUE (event_key)
);

CREATE INDEX ix_delivery_event_delivery ON notification_delivery_event (delivery_ref, occurred_at);
