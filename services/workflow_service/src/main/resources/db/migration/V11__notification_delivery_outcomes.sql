ALTER TABLE notification_outbox ADD COLUMN delivery_status VARCHAR(30);
ALTER TABLE notification_outbox ADD COLUMN delivery_checked_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE notification_outbox ADD COLUMN delivery_incident_id UUID;
ALTER TABLE notification_outbox ADD COLUMN delivery_recovery_action VARCHAR(40);
CREATE INDEX ix_notification_delivery_watch ON notification_outbox(status, delivery_status, delivery_checked_at);
