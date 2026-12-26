-- Owner-run, idempotent migration. No profile/grant/history rewrites or new tables.
-- Matches Workbench's rbac-access-cache.sql; bundled here for independent deployment.
BEGIN;
SET LOCAL lock_timeout = '10s';
CREATE OR REPLACE FUNCTION rbac.notify_access_change() RETURNS trigger
LANGUAGE plpgsql SET search_path TO 'pg_catalog', 'rbac'
AS $$
BEGIN
  -- Statement-level invalidation also covers bulk imports, direct SQL and TRUNCATE.
  -- Identical notifications coalesce per transaction and are delivered only on commit.
  PERFORM pg_notify('workbench_rbac_changed', 'v1');
  RETURN NULL;
END;
$$;
DO $$
DECLARE table_name text;
BEGIN
  FOREACH table_name IN ARRAY ARRAY['users','groups','memberships','roles','role_assignments','sync_state']
  LOOP
    EXECUTE format('DROP TRIGGER IF EXISTS notify_access_cache ON rbac.%I', table_name);
    EXECUTE format('CREATE TRIGGER notify_access_cache AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE ON rbac.%I FOR EACH STATEMENT EXECUTE FUNCTION rbac.notify_access_change()', table_name);
  END LOOP;
END;
$$;
COMMENT ON FUNCTION rbac.notify_access_change() IS 'Invalidate all API role/catalogue caches after committed RBAC changes. No notification on rollback; audit-only inserts do not invalidate.';
COMMIT;
