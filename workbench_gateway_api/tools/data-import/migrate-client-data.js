// Operator entry point shared by the workstation and Client 360.
require("dotenv").config({ path: process.env.WORKBENCH_ENV_FILE || require("node:path").resolve(__dirname, "../../.env.local") });
const { Client } = require("pg");
const { from: copyFrom, to: copyTo } = require("pg-copy-streams");
const { Readable } = require("node:stream");
const { pipeline } = require("node:stream/promises");
const { createHash, randomUUID } = require("node:crypto");
const { readFileSync } = require("node:fs");
const { join } = require("node:path");
const { jobIdentity, readCheckpoint, publishCheckpoint } = require("./gold-job-checkpoint");
const { roles, localGoldReader } = require("./role-names");
const { clientSettings, iamEnabled } = require("./database-auth");
const GOLD_INDEXES = require("./gold-indexes");
const { existsSync } = require("node:fs");
const packaged = join(__dirname, "gold-import.cjs");
const owner = existsSync(packaged) ? require(packaged) : require("../../../services/client360_service/processing/gold-import.cjs");
const { main, ...utilities } = owner({ Client, copyFrom, copyTo, Readable, pipeline, createHash, randomUUID,
  readFileSync, jobIdentity, readCheckpoint, publishCheckpoint, roles, localGoldReader, clientSettings, iamEnabled,
  GOLD_INDEXES, legacyPdpaSql: join(__dirname, "pdpa_postgres.sql") });
if (require.main === module) main().catch(error => {
  // SQL COPY errors can contain an entire personal-data row; never print detail.
  const code = /^[A-Z0-9_]{2,45}$/.test(error.code || "") ? error.code : "GOLD_IMPORT_FAILED";
  const stage = error.diagnosticStage || "Prepare publication";
  console.error(`${stage} failed (${code}).`);
  process.exitCode = 1;
});
module.exports = utilities;
