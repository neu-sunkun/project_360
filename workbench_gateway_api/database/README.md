# Decision authoring role definitions

Run `decision-authoring-roles.sql` explicitly against the existing Gateway RBAC
database with an existing tenant UUID:

```powershell
psql -v tenant_id=<tenant-uuid> -f database/decision-authoring-roles.sql
```

Use the environment's existing authenticated database connection; do not put
credentials in this directory. Take and verify a restorable backup first.

This creates `decision-editor` (Decision Editor) and `decision-publisher`
(Decision Publisher) only. It never grants a role to a user/group or updates an
existing role. Unknown tenants fail. Repeated execution makes no further changes.
The transaction shares the existing RBAC policy advisory lock, captures DATABASE
audit events through existing triggers and advances policy version only when it
inserts a definition. It adds no schema or startup migration.

Release the kind-scoped Workflow authorization first, then Gateway's independent
module role mapping, then the frontend. Preserve active JWT/TLS/session guards and
runtime pod settings. Assign the new roles through Access Rights as needed; old
workflow roles do not authorize decisions after this release. Existing drafts,
history and grants remain stored. An old backend rollback restores the former
shared-role policy and requires coordinated authoring maintenance.
