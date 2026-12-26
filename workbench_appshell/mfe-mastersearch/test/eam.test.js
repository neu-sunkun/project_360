import test from "node:test";
import assert from "node:assert/strict";
import { NO_EAM, readEamResult, eamError } from "../src/eam.js";

test("EAM response keeps exact leading-zero account numbers and matching assigned dealer", () => {
  const result = { matched: true, items: [{ account: { accountNumber: "000123", dealerCode: "E001" }, dealer: { code: "E001" } }] };
  assert.equal(readEamResult(result, "000123"), result);
  assert.throws(() => readEamResult(result, "123"));
});
test("missing EAM is distinct from a failed request", () => {
  assert.equal(NO_EAM, "No EAM found for this Account Number");
  assert.deepEqual(readEamResult({ matched: false, items: [] }, "000123"), { matched: false, items: [] });
  assert.throws(() => readEamResult({ matched: true, items: [] }, "000123"));
});
test("malformed, non-E and mismatched dealer results are never displayed", () => {
  for (const data of [null, {}, { matched: true, items: [{}] },
    { matched: true, items: [{ account: { accountNumber: "000123", dealerCode: "A001" }, dealer: { code: "A001" } }] },
    { matched: true, items: [{ account: { accountNumber: "000123", dealerCode: "E001" }, dealer: { code: "E002" } }] }])
    assert.throws(() => readEamResult(data, "000123"));
});
test("lookup errors expose safe guidance instead of SQL or upstream details", () => {
  const error = { response: { status: 503, data: { error: "private SQL fixture" } } };
  assert.equal(eamError(error), "EAM details could not be loaded. Please try again.");
  assert.match(eamError({ response: { status: 401 } }), /session has expired/);
  assert.match(eamError({ response: { status: 403 } }), /do not have access/);
});
