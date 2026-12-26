// Generate a DBA-reviewed script for one database. No connection or credentials required.
//   check  (default) read-only verification of logins, roles, memberships and schema owners
//   roles  provisioning: the NOLOGIN roles, rds_iam for the login and the login's memberships (idempotent)
//   owners transfer schema ownership to the table's owners
const fs = require('node:fs');
const path = require('node:path');
const [prefix, database, mode = 'check'] = process.argv.slice(2);
const table = fs.readFileSync(path.join(__dirname, 'rds-accounts.tsv'), 'utf8')
  .split(/\r?\n/).filter(line => line && !line.startsWith('#'))
  .map(line => line.split('\t'));
const rows = table.filter(row => row[1] === database);
if (!['dev_', 'uat_', 'prod_'].includes(prefix) || !rows.length || !['check', 'roles', 'owners'].includes(mode)) {
  throw Error('Usage: node database/rds-check.cjs <dev_|uat_|prod_> <database> [check|roles|owners]');
}
// The one login per database (RDS IAM): it owns the first row's schemas and is a member of every other role.
const login = prefix + database + '_role';
const schemas = [];
const memberships = new Set();
for (const [, , names, owner, roles = ''] of rows) {
  for (const name of names.split(',')) schemas.push([name, prefix + owner]);
  if (prefix + owner !== login) memberships.add(prefix + owner);
  for (const role of roles.split(',').filter(Boolean)) memberships.add(prefix + role);
}
if (rows[0][3] !== database + '_role') throw Error(`The first ${database} row must be owned by ${database}_role`);
for (const id of [database, login, ...schemas.flat(), ...memberships]) {
  if (!/^[a-z_][a-z0-9_]{0,62}$/.test(id)) throw Error('Invalid identifier in RDS accounts table');
}
// CDB's writer is optional until CDB edits are enabled.
const optional = role => role === prefix + 'cdb_service_writer';
const sql = [
  '\\set ON_ERROR_STOP on',
  mode === 'check' ? 'BEGIN READ ONLY;' : 'BEGIN;',
  "SET LOCAL lock_timeout = '5s';",
  'DO $verify$ BEGIN',
  `  IF current_database() <> '${database}' THEN RAISE EXCEPTION 'Expected database ${database}'; END IF;`,
];

if (mode === 'roles') {
  sql.push(`  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='${login}' AND rolcanlogin)
    THEN RAISE EXCEPTION 'Create the IAM login ${login} first (Neusoft role list)'; END IF;`);
  sql.push(`  IF EXISTS (SELECT FROM pg_roles WHERE rolname='rds_iam') THEN GRANT rds_iam TO "${login}"; END IF;`);
  for (const role of memberships) {
    if (optional(role)) continue;
    sql.push(`  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='${role}') THEN CREATE ROLE "${role}" NOLOGIN; END IF;`);
    sql.push(`  ALTER ROLE "${role}" NOLOGIN PASSWORD NULL;`);
    sql.push(`  GRANT "${role}" TO "${login}";`);
  }
  sql.push(`  EXECUTE format('GRANT CONNECT, CREATE ON DATABASE %I TO "${login}"', current_database());`);
  if (database === 'entra_access') sql.push(`  GRANT TEMPORARY ON DATABASE entra_access TO "${prefix}workbench_entra_sync";`);
}

for (const [name, owner] of schemas) {
  if (mode === 'owners') sql.push(`  ALTER SCHEMA "${name}" OWNER TO "${owner}";`);
  if (mode !== 'roles') {
    sql.push(`  IF NOT EXISTS (SELECT FROM pg_namespace WHERE nspname='${name}' AND nspowner='${owner}'::regrole)
    THEN RAISE EXCEPTION 'Missing schema ${name} or expected owner ${owner}'; END IF;`);
  }
}

if (mode === 'check') {
  sql.push(`  IF NOT EXISTS (SELECT FROM pg_roles r WHERE r.rolname='${login}' AND r.rolcanlogin
      AND has_database_privilege(r.oid,current_database(),'CONNECT'))
    THEN RAISE EXCEPTION 'Expected the login ${login} with CONNECT'; END IF;`);
  sql.push(`  IF EXISTS (SELECT FROM pg_roles WHERE rolname='rds_iam') AND NOT pg_has_role('${login}','rds_iam','MEMBER')
    THEN RAISE EXCEPTION 'Grant rds_iam to ${login}: it signs in with IAM tokens only'; END IF;`);
  for (const role of memberships) {
    sql.push(`  IF ${optional(role) ? `EXISTS (SELECT FROM pg_roles WHERE rolname='${role}') AND ` : ''}NOT EXISTS
    (SELECT FROM pg_roles WHERE rolname='${role}' AND NOT rolcanlogin AND pg_has_role('${login}',oid,'MEMBER'))
    THEN RAISE EXCEPTION 'Expected NOLOGIN ${role}, granted to ${login}'; END IF;`);
  }
  // UAT and production use a separate instance for each database; dev can host all of them on one instance.
  const instance = prefix === 'dev_' ? table : rows;
  const allowed = [...new Set(instance.flatMap(row => [row[1] + '_role', row[3], ...(row[4] || '').split(',').filter(Boolean)]))]
    .map(id => {
      if (!/^[a-z_][a-z0-9_]{0,62}$/.test(id)) throw Error('Invalid role');
      return "'" + prefix + id + "'";
    }).join(',');
  const expected = schemas.map(([name]) => "'" + name + "'").join(',');
  sql.push(`  IF EXISTS (SELECT FROM pg_namespace n JOIN pg_roles r ON n.nspowner=r.oid
    WHERE r.rolname IN (${allowed}) AND n.nspname NOT IN (${expected}) AND n.nspname !~ '^pg_')
    THEN RAISE EXCEPTION 'Unexpected application schema in ${database}'; END IF;`);
  sql.push(`  IF EXISTS (SELECT FROM pg_roles WHERE rolname ~ '^(dev|uat|prod)_' AND rolname NOT IN (${allowed}))
    THEN RAISE EXCEPTION 'Unexpected environment role for ${database}. Review pg_roles before rollout'; END IF;`);
  sql.push(`  IF EXISTS (SELECT FROM pg_roles WHERE rolname ~ '^(dev|uat|prod)_' AND rolname<>'${login}' AND rolcanlogin)
    THEN RAISE EXCEPTION 'Only ${login} may log in to ${database}'; END IF;`);
  // The daily jobs copy Gold; no database stores another database's credentials.
  sql.push(`  IF EXISTS (SELECT FROM pg_foreign_server WHERE srvname IN ('local_gold','pdpa_cdb'))
    THEN RAISE EXCEPTION 'Retire postgres_fdw with database/retire-gold-fdw.sql'; END IF;`);
}
sql.push('END $verify$;', 'COMMIT;');
console.log(sql.join('\n'));
