import test from "node:test";
import assert from "node:assert/strict";
import { rwsEntry } from "../src/utils/rwsNavigation.js";
const base = "/clients/inhouse-systems/rws";
test("RWS card links select the intended Create/Edit record", () => {
  assert.deepEqual(rwsEntry(`${base}/create/1000082`), { tab: "Create Input", accountNumber: "1000082" });
  const revision = "abcdef0123456789abcdef0123456789";
  assert.deepEqual(rwsEntry(`${base}/edit/1000082/${revision}`), { tab: "Edit Input", accountNumber: "1000082", revision });
  assert.deepEqual(rwsEntry(base), { tab: "Accounts List" });
});
test("Invalid RWS deep links do not load an arbitrary record", () => {
  for (const path of [`${base}/edit/1000082/not-a-revision`, `${base}/create/../../auth`]) {
    const entry = rwsEntry(path);
    assert.ok(entry.error); assert.equal(entry.accountNumber, undefined); assert.equal(entry.revision, undefined);
  }
});
