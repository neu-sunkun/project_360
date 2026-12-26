import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { execFileSync } from "node:child_process";

const root = fileURLToPath(new URL("../", import.meta.url));
const registry = JSON.parse(readFileSync(process.argv[2] || join(root, "tests/deployment/fixtures/mfe-registry-contract.json"), "utf8"));
const remotes = [
  ["client-360", "mfe-client360"],
  ["inhouse-systems", "mfe-inhousesystems"],
  ["cdb", "mfe-cdb"],
  ["master-search", "mfe-mastersearch"],
  ["report", "mfe-reporting"],
  ["access", "mfe-admin"],
];

for (const [key, directory] of remotes) {
  const registration = registry.modules.find(module => module.key === key);
  assert.equal(registration?.type, "federated", `${key} must be a federated registry entry`);
  assert.match(registration.manifestUrl, /\/manifest\.json$/, `${key} must point to a manifest`);
  const definition = JSON.parse(readFileSync(join(root, directory, "mfe.config.json"), "utf8"));
  assert.equal(definition.name, directory);
  assert.equal(definition.moduleKey, key);
  assert.equal(definition.basePath, registration.path);
  const dist = join(root, directory, "dist");
  const manifest = JSON.parse(readFileSync(join(dist, "manifest.json"), "utf8"));
  assert.match(manifest.entry, /^mount\.[A-Za-z0-9_-]+\.js$/);
  assert.equal(readdirSync(dist).filter(file => /^mount\.[A-Za-z0-9_-]+\.js$/.test(file)).length, 1,
    `${key} must have one self-contained mount bundle`);
  const bundle = readFileSync(join(dist, manifest.entry));
  const digest = createHash("sha384").update(bundle).digest("base64");
  assert.equal(manifest.integrity, `sha384-${digest}`, `${key} manifest integrity mismatch`);
  execFileSync(process.execPath, ["scripts/verify-contract.mjs"], { cwd: join(root, directory), stdio: "inherit" });
  console.log(`PASS ${key}: registry, mount contract, bundle and SHA-384 manifest`);
}

// Cases shares source/dependencies with the SPA but keeps an independent v1 artifact.
const cases = registry.modules.find(module => module.key === "cases");
assert.equal(cases?.type, "federated");
assert.equal(cases.manifestUrl, "/ui/cases/manifest.json");
const casesDefinition = JSON.parse(readFileSync(join(root, "mfe-cases/mfe.config.json"), "utf8"));
assert.equal(casesDefinition.name, "mfe-cases");
assert.equal(casesDefinition.basePath, cases.path);
execFileSync(process.execPath, ["mfe-cases/scripts/check-bundle.mjs"], {cwd:root,stdio:"inherit"});
console.log("PASS cases: shared-source build, registry, lifecycle and JS/CSS SHA-384");
