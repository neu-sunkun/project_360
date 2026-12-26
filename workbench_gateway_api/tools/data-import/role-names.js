// Database role names. Code uses canonical names (database/roles.txt); each environment's roles carry its prefix,
// DATABASE_ROLE_PREFIX: dev_, uat_ or prod_. Unset or empty keeps the canonical name (local and test databases).
function roleName(canonical, env = process.env) {
  const prefix = env.DATABASE_ROLE_PREFIX ?? "";
  if (!/^((dev|uat|prod)_)?$/.test(prefix)) throw new Error("DATABASE_ROLE_PREFIX must be empty, dev_, uat_ or prod_");
  return prefix + canonical;
}

// The one login per database (RDS IAM authentication): <database>_role, e.g. uat_gold_role. It owns the database's
// schemas and is a member of that database's privilege roles, which sessions select with SET ROLE.
function loginRole(database, env = process.env) {
  if (!/^[a-z][a-z0-9_]*$/.test(database)) throw new Error("Invalid database name");
  return roleName(`${database}_role`, env);
}

// The roles the client-data importer grants to after each publication, keyed by database. Gold is read only by its
// own login (the daily jobs copy it into each consuming database), so it grants to no one.
function roles(env = process.env) {
  return {
    gold: [],
    pdpa: [roleName("workbench_pdpa_writer", env)],
  };
}

// The Windows refresh still targets the existing workstation database and its shared reader.
function localGoldReader(databaseUrl) {
  const url = new URL(databaseUrl);
  if (!["postgresql:", "postgres:"].includes(url.protocol) ||
      !["localhost", "127.0.0.1", "[::1]"].includes(url.hostname) ||
      url.pathname !== "/gold" || url.searchParams.has("host")) {
    throw new Error("local-target-required");
  }
  return "workbench_gold_reader";
}

module.exports = { roleName, loginRole, roles, localGoldReader };
