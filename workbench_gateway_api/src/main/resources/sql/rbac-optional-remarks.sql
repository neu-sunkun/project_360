-- Operator migration for entra_access (also exercised on disposable test databases).
-- Existing comments and audit records are retained; no runtime DDL is performed.
BEGIN;
SET LOCAL lock_timeout = '10s';
ALTER TABLE rbac.role_assignments DROP CONSTRAINT IF EXISTS role_assignments_reason_check;
ALTER TABLE rbac.role_assignments ALTER COLUMN reason SET DEFAULT '';
ALTER TABLE rbac.users DROP CONSTRAINT IF EXISTS users_check;
COMMENT ON COLUMN rbac.role_assignments.reason IS 'Optional additional remarks for the assignment. Empty when none supplied.';
COMMENT ON COLUMN rbac.users.suspension_reason IS 'Optional additional remarks for the last local suspension or restoration.';
COMMENT ON COLUMN rbac.access_audit_events.change_reason IS 'Optional additional remarks supplied with the audited change.';
COMMIT;
