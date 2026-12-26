-- Extend allowed append-only event kinds without changing existing records or migrations.
ALTER TABLE notification_dead_letter_event
    DROP CONSTRAINT notification_dead_letter_event_action_check;
ALTER TABLE notification_dead_letter_event
    ADD CONSTRAINT notification_dead_letter_event_action_check
    CHECK (action IN ('CAPTURED','RETRY_REQUESTED','ACCEPTED','DELIVERY_RETRY_REQUESTED'));
