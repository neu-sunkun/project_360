-- In each deployed environment, run SET search_path = notification_inbox before applying this file.
-- Existing Workbench inbox tables; apply with the existing database owner before runtime.
CREATE TABLE IF NOT EXISTS workbench_notifications (
  id uuid PRIMARY KEY, recipient_key text NOT NULL, source varchar(64) NOT NULL,
  event_type varchar(64) NOT NULL, event_id varchar(128) NOT NULL,
  title varchar(120) NOT NULL, preview varchar(240) NOT NULL, target_path varchar(512) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(), read_at timestamptz,
  UNIQUE(source,event_type,event_id,recipient_key)
);
CREATE INDEX IF NOT EXISTS workbench_notifications_recipient_recent ON workbench_notifications(recipient_key,created_at DESC,id DESC);
CREATE INDEX IF NOT EXISTS workbench_notifications_unread ON workbench_notifications(recipient_key) WHERE read_at IS NULL;
CREATE TABLE IF NOT EXISTS workbench_case_notification_receipts (
  event_id varchar(128) NOT NULL, recipient_key text NOT NULL,
  received_at timestamptz NOT NULL DEFAULT now(), PRIMARY KEY(event_id,recipient_key)
);
CREATE TABLE IF NOT EXISTS workbench_client_notification_receipts (
  source varchar(64) NOT NULL, event_type varchar(64) NOT NULL, event_id varchar(128) NOT NULL,
  recipient_key text NOT NULL, received_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(source,event_type,event_id,recipient_key)
);
CREATE TABLE IF NOT EXISTS workbench_workflow_watches (
  workflow_id uuid NOT NULL, recipient_key text NOT NULL, created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(workflow_id,recipient_key)
);
CREATE TABLE IF NOT EXISTS workbench_workflow_review_receipts (
  event_id uuid PRIMARY KEY, received_at timestamptz NOT NULL DEFAULT now()
);
