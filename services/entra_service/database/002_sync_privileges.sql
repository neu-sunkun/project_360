-- IAM uses a pre-provisioned NOLOGIN sync role. Only legacy local logins need CONNECT.
-- No credentials are stored in this script. The API manager's grants are unchanged.
BEGIN;
DO $$ BEGIN
  IF (SELECT rolcanlogin FROM pg_roles WHERE rolname = 'workbench_entra_sync') THEN
    GRANT CONNECT,TEMPORARY ON DATABASE entra_access TO workbench_entra_sync;
  END IF;
END $$;
GRANT USAGE ON SCHEMA rbac TO workbench_entra_sync;
GRANT SELECT ON rbac.users,rbac.groups,rbac.memberships,rbac.roles,rbac.sync_state TO workbench_entra_sync;
GRANT INSERT(tenant_id,entra_object_id,display_name,user_principal_name,mail,account_enabled,last_synced_at) ON rbac.users TO workbench_entra_sync;
GRANT UPDATE(display_name,user_principal_name,mail,account_enabled,directory_deleted_at,last_synced_at) ON rbac.users TO workbench_entra_sync;
GRANT INSERT(tenant_id,source,entra_object_id,display_name,description,security_enabled,mail_enabled,group_types,last_synced_at) ON rbac.groups TO workbench_entra_sync;
GRANT UPDATE(display_name,description,security_enabled,mail_enabled,group_types,directory_deleted_at,last_synced_at,is_active) ON rbac.groups TO workbench_entra_sync;
GRANT INSERT(tenant_id,group_id,user_id,source,last_synced_at),UPDATE(last_synced_at),DELETE ON rbac.memberships TO workbench_entra_sync;
GRANT UPDATE(users_delta_link,groups_delta_link,sync_requested_version,sync_processed_version,next_sync_at,sync_failures,
  graph_subscriptions,last_subscription_error_code,last_run_status,last_run_started_at,last_run_finished_at,last_error_code,
  last_successful_sync_at,directory_version,policy_version) ON rbac.sync_state TO workbench_entra_sync;
GRANT INSERT ON rbac.access_audit_events TO workbench_entra_sync;
-- Use the audit column's actual identity sequence; restored databases can rename it.
DO $$ BEGIN
  EXECUTE format('GRANT USAGE,SELECT ON SEQUENCE %s TO workbench_entra_sync',pg_get_serial_sequence('rbac.access_audit_events','id'));
END $$;
GRANT EXECUTE ON FUNCTION rbac.ensure_default_reviewers(uuid,uuid) TO workbench_entra_sync;
-- PostgreSQL checks trigger-function EXECUTE when the owner creates each trigger,
-- not when a restricted writer fires it. Only the directly called helper needs a grant.
COMMIT;
