-- Keep the broker timestamp distinct from local capture/ingestion timestamps.
-- Existing records remain NULL: V2 did not retain x-death headers.
ALTER TABLE notification_dead_letter ADD COLUMN broker_dead_lettered_at TIMESTAMPTZ;
ALTER TABLE notification_dead_letter_event ADD COLUMN broker_dead_lettered_at TIMESTAMPTZ;
