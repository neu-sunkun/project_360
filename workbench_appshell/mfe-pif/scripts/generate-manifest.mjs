import { createHash } from "node:crypto";
import { readFileSync, writeFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../", import.meta.url));
const definition = JSON.parse(readFileSync(join(root, "mfe.config.json"), "utf8"));
const dist = join(root, "dist");
const entries = readdirSync(dist).filter(file => /^mount\.[A-Za-z0-9_-]+\.js$/.test(file));
if (entries.length !== 1) throw new Error("Expected exactly one self-contained MFE entry bundle");
if (definition.contractVersion !== 1) throw new Error("Unsupported MFE contract version");
const entry = entries[0];
const integrity = "sha384-" + createHash("sha384").update(readFileSync(join(dist, entry))).digest("base64");
const manifest = {
  version: process.env.PIF_UI_VERSION || new Date().toISOString(),
  entry,
  integrity,
  contractVersion: definition.contractVersion,
  moduleKey: definition.moduleKey,
  basePath: definition.basePath,
};
writeFileSync(join(dist, "manifest.json"), JSON.stringify(manifest, null, 2));
console.log("Wrote " + definition.name + " manifest (contract v1)");
