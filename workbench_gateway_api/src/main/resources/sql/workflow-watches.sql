-- Gated deployment step on the notifications store; never run from an HTTP request.
CREATE TABLE IF NOT EXISTS workbench_workflow_watches (
  workflow_id UUID NOT NULL,
  recipient_key TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY(workflow_id, recipient_key)
);
CREATE TABLE IF NOT EXISTS workbench_workflow_review_receipts (
  event_id UUID PRIMARY KEY,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS workbench_workflow_submission_receipts (
  event_id UUID PRIMARY KEY,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
