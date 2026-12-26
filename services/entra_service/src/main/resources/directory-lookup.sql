-- Live accounts first, then the most recently removed; the caller refuses to choose between live accounts.
SELECT entra_object_id::text AS entra_object_id,display_name,mail,user_principal_name,
  account_enabled,is_suspended,suspension_reason,directory_deleted_at IS NOT NULL AS deleted
FROM rbac.users
WHERE tenant_id=?::uuid AND (lower(mail)=lower(?) OR lower(user_principal_name)=lower(?))
ORDER BY directory_deleted_at DESC NULLS FIRST
LIMIT 5
