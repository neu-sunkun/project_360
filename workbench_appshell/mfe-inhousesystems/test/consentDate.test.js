import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { toDateInputValue } from "../src/utils/dateTime.js";

test("Edit date picker retains existing CARS consent dates and newly selected ISO dates", () => {
  for (const [value, expected] of [
    ["09/10/2026", "2026-10-09"], ["31/12/2025", "2025-12-31"],
    ["29/02/2024", "2024-02-29"], [" 01/01/2026 ", "2026-01-01"],
    ["2026-10-09", "2026-10-09"], ["0001-01-01", "0001-01-01"],
  ]) assert.equal(toDateInputValue(value), expected);
});

test("Consent date conversion does not invent dates or shift them across timezones", () => {
  for (const value of [null, undefined, "", " ", "not a date", "31/04/2026", "29/02/2025",
    "2026-02-30", "00/01/2026", "01/13/2026", "0000-01-01", "2026-10-09T23:00:00Z"])
    assert.equal(toDateInputValue(value), "", String(value));
});

test("Edit uses a populated native date input while Delete stays read-only text", () => {
  const source = readFileSync(new URL("../src/PdpaWorkspace.jsx", import.meta.url), "utf8");
  assert.match(source, /label="Consent Date" type=\{isDelete \? "text" : "date"\}/);
  assert.match(source, /value=\{isEdit \? toDateInputValue\(form.consentDate\) : form.consentDate\}/);
  assert.match(source, /onChange=\{value => update\("consentDate", value\)\}/);
  assert.match(source, /consentDate: form\.consentDate/);
});
