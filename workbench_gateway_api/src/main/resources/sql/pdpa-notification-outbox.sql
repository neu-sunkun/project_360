-- Apply to the PDPA database before deploying the producer. Gold remains read-only.
CREATE TABLE IF NOT EXISTS cars.pdpa_notification_outbox (
  id uuid PRIMARY KEY,
  payload jsonb NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  attempts integer NOT NULL DEFAULT 0,
  next_attempt_at timestamptz NOT NULL DEFAULT now(),
  lease_token uuid,
  lease_until timestamptz,
  delivered_at timestamptz
);
CREATE INDEX IF NOT EXISTS pdpa_notification_outbox_pending
  ON cars.pdpa_notification_outbox (next_attempt_at, created_at)
  WHERE delivered_at IS NULL;
