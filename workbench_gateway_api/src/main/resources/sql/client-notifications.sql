-- Additive deployment gate on the inbox database; receipts survive Clear all.
CREATE TABLE IF NOT EXISTS workbench_client_notification_receipts (
  source varchar(64) NOT NULL,
  event_type varchar(64) NOT NULL,
  event_id varchar(128) NOT NULL,
  recipient_key text NOT NULL,
  received_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (source, event_type, event_id, recipient_key)
);
