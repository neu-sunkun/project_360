-- Grants the service's DML-only role access to the notification schema after every migration.
-- The role is this environment's service login (MigrateApplication sets notification.runtime_role from
-- NOTIFICATION_RUNTIME_ROLE, e.g. uat_notification). Unset keeps the canonical name, notification.
DO $$
DECLARE
    configured text := NULLIF(current_setting('notification.runtime_role', true), '');
    runtime_role text := COALESCE(configured, 'notification');
BEGIN
    IF current_user = runtime_role THEN
        RETURN; -- the service role migrated its own local database
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = runtime_role) THEN
        IF configured IS NOT NULL THEN
            RAISE EXCEPTION 'Runtime role % does not exist; create it before migrating', runtime_role;
        END IF;
        RETURN; -- local databases without a separate service role
    END IF;
    EXECUTE format('GRANT USAGE ON SCHEMA notification TO %I', runtime_role);
    EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA notification TO %I', runtime_role);
    EXECUTE format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA notification TO %I', runtime_role);
END
$$;
