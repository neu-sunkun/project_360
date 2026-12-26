// Copies a built UAM Portal bundle into vendor/ and records where it came from.
// Usage, from mfe-uam/:
//   npm run vendor:sync -- "<UAM repo>/UAM Customer Micro Frontend/dist/uam.js"
// Build it first in the UAM repository with `npm run build`.
import { createHash } from "node:crypto";
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const source = process.argv[2];
if (!source) {
  console.error("Usage: npm run vendor:sync -- <path to UAM Customer Micro Frontend/dist/uam.js>");
  process.exit(1);
}
const from = resolve(source);
const bytes = readFileSync(from);
if (!bytes.includes("uam-customer-portal")) throw new Error(from + " does not define <uam-customer-portal>.");

function git(...args) {
  try { return execFileSync("git", ["-C", dirname(from), ...args], { encoding: "utf8" }).trim(); }
  catch { return null; }
}
const commit = git("rev-parse", "HEAD");
// dist/ is ignored in the UAM repository, so this reports uncommitted front-end source only.
const status = commit === null ? null : git("status", "--porcelain", "--", "..");

const root = fileURLToPath(new URL("../", import.meta.url));
writeFileSync(join(root, "vendor/uam.js"), bytes);
const record = {
  sourceCommit: commit,
  sourceTreeDirty: status === null ? null : status !== "",
  sha384: "sha384-" + createHash("sha384").update(bytes).digest("base64"),
  syncedAt: new Date().toISOString(),
};
writeFileSync(join(root, "vendor/uam.source.json"), JSON.stringify(record, null, 2) + "\n");
console.log("Synced vendor/uam.js from " + (commit ?? "an unknown commit") + (record.sourceTreeDirty ? " (dirty source tree)" : ""));
