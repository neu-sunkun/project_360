// Explicit operator provisioning for the already imported CA tables. No data
// import, table creation or changes to gold/CARS are performed by this script.
require("dotenv").config({ path: process.env.WORKBENCH_ENV_FILE || require("node:path").resolve(__dirname, "../../.env.local") });
const { Client } = require("pg");
const ROLE = "workbench_ca_reader";

async function setup(env = process.env) {
  const configured = env.CLIENT_DATA_ADMIN_URL || env.MASTER_SEARCH_STORE_URL;
  if (!configured) throw new Error("An operator database connection is required");
  const url = new URL(configured);
  url.pathname = "/centralised_address";
  const password = decodeURIComponent(url.password);
  if (!password) throw new Error("A password-authenticated operator connection is required");
  const db = new Client({ connectionString: url.toString(), application_name: "workbench-ca-setup" });
  await db.connect();
  try {
    await db.query("BEGIN");
    await db.query("SET LOCAL lock_timeout = '10s'");
    await db.query('select "Clino", "SubCode" from ca."Account_Segregation_Code_Mapping" limit 0');
    await db.query('select "CategoryCode", "CategoryName" from ca."Account_Segregation_Type" limit 0');
    if (!(await db.query("select 1 from pg_roles where rolname=$1", [ROLE])).rows.length) {
      // Local provisioning follows gold/pdpa: reuse the operator password for a
      // restricted role. Deployments must supply DBA-managed independent secrets.
      await db.query(`create role ${ROLE} login password '${password.replaceAll("'", "''")}'
        nosuperuser nocreatedb nocreaterole noinherit`);
    }
    await db.query(`alter role ${ROLE} set default_transaction_read_only = on`);
    await db.query(`grant connect on database centralised_address to ${ROLE}`);
    await db.query(`grant usage on schema ca to ${ROLE}`);
    await db.query(`grant select on ca."Account_Segregation_Code_Mapping", ca."Account_Segregation_Type" to ${ROLE}`);
    await db.query('create index if not exists account_segregation_clino on ca."Account_Segregation_Code_Mapping" ("Clino")');
    await db.query('analyze ca."Account_Segregation_Code_Mapping"');
    await db.query('analyze ca."Account_Segregation_Type"');
    await db.query("COMMIT");
    console.log("Provisioned read-only CA lookup access and account-number index; existing data unchanged.");
  } catch (error) {
    await db.query("ROLLBACK");
    throw error;
  } finally { await db.end(); }
}

if (require.main === module) setup().catch(error => {
  console.error("CA lookup setup failed:", error.code || "Check operator configuration and existing CA tables");
  process.exitCode = 1;
});
module.exports = { setup };
