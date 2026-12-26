// Exercise the pure JavaScript helper without JSX tooling or machine-specific dependencies.
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const srcPath = path.join(__dirname, "..", "src", "ReportingModule.jsx");
const src = fs.readFileSync(srcPath, "utf8");
const helper = src.match(/^export function buildFilterParams\(columns, filters\) \{[\s\S]*?^\}/m);
assert.ok(helper, "ReportingModule must retain its exported filter-parameter helper");
// runInThisContext keeps returned objects in this test's realm for strict equality.
const buildFilterParams = vm.runInThisContext(`(${helper[0].replace(/^export /, "")})`, {
  filename: srcPath,
});

const columns = [
  { key: "clientName", type: "string", filterable: true },
  { key: "status", type: "enum", filterable: true },
  { key: "quantity", type: "number", filterable: true },
  { key: "tradeDate", type: "date", filterable: true },
  { key: "tradeId", type: "string", filterable: false },
];

test("string field: filter.<key> set only when non-empty", () => {
  assert.deepEqual(buildFilterParams(columns, { clientName: "acme" }), { "filter.clientName": "acme" });
  assert.deepEqual(buildFilterParams(columns, { clientName: "" }), {});
});

test("enum field: passed through as-is (already comma-joined by the UI)", () => {
  assert.deepEqual(buildFilterParams(columns, { status: "SETTLED,PENDING" }), { "filter.status": "SETTLED,PENDING" });
});

test("number field: min/max split into two params, independently optional", () => {
  assert.deepEqual(buildFilterParams(columns, { quantity_min: "10" }), { "filter.quantity_min": "10" });
  assert.deepEqual(buildFilterParams(columns, { quantity_min: "10", quantity_max: "500" }), { "filter.quantity_min": "10", "filter.quantity_max": "500" });
});

test("date field: from/to split into two params", () => {
  assert.deepEqual(buildFilterParams(columns, { tradeDate_from: "2025-01-01" }), { "filter.tradeDate_from": "2025-01-01" });
});

test("a non-filterable column's raw field is never emitted, even if present in the input", () => {
  assert.deepEqual(buildFilterParams(columns, { tradeId: "TRD-1" }), {});
});

test("multiple fields combine into one flat params object", () => {
  assert.deepEqual(
    buildFilterParams(columns, { clientName: "acme", status: "SETTLED", quantity_min: "1" }),
    { "filter.clientName": "acme", "filter.status": "SETTLED", "filter.quantity_min": "1" }
  );
});
