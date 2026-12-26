import test from "node:test";
import assert from "node:assert/strict";
import { CONTROL_FIELDS, controlValue } from "../src/accountControls.js";

test("Account Segregation Code occupies the sixth Controls field, beside Institutional account", () => {
  assert.deepEqual(CONTROL_FIELDS[4], ["Institutional account", "institutionalAccount"]);
  assert.deepEqual(CONTROL_FIELDS[5], ["Account Segregation Code", "accountSegregationCode"]);
});

test("Controls shows both special indicators as separate Gold fields", () => {
  assert.deepEqual(CONTROL_FIELDS.slice(6), [
    ["Special indicator 1", "specialIndicator1"],
    ["Special indicator 2", "specialIndicator2"],
  ]);
  const record = { specialCode: "BASE", specialIndicator1: "A1", specialIndicator2: "B2" };
  assert.equal(controlValue(record, "specialIndicator1"), "A1");
  assert.equal(controlValue(record, "specialIndicator2"), "B2");
});

test("Controls displays the joined label and retains other false-valued flags", () => {
  const record = { accountSegregationCode: "4 - Clients", accountSegregationAvailable: true, institutionalAccount: false };
  assert.equal(controlValue(record, "accountSegregationCode"), "4 - Clients");
  assert.equal(controlValue(record, "institutionalAccount"), false);
});

test("a failed segregation source is labelled Unavailable rather than an absent mapping", () => {
  assert.equal(controlValue({ accountSegregationCode: null, accountSegregationAvailable: false }, "accountSegregationCode"), "Unavailable");
  assert.equal(controlValue({ accountSegregationCode: null, accountSegregationAvailable: true }, "accountSegregationCode"), null);
  assert.equal(controlValue({}, "accountSegregationCode"), undefined); // Older compatible backend.
});
