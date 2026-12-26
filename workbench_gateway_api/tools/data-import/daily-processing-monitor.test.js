const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const { acquireMonitor } = require("./daily-processing-monitor");

test("only one Windows monitor can hold a workspace lease, which is released on close",
  { skip: process.platform !== "win32" }, async () => {
    const directory = await fs.mkdtemp(path.join(os.tmpdir(), "workbench-monitor-"));
    let owner;
    try {
      owner = await acquireMonitor(directory);
      assert.ok(owner);
      assert.equal(await acquireMonitor(directory), null);
      await new Promise(resolve => owner.close(resolve));
      owner = await acquireMonitor(directory);
      assert.ok(owner);
    } finally {
      if (owner?.listening) await new Promise(resolve => owner.close(resolve));
      await fs.rmdir(directory);
    }
  });
test("retains safe failure stages and codes without copying raw details", () => {
  const { diagnostics } = require("./daily-processing-monitor");
  const entries = diagnostics([
    "Grant reader access failed (42704).",
    JSON.stringify({ event: "failed", step: "connect_cdb", code: "ECONNREFUSED", reason: "private endpoint" }),
    JSON.stringify({ event: "failed", step: "private stage", code: "98765", details: "private row" }),
  ].join("\n"));
  assert.ok(entries.includes("Grant reader access failed (42704)."));
  assert.ok(entries.includes("Connect to CDB failed (ECONNREFUSED)."));
  assert.ok(entries.every(entry => !entry.includes("private")));
});
