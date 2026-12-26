// Writes the module registry a deployed API serves (MODULES_CONFIG_PATH). The registry in src points federated modules
// at localhost dev servers; the deployed copy uses paths, /modules/<key>/, which the browser resolves against the shell's
// own origin, so the image holds no environment's address. It leaves out federated modules the shell's chart does not run.
//
// Usage: node deployed-registry.mjs <in> <out>, with MFE_KEYS (comma-separated module keys) set.
import { readFileSync, writeFileSync } from "node:fs";

const [input, output] = process.argv.slice(2);
const deployed = new Set((process.env.MFE_KEYS || "").split(",").map(key => key.trim()).filter(Boolean));
if (!deployed.size) throw new Error("MFE_KEYS is required");

const registry = JSON.parse(readFileSync(input, "utf8"));
const federated = registry.modules.filter(m => m.type === "federated").map(m => m.key);
const unknown = [...deployed].filter(key => !federated.includes(key));
if (unknown.length) throw new Error(`MFE_KEYS not in the registry's federated modules: ${unknown.join(", ")}`);

registry.modules = registry.modules
  .filter(m => m.type !== "federated" || deployed.has(m.key))
  .map(m => (m.type === "federated" ? { ...m, manifestUrl: `/modules/${m.key}/manifest.json` } : m));
writeFileSync(output, JSON.stringify(registry, null, 2));
console.log("module registry:", registry.modules.filter(m => m.type === "federated").map(m => m.manifestUrl).join(" "));
