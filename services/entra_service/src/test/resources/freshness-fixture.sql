-- Owner-run migration. Existing/future tenants enforce freshness by default;
-- local testing can explicitly disable enforcement without changing sync history.
BEGIN;
SET LOCAL lock_timeout = '10s';
ALTER TABLE rbac.sync_state ADD COLUMN IF NOT EXISTS enforce_directory_freshness boolean NOT NULL DEFAULT true;
COMMENT ON COLUMN rbac.sync_state.enforce_directory_freshness IS 'Operator policy: false permits local testing with old directory data. Freshness tracking and all other RBAC checks remain active.';
CREATE OR REPLACE FUNCTION rbac.resolve_user_access(p_tenant_id uuid, p_entra_object_id uuid)
RETURNS TABLE(access_enabled boolean, role_ids uuid[], role_codes text[])
LANGUAGE sql STABLE SET search_path TO 'pg_catalog', 'rbac'
AS $$
  WITH eligible_user AS (
    SELECT u.tenant_id, u.id
    FROM rbac.users u JOIN rbac.sync_state s ON s.tenant_id=u.tenant_id
    WHERE u.tenant_id=p_tenant_id AND u.entra_object_id=p_entra_object_id
      AND s.is_active AND u.account_enabled IS TRUE AND NOT u.is_suspended
      AND u.directory_deleted_at IS NULL
      AND (NOT s.enforce_directory_freshness OR (
        s.last_successful_sync_at <= statement_timestamp()
        AND s.last_successful_sync_at >= statement_timestamp()-s.max_directory_age
      ))
  ), group_grants AS (
    SELECT a.role_id
    FROM eligible_user u
    JOIN rbac.memberships m ON m.tenant_id=u.tenant_id AND m.user_id=u.id
    JOIN rbac.groups g ON g.tenant_id=m.tenant_id AND g.id=m.group_id
    JOIN rbac.role_assignments a ON a.tenant_id=g.tenant_id AND a.group_id=g.id
    WHERE g.is_active AND g.directory_deleted_at IS NULL AND a.effect='GRANT'
      AND a.valid_from <= statement_timestamp()
      AND (a.expires_at IS NULL OR a.expires_at > statement_timestamp())
  ), user_overrides AS (
    SELECT a.role_id, a.effect FROM eligible_user u
    JOIN rbac.role_assignments a ON a.tenant_id=u.tenant_id AND a.user_id=u.id
    WHERE a.valid_from <= statement_timestamp()
      AND (a.expires_at IS NULL OR a.expires_at > statement_timestamp())
  ), granted_roles AS (
    SELECT role_id FROM group_grants
    UNION SELECT role_id FROM user_overrides WHERE effect='GRANT'
  ), final_roles AS (
    SELECT r.id,r.code FROM granted_roles g
    JOIN rbac.roles r ON r.tenant_id=p_tenant_id AND r.id=g.role_id AND r.is_active
    WHERE NOT EXISTS (SELECT 1 FROM user_overrides d WHERE d.role_id=r.id AND d.effect='DENY')
  )
  SELECT EXISTS (SELECT 1 FROM eligible_user),
    ARRAY(SELECT id FROM final_roles ORDER BY code),
    ARRAY(SELECT code FROM final_roles ORDER BY code);
$$;
COMMENT ON FUNCTION rbac.resolve_user_access(uuid, uuid) IS 'Group/direct grants minus individual denials. Unknown/disabled/suspended/deleted identities and inactive tenants fail closed. Directory age blocks access only when tenant freshness enforcement is enabled.';
COMMIT;
