-- In each deployed environment, run SET search_path = notification_inbox before applying this file.
-- Separate additive deployment gate. Never run from HTTP/SSE handlers.
CREATE TABLE IF NOT EXISTS workbench_inbox_outbox (
  id varchar(64) PRIMARY KEY,
  request_hash varchar(64) NOT NULL,
  payload jsonb,
  created_at timestamptz NOT NULL DEFAULT now(),
  published_at timestamptz,
  attempts integer NOT NULL DEFAULT 0,
  next_attempt_at timestamptz NOT NULL DEFAULT now(),
  lease_token uuid,
  lease_until timestamptz
);
CREATE INDEX IF NOT EXISTS workbench_inbox_outbox_pending
  ON workbench_inbox_outbox(next_attempt_at, created_at) WHERE published_at IS NULL;
