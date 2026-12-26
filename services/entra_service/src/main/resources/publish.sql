-- Invoked only inside the directory publisher's transaction and existing tenant policy lock.
INSERT INTO rbac.users AS u(tenant_id,entra_object_id,display_name,user_principal_name,mail,account_enabled,last_synced_at)
SELECT cast(:tenant as uuid),(payload->>'id')::uuid,payload->>'displayName',payload->>'userPrincipalName',payload->>'mail',
  COALESCE((payload->>'accountEnabled')::boolean,(SELECT account_enabled FROM rbac.users old WHERE old.tenant_id=cast(:tenant as uuid) AND old.entra_object_id=(payload->>'id')::uuid)),cast(:started as timestamptz)
FROM pg_temp.entra_users WHERE NOT jsonb_exists(payload,'@removed')
ON CONFLICT(tenant_id,entra_object_id) DO UPDATE SET
  display_name=CASE WHEN (SELECT jsonb_exists(payload,'displayName') FROM pg_temp.entra_users WHERE payload->>'id'=EXCLUDED.entra_object_id::text) THEN EXCLUDED.display_name ELSE u.display_name END,
  user_principal_name=CASE WHEN (SELECT jsonb_exists(payload,'userPrincipalName') FROM pg_temp.entra_users WHERE payload->>'id'=EXCLUDED.entra_object_id::text) THEN EXCLUDED.user_principal_name ELSE u.user_principal_name END,
  mail=CASE WHEN (SELECT jsonb_exists(payload,'mail') FROM pg_temp.entra_users WHERE payload->>'id'=EXCLUDED.entra_object_id::text) THEN EXCLUDED.mail ELSE u.mail END,
  account_enabled=COALESCE(EXCLUDED.account_enabled,u.account_enabled),directory_deleted_at=NULL,last_synced_at=EXCLUDED.last_synced_at;

UPDATE rbac.users u SET account_enabled=false,directory_deleted_at=COALESCE(u.directory_deleted_at,statement_timestamp()),last_synced_at=cast(:started as timestamptz)
WHERE u.tenant_id=cast(:tenant as uuid) AND (EXISTS(SELECT 1 FROM pg_temp.entra_users i WHERE (i.payload->>'id')::uuid=u.entra_object_id AND jsonb_exists(i.payload,'@removed'))
  OR (:usersBaseline AND NOT EXISTS(SELECT 1 FROM pg_temp.entra_users i WHERE (i.payload->>'id')::uuid=u.entra_object_id))) AND u.directory_deleted_at IS NULL;

INSERT INTO rbac.groups AS g(tenant_id,source,entra_object_id,display_name,description,security_enabled,mail_enabled,group_types,last_synced_at)
SELECT cast(:tenant as uuid),'ENTRA',(payload->>'id')::uuid,payload->>'displayName',payload->>'description',
  (payload->>'securityEnabled')::boolean,(payload->>'mailEnabled')::boolean,
  ARRAY(SELECT jsonb_array_elements_text(payload->'groupTypes')),cast(:started as timestamptz)
FROM pg_temp.entra_groups WHERE NOT jsonb_exists(payload,'@removed')
ON CONFLICT(tenant_id,entra_object_id) DO UPDATE SET display_name=EXCLUDED.display_name,description=EXCLUDED.description,
  security_enabled=EXCLUDED.security_enabled,mail_enabled=EXCLUDED.mail_enabled,group_types=EXCLUDED.group_types,
  directory_deleted_at=NULL,last_synced_at=EXCLUDED.last_synced_at;

UPDATE rbac.groups g SET is_active=false,directory_deleted_at=COALESCE(g.directory_deleted_at,statement_timestamp()),last_synced_at=cast(:started as timestamptz)
WHERE g.tenant_id=cast(:tenant as uuid) AND g.source='ENTRA' AND (EXISTS(SELECT 1 FROM pg_temp.entra_groups i WHERE (i.payload->>'id')::uuid=g.entra_object_id AND jsonb_exists(i.payload,'@removed'))
  OR (:groupsBaseline AND NOT EXISTS(SELECT 1 FROM pg_temp.entra_groups i WHERE (i.payload->>'id')::uuid=g.entra_object_id))) AND g.directory_deleted_at IS NULL;

DELETE FROM rbac.memberships m USING rbac.groups g WHERE m.tenant_id=cast(:tenant as uuid) AND m.source='ENTRA'
  AND g.tenant_id=m.tenant_id AND g.id=m.group_id
  AND (g.directory_deleted_at IS NOT NULL OR EXISTS(SELECT 1 FROM pg_temp.entra_groups i WHERE (i.payload->>'id')::uuid=g.entra_object_id))
  AND NOT EXISTS(SELECT 1 FROM pg_temp.entra_members i JOIN rbac.users u ON u.tenant_id=m.tenant_id AND u.entra_object_id=(i.payload->>'userId')::uuid
    WHERE (i.payload->>'groupId')::uuid=g.entra_object_id AND u.id=m.user_id);

INSERT INTO rbac.memberships(tenant_id,group_id,user_id,source,last_synced_at)
SELECT cast(:tenant as uuid),g.id,u.id,'ENTRA',cast(:started as timestamptz) FROM pg_temp.entra_members i
JOIN rbac.groups g ON g.tenant_id=cast(:tenant as uuid) AND g.entra_object_id=(i.payload->>'groupId')::uuid AND g.directory_deleted_at IS NULL
JOIN rbac.users u ON u.tenant_id=g.tenant_id AND u.entra_object_id=(i.payload->>'userId')::uuid
ON CONFLICT(tenant_id,group_id,user_id) DO UPDATE SET last_synced_at=EXCLUDED.last_synced_at;

SELECT rbac.ensure_default_reviewers(cast(:tenant as uuid),cast(:actor as uuid));

UPDATE rbac.sync_state SET last_run_status='SUCCEEDED',last_run_started_at=cast(:started as timestamptz),last_run_finished_at=statement_timestamp(),last_successful_sync_at=cast(:started as timestamptz),
  last_error_code=NULL,users_delta_link=:usersLink,groups_delta_link=:groupsLink,sync_processed_version=:requested,
  next_sync_at=statement_timestamp()+cast(:intervalSeconds as integer)*interval '1 second',sync_failures=0,
  directory_version=directory_version+1,policy_version=policy_version+1 WHERE tenant_id=cast(:tenant as uuid);
