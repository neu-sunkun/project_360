import test from "node:test";
import assert from "node:assert/strict";
import { rwsOperationPath } from "../src/utils/rwsNavigation.js";
test("Client 360 RWS actions target the selected account and revision", () => {
  const row = { accountNumber: "1000082", revision: "abcdef0123456789abcdef0123456789" };
  assert.equal(rwsOperationPath(row, "create"), "/clients/inhouse-systems/rws/create/1000082");
  assert.equal(rwsOperationPath(row, "edit"), `/clients/inhouse-systems/rws/edit/1000082/${row.revision}`);
});
test("Client 360 does not emit invalid RWS selections", () => {
  assert.equal(rwsOperationPath(null, "create"), null);
  assert.equal(rwsOperationPath({ accountNumber: "../auth" }, "create"), null);
  assert.equal(rwsOperationPath({ accountNumber: "1000082" }, "edit"), null);
});
