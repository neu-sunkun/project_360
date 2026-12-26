-- Owner-run additive migration on entra_access. Retains seven RBAC tables and all local policy.
BEGIN;
SET LOCAL lock_timeout='10s';
ALTER TABLE rbac.sync_state
  ADD COLUMN IF NOT EXISTS users_delta_link text,
  ADD COLUMN IF NOT EXISTS groups_delta_link text,
  ADD COLUMN IF NOT EXISTS sync_requested_version bigint NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS sync_processed_version bigint NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS next_sync_at timestamptz,
  ADD COLUMN IF NOT EXISTS sync_failures integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS graph_subscriptions jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN IF NOT EXISTS last_subscription_error_code text;
-- Opaque Graph checkpoints must never be copied into the browser-visible audit history.
CREATE OR REPLACE FUNCTION rbac.audit_change() RETURNS trigger
LANGUAGE plpgsql SET search_path TO 'pg_catalog','rbac' AS $$
DECLARE old_doc jsonb;new_doc jsonb;entity jsonb;
  ignored text[] := ARRAY['display_name','user_principal_name','mail','last_synced_at','updated_at',
    'users_delta_link','groups_delta_link','graph_subscriptions','sync_requested_version','sync_processed_version','next_sync_at','sync_failures','last_subscription_error_code'];
BEGIN
  IF TG_OP<>'INSERT' THEN old_doc:=to_jsonb(OLD)-ignored; END IF;
  IF TG_OP<>'DELETE' THEN new_doc:=to_jsonb(NEW)-ignored; END IF;
  IF TG_OP='UPDATE' AND old_doc IS NOT DISTINCT FROM new_doc THEN RETURN NEW; END IF;
  entity:=COALESCE(new_doc,old_doc);
  INSERT INTO rbac.access_audit_events(tenant_id,actor_object_id,actor_kind,request_id,change_reason,table_name,operation,before_data,after_data)
  VALUES((entity->>'tenant_id')::uuid,NULLIF(current_setting('rbac.actor_object_id',true),'')::uuid,
    COALESCE(NULLIF(current_setting('rbac.actor_kind',true),''),'DATABASE'),NULLIF(current_setting('rbac.request_id',true),''),
    NULLIF(current_setting('rbac.change_reason',true),''),TG_TABLE_NAME,TG_OP,old_doc,new_doc);
  IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;
-- The directory writer can grant only the agreed default reviewer, never administrative roles.
CREATE OR REPLACE FUNCTION rbac.ensure_default_reviewers(p_tenant uuid,p_actor uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'pg_catalog','rbac' AS $$
BEGIN
  -- Never reactivate a role or delay account offboarding because an administrator deactivated reviewer.
  INSERT INTO rbac.role_assignments(tenant_id,role_id,user_id,effect,reason,created_by_object_id,updated_by_object_id)
  SELECT p_tenant,r.id,u.id,'GRANT','Default reviewer grant on Entra import',p_actor,p_actor
  FROM rbac.users u JOIN rbac.roles r ON r.tenant_id=u.tenant_id AND r.code='reviewer'
  -- Defaults apply only to identities inserted by this publication. An administrator's
  -- later removal of a reviewer assignment must not be undone by directory sync.
  WHERE u.tenant_id=p_tenant AND u.directory_deleted_at IS NULL AND u.created_at>=transaction_timestamp()
  ON CONFLICT(tenant_id,user_id,role_id) WHERE user_id IS NOT NULL DO NOTHING;
END $$;
REVOKE ALL ON FUNCTION rbac.ensure_default_reviewers(uuid,uuid) FROM PUBLIC;
-- Additional row guard for the sync login. Existing API/owner behavior is unchanged.
CREATE OR REPLACE FUNCTION rbac.protect_local_from_sync() RETURNS trigger
LANGUAGE plpgsql SET search_path TO 'pg_catalog','rbac' AS $$
BEGIN
  IF current_user='workbench_entra_sync' THEN
    IF TG_OP<>'INSERT' AND to_jsonb(OLD)->>'source'='LOCAL' THEN
      RAISE EXCEPTION 'Local policy is not directory-owned' USING ERRCODE='42501';
    END IF;
    IF TG_OP<>'DELETE' AND to_jsonb(NEW)->>'source'='LOCAL' THEN
      RAISE EXCEPTION 'Local policy is not directory-owned' USING ERRCODE='42501';
    END IF;
    IF TG_TABLE_NAME='groups' AND TG_OP='UPDATE' THEN
      IF NEW.is_active AND NOT OLD.is_active THEN
        RAISE EXCEPTION 'Group reactivation requires an administrator' USING ERRCODE='42501';
      END IF;
    END IF;
  END IF;
  IF TG_OP='DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;
DROP TRIGGER IF EXISTS protect_local_from_sync ON rbac.groups;
CREATE TRIGGER protect_local_from_sync BEFORE INSERT OR UPDATE OR DELETE ON rbac.groups FOR EACH ROW EXECUTE FUNCTION rbac.protect_local_from_sync();
DROP TRIGGER IF EXISTS protect_local_from_sync ON rbac.memberships;
CREATE TRIGGER protect_local_from_sync BEFORE INSERT OR UPDATE OR DELETE ON rbac.memberships FOR EACH ROW EXECUTE FUNCTION rbac.protect_local_from_sync();
COMMIT;
