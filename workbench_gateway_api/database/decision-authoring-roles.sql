-- Run explicitly with psql -v tenant_id=<existing tenant UUID> -f this-file.sql.
-- Creates role definitions only. No user/group grants or existing role updates.
\set ON_ERROR_STOP on
BEGIN;
SELECT pg_advisory_xact_lock(hashtextextended('rbac:policy:' || :'tenant_id', 0));
SELECT set_config('rbac.provision_tenant', :'tenant_id', true),
       set_config('rbac.actor_kind', 'DATABASE', true),
       set_config('rbac.request_id', 'decision-authoring-roles', true),
       set_config('rbac.change_reason', 'Create independent decision authoring role definitions without assignments', true);
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM rbac.sync_state WHERE tenant_id=current_setting('rbac.provision_tenant')::uuid) THEN
        RAISE EXCEPTION 'An existing RBAC tenant is required';
    END IF;
END $$;
WITH inserted AS (
    INSERT INTO rbac.roles(tenant_id,code,display_name,description)
    VALUES (:'tenant_id'::uuid,'decision-editor','Decision Editor','Create, edit, validate and submit personal Decision Table drafts.'),
           (:'tenant_id'::uuid,'decision-publisher','Decision Publisher','Review and publish submitted Decision Table drafts authored by other users.')
    ON CONFLICT (tenant_id,code) DO NOTHING
    RETURNING id
)
UPDATE rbac.sync_state SET policy_version=policy_version+1
WHERE tenant_id=:'tenant_id'::uuid AND EXISTS (SELECT 1 FROM inserted);
COMMIT;
