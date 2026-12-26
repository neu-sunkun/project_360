import test from "node:test";
import assert from "node:assert/strict";
import { rwsProfilePaths } from "../src/utils/rwsProfilePaths.js";

test("RWS links use the account and client keys rather than displayed identifiers", () => {
  assert.deepEqual(rwsProfilePaths({ accountId: 101, clientId: "202", accountNumber: "1000082", nric: "SYNTHETIC-ID" }), {
    account: "/clients/360/account-details/101", client: "/clients/360/client/202",
  });
});
test("RWS does not invent profile links for missing or invalid gold keys", () => {
  for (const record of [{}, { accountId: null, clientId: null }, { accountId: "../auth", clientId: "NRIC" }]) {
    assert.deepEqual(rwsProfilePaths(record), { account: null, client: null });
  }
  assert.deepEqual(rwsProfilePaths({ accountId: "101" }), { account: "/clients/360/account-details/101", client: null });
});
