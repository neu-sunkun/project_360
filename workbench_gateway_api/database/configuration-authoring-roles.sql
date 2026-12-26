-- Explicit operator step: psql -v tenant_id=<existing tenant UUID> -f this-file.sql.
-- Defines roles only; existing assignments and roles remain unchanged.
\set ON_ERROR_STOP on
BEGIN;
SELECT pg_advisory_xact_lock(hashtextextended('rbac:policy:' || :'tenant_id', 0));
SELECT set_config('rbac.provision_tenant', :'tenant_id', true),
       set_config('rbac.actor_kind', 'DATABASE', true),
       set_config('rbac.request_id', 'configuration-authoring-roles', true),
       set_config('rbac.change_reason', 'Create independent configuration authoring roles without assignments', true);
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM rbac.sync_state WHERE tenant_id=current_setting('rbac.provision_tenant')::uuid) THEN
        RAISE EXCEPTION 'An existing RBAC tenant is required';
    END IF;
END $$;
WITH inserted AS (
    INSERT INTO rbac.roles(tenant_id,code,display_name,description)
    VALUES (:'tenant_id'::uuid,'case-configuration-editor','Case Configuration Editor','Create and submit personal Case Configuration drafts.'),
           (:'tenant_id'::uuid,'case-configuration-publisher','Case Configuration Publisher','Review and publish independent Case Configuration submissions.'),
           (:'tenant_id'::uuid,'email-template-editor','Email Template Editor','Create and submit personal Email Template drafts.'),
           (:'tenant_id'::uuid,'email-template-publisher','Email Template Publisher','Review and publish independent Email Template submissions.')
    ON CONFLICT (tenant_id,code) DO NOTHING
    RETURNING id
)
UPDATE rbac.sync_state SET policy_version=policy_version+1
WHERE tenant_id=:'tenant_id'::uuid AND EXISTS (SELECT 1 FROM inserted);
COMMIT;
