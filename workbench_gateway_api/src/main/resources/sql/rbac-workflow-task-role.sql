-- Owner-run migration for entra_access. Existing roles start unticked.
BEGIN;
SET LOCAL lock_timeout = '10s';
ALTER TABLE rbac.roles ADD COLUMN IF NOT EXISTS workflow_task_role boolean NOT NULL DEFAULT false;
DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_catalog.pg_constraint
    WHERE conrelid = 'rbac.roles'::regclass
      AND conname = 'roles_workflow_task_role_check'
  ) THEN
    ALTER TABLE rbac.roles ADD CONSTRAINT roles_workflow_task_role_check
      CHECK (NOT (workflow_task_role AND code IN ('admin','superadmin')));
  END IF;
END;
$$;
COMMIT;
