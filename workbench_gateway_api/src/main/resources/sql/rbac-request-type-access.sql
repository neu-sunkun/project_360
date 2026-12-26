-- Owner-run migration. Application startup/request handling never performs DDL.
BEGIN;
SET LOCAL lock_timeout = '10s';
ALTER TABLE rbac.sync_state ADD COLUMN IF NOT EXISTS request_type_access_rules jsonb NOT NULL DEFAULT '{}'
  CHECK (jsonb_typeof(request_type_access_rules) = 'object');
COMMENT ON COLUMN rbac.sync_state.request_type_access_rules IS 'Local Workbench request type grants by role. Entra sync must not update this column.';
GRANT UPDATE(request_type_access_rules) ON rbac.sync_state TO workbench_rbac_manager;
-- Existing sync_state audit and cache notification triggers cover this column.
COMMIT;
