import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const root = fileURLToPath(new URL("../", import.meta.url));
const definition = JSON.parse(readFileSync(join(root, "mfe.config.json"), "utf8"));
const dist = join(root, "dist");
const manifest = JSON.parse(readFileSync(join(dist, "manifest.json"), "utf8"));
assert.equal(manifest.contractVersion, 1);
assert.equal(manifest.moduleKey, definition.moduleKey);
assert.equal(manifest.basePath, definition.basePath);
const entries = readdirSync(dist).filter(name => /^mount\.[A-Za-z0-9_-]+\.js$/.test(name));
assert.deepEqual(entries, [manifest.entry], "Remote must contain one self-contained entry bundle");
assert.equal(manifest.integrity, "sha384-" + createHash("sha384").update(readFileSync(join(dist, manifest.entry))).digest("base64"));
assert.deepEqual(readdirSync(dist).filter(name => name.endsWith(".js")), entries, "Remote must not ship extra code-split chunks");
// vendor/uam.js defines its custom elements as it loads, and Node has no DOM.
// Give it the two globals it touches at load; the browser supplies the real ones.
globalThis.HTMLElement ??= class {};
globalThis.customElements ??= (() => {
  const defined = new Map();
  return { get: name => defined.get(name), define: (name, constructor) => { defined.set(name, constructor); } };
})();
// Import actual JS instead of scanning strings: React error text contains
// import('./MyComponent') examples, which are not real dependencies.
const remote = await import(pathToFileURL(join(dist, manifest.entry)).href);
assert.equal(remote.contractVersion, 1);
assert.equal(typeof remote.mount, "function");
assert.equal(typeof remote.unmount, "function");
console.log("PASS " + definition.name + ": identity, contract v1, single bundle and SHA-384");
