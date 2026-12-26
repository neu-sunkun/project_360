// Local provisioning only: restricted login + ignored sidecar, never prints credentials.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { randomBytes } from 'node:crypto';
import { spawnSync } from 'node:child_process';
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
const file=path.join(root,'.env.rbac.local');
if(fs.existsSync(file)) throw new Error('RBAC sidecar already exists; inspect rather than rotating credentials.');
const password=randomBytes(32).toString('base64url');
const sql=`\\set ON_ERROR_STOP on
DO $role$ BEGIN
 IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='workbench_rbac_manager') THEN
  RAISE EXCEPTION 'RBAC manager role already exists; refusing implicit credential rotation';
 END IF;
END $role$;
CREATE ROLE workbench_rbac_manager LOGIN PASSWORD '${password}' NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION;
GRANT CONNECT ON DATABASE entra_access TO workbench_rbac_manager;
GRANT USAGE ON SCHEMA rbac TO workbench_rbac_manager;
GRANT SELECT ON ALL TABLES IN SCHEMA rbac TO workbench_rbac_manager;
GRANT INSERT ON rbac.groups,rbac.roles,rbac.memberships,rbac.role_assignments,rbac.access_audit_events TO workbench_rbac_manager;
GRANT UPDATE ON rbac.groups,rbac.roles,rbac.role_assignments TO workbench_rbac_manager;
GRANT UPDATE(is_suspended,suspension_reason,suspended_by_object_id,updated_at) ON rbac.users TO workbench_rbac_manager;
GRANT UPDATE(policy_version,updated_at) ON rbac.sync_state TO workbench_rbac_manager;
GRANT DELETE ON rbac.memberships,rbac.role_assignments TO workbench_rbac_manager;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA rbac TO workbench_rbac_manager;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA rbac TO workbench_rbac_manager;
ALTER ROLE workbench_rbac_manager IN DATABASE entra_access SET timezone='Asia/Singapore';
`;
const r=spawnSync('docker',['exec','-i','workbench_appshell-search-db-1','psql','-X','-q','-U','workbench','-d','entra_access','-v','ON_ERROR_STOP=1','--single-transaction'],{input:sql,encoding:'utf8',windowsHide:true});
if(r.status!==0) throw new Error('Restricted RBAC login provisioning failed; no credential output is logged.');
fs.writeFileSync(file,`# Local RBAC service connection; never commit.\nENTRA_ACCESS_DATABASE_URL=postgresql://workbench_rbac_manager:${password}@search-db:5432/entra_access\n`,{encoding:'utf8',flag:'wx'});
console.log('Restricted RBAC login provisioned; ignored sidecar created.');
