-- Owner-run migration. Application startup/request handling never performs DDL.
-- Keep the seven-table model: module policy is local tenant policy, not directory data.
BEGIN;
SET LOCAL lock_timeout = '10s';
ALTER TABLE rbac.sync_state ADD COLUMN IF NOT EXISTS module_access_rules jsonb NOT NULL DEFAULT '{}'
  CHECK (jsonb_typeof(module_access_rules) = 'object');
COMMENT ON COLUMN rbac.sync_state.module_access_rules IS 'Local Workbench module-role overrides. modules.json supplies defaults; Entra sync must not update this column.';
GRANT UPDATE(module_access_rules) ON rbac.sync_state TO workbench_rbac_manager;
-- Existing sync_state audit and cache notification triggers cover this column.
COMMIT;
