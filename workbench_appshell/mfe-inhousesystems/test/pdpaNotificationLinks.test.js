import test from "node:test";
import assert from "node:assert/strict";
import { pdpaEntry } from "../src/utils/pdpaNavigation.js";

const id = "11111111-1111-4111-8111-111111111111";
const base = "/clients/inhouse-systems/pdpa";

test("consent confirmations open the History tab filtered by audit operation", () => {
  assert.deepEqual(pdpaEntry(`${base}/history/${id}`), { tab: "History", selection: null, operationId: id });
  assert.equal(pdpaEntry(`${base}/history`).tab, "History");
});

test("download confirmations open the Reports tab with the protected export reference", () => {
  assert.deepEqual(pdpaEntry(`${base}/reports/exports/${id}`), { tab: "Reports", selection: null, exportId: id });
  assert.equal(pdpaEntry(`${base}/reports`).tab, "Reports");
});

test("malformed notification links do not retrieve arbitrary history or exports", () => {
  for (const suffix of ["history/not-an-id", "history/../../other", `reports/exports/${id}/extra`]) {
    const entry = pdpaEntry(`${base}/${suffix}`);
    assert.ok(entry.error);
    assert.equal(entry.operationId, undefined);
    assert.equal(entry.exportId, undefined);
  }
});

test("existing Create/Edit Client 360 deep links keep their original behaviour", () => {
  assert.deepEqual(pdpaEntry(`${base}/create`), { tab: "Create", selection: null });
  assert.deepEqual(pdpaEntry(`${base}/edit/account/101/applicant/null`), { tab: "Edit", selection: { accountId: "101", applicantIndex: null } });
  assert.equal(pdpaEntry(base).tab, "Accounts");
});
