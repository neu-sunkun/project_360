const { test } = require("node:test");
const assert = require("node:assert/strict");
const { roleName, loginRole, roles, localGoldReader } = require("./role-names");

test("database roles carry the environment's DATABASE_ROLE_PREFIX", () => {
  assert.equal(roleName("workbench_pdpa_writer", {}), "workbench_pdpa_writer");
  assert.equal(roleName("workbench_pdpa_writer", { DATABASE_ROLE_PREFIX: "" }), "workbench_pdpa_writer");
  for (const prefix of ["dev_", "uat_", "prod_"])
    assert.equal(roleName("rws_batch_runner", { DATABASE_ROLE_PREFIX: prefix }), `${prefix}rws_batch_runner`);
});

test("only an environment prefix is accepted", () => {
  for (const prefix of ["dev", "UAT_", "uat_;drop", "x_", "uat_uat_"])
    assert.throws(() => roleName("workbench_pdpa_writer", { DATABASE_ROLE_PREFIX: prefix }), /DATABASE_ROLE_PREFIX/);
});

test("each database has one login, <database>_role, with the environment prefix", () => {
  assert.equal(loginRole("gold", { DATABASE_ROLE_PREFIX: "uat_" }), "uat_gold_role");
  assert.equal(loginRole("centralised_address", { DATABASE_ROLE_PREFIX: "prod_" }), "prod_centralised_address_role");
  assert.equal(loginRole("inhousesystems", {}), "inhousesystems_role");
  assert.throws(() => loginRole("gold;drop", {}), /Invalid database/);
});

test("the importer grants Gold to no one and the CARS import to the PDPA writer", () => {
  assert.deepEqual(roles({ DATABASE_ROLE_PREFIX: "uat_" }), { gold: [], pdpa: ["uat_workbench_pdpa_writer"] });
  assert.deepEqual(roles({}), { gold: [], pdpa: ["workbench_pdpa_writer"] });
});

test("the workstation Gold database uses the existing shared reader", () => {
  for (const host of ["localhost", "127.0.0.1", "[::1]"])
    assert.equal(localGoldReader(`postgresql://operator@${host}:5434/gold`), "workbench_gold_reader");
});

test("the workstation reader requires a loopback PostgreSQL Gold database", () => {
  for (const url of ["postgresql://remote.example/gold", "postgresql://localhost/postgres", "https://localhost/gold",
    "postgresql://localhost/gold?host=remote.example"])
    assert.throws(() => localGoldReader(url), /local-target-required/);
});
