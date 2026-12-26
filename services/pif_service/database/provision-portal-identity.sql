-- Owner-run, explicitly approved user assignment. Supply psql variables; no automatic grants.
-- Required: tenant_id, object_id, portal ('tr' or 'eam'), scope_key (exact TR code or firm key).
BEGIN;
INSERT INTO pif.portal_identity(tenant_id,object_id,portal,scope_key,enabled)
VALUES (:'tenant_id'::uuid,:'object_id'::uuid,:'portal',:'scope_key',true)
ON CONFLICT (tenant_id,object_id,portal) DO UPDATE
SET scope_key=EXCLUDED.scope_key,enabled=true;
COMMIT;
