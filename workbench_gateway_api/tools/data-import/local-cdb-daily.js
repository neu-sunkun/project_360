const fs = require("node:fs");
const path = require("node:path");
const { setTimeout: pause } = require("node:timers/promises");
const { parse } = require("dotenv");
const { Client } = require("pg");

const root = path.resolve(__dirname, "../..");
const successful = new Set(["APPLIED", "WITH_EXCEPTIONS", "ALREADY_PROCESSED", "DISABLED"]);
const transientConnectErrors = new Set([
  "CONNECTION_TIMEOUT", "CONNECTION_LOST", "ETIMEDOUT", "ECONNREFUSED", "ECONNRESET", "EPIPE", "EAI_AGAIN",
  "08000", "08001", "08006", "57P03", "53300",
]);

class RefreshError extends Error {
  constructor(code, message, details = {}) {
    super(message);
    this.code = code;
    this.details = details;
  }
}

function connection(value, database, user) {
  const url = new URL(value);
  if (!["localhost", "127.0.0.1", "[::1]"].includes(url.hostname) ||
      url.pathname !== `/${database}` || (user && decodeURIComponent(url.username) !== user)) {
    throw new RefreshError("UNEXPECTED_DATABASE", `Expected a loopback ${database} database and the configured runner role.`);
  }
  return url.toString();
}

function loadConfiguration(isPdpa) {
  const settingsFile = path.join(root, isPdpa ? "../.local/pdpa-daily.env" : "../.local/cdb-daily.env");
  if (!fs.existsSync(settingsFile)) return null;
  const gold = parse(fs.readFileSync(path.join(root, ".env.gold-refresh.local")));
  const batch = parse(fs.readFileSync(settingsFile));
  return {
    gold: connection(gold.CLIENT_DATA_ADMIN_URL, "gold"),
    batch: isPdpa
      ? connection(batch.PDPA_PROCESSING_DATABASE_URL, "inhousesystems", "pdpa_batch_runner")
      : connection(batch.CDB_PROCESSING_DATABASE_URL, "cdb", "cdb_batch_runner"),
  };
}

// PostgreSQL messages, statements, detail and context can contain client data.
// Only fixed descriptions, codes, and routine/constraint identifiers are logged.
const knownMessages = new Map([
  ["Connection terminated unexpectedly", ["CONNECTION_LOST", "The database connection closed unexpectedly."]],
  ["Connection terminated", ["CONNECTION_LOST", "The database connection closed."]],
  ["Client has encountered a connection error and is not queryable", ["CONNECTION_LOST", "A database connection error made the client unusable."]],
  ["Connection terminated due to connection timeout", ["CONNECTION_TIMEOUT", "Timed out opening the database connection."]],
  ["timeout expired", ["CONNECTION_TIMEOUT", "Timed out opening the database connection."]],
  ["Query read timeout", ["QUERY_READ_TIMEOUT", "The client timed out waiting for a query response."]],
  ["canceling statement due to statement timeout", ["STATEMENT_TIMEOUT", "PostgreSQL cancelled the query after the statement timeout."]],
  ["canceling statement due to lock timeout", ["LOCK_TIMEOUT", "PostgreSQL cancelled the query while waiting for a lock."]],
  ["The expected complete GOLD publication is required", ["GOLD_PUBLICATION_INVALID", "The pinned GOLD publication is incomplete or differs from the one visible to CDB."]],
  ["GOLD DATEPF or event publication is incomplete", ["GOLD_EVENT_INPUT_INCOMPLETE", "The DATEPF checkpoint or the published GOLD event inputs are incomplete."]],
]);

const knownCodes = new Map([
  ["ENOENT", "A required local file was not found."],
  ["EACCES", "Access to a required local file was denied."],
  ["ERR_INVALID_URL", "A database URL is missing or invalid."],
  ["ECONNREFUSED", "The local database refused the connection."],
  ["ECONNRESET", "The database connection was reset."],
  ["EPIPE", "The database connection closed while sending a request."],
  ["ETIMEDOUT", "The database connection timed out."],
  ["ENOTFOUND", "The database host could not be resolved."],
  ["28P01", "PostgreSQL rejected the configured database credentials."],
  ["28000", "PostgreSQL rejected the configured connection or role."],
  ["3D000", "The configured database does not exist."],
  ["42501", "The database role lacks a required privilege."],
  ["55P03", "PostgreSQL could not obtain a required lock."],
  ["40P01", "PostgreSQL detected a deadlock."],
  ["40001", "PostgreSQL detected a transaction serialization conflict."],
  ["57014", "PostgreSQL cancelled the query."],
  ["57P01", "PostgreSQL shut down the connection."],
  ["53300", "PostgreSQL ran out of available connections."],
  ["42P01", "A required database table or view does not exist."],
  ["42703", "A required database column does not exist."],
  ["42883", "A required database function or procedure does not exist."],
  ["23502", "A database column rejected a missing value."],
  ["23503", "A database relationship constraint rejected the change."],
  ["23505", "A database uniqueness constraint rejected the change."],
  ["23514", "A database check constraint rejected the change."],
]);

function describe(error) {
  if (error instanceof RefreshError) return { code: error.code, reason: error.message, ...error.details };
  const sourceCode = /^[A-Z0-9_]{1,32}$/.test(error?.code ?? "") ? error.code : undefined;
  const sqlState = error?.severity && /^[A-Z0-9]{5}$/.test(sourceCode ?? "") ? sourceCode : undefined;
  const known = knownMessages.get(error?.message);
  const reason = known?.[1] ?? knownCodes.get(sourceCode) ??
    (sqlState ? "PostgreSQL rejected the operation. See the SQLSTATE and routine context."
      : "The runner returned an unrecognised error. Check PostgreSQL and Windows logs at this timestamp.");
  const context = typeof error?.where === "string" ? error.where : "";
  const routines = Array.from(context.matchAll(
    /(?:^|\n)PL\/pgSQL function ((?:cdb_daily|pdpa_daily)\.[a-z_][a-z_0-9]*)\([^\n]*\) line (\d+) at /g
  ), match => `${match[1]}:${match[2]}`);
  return {
    code: known?.[0] ?? sourceCode ?? "UNEXPECTED_ERROR",
    reason,
    ...(sqlState && { sqlState }),
    ...(routines.length && { routines }),
    ...(/^[a-z_][a-z0-9_]{0,62}$/.test(error?.constraint ?? "") && { constraint: error.constraint }),
  };
}

async function publicationCoverage(gold, businessDate) {
  try {
    const { rows: [coverage] } = await gold.query(`
      SELECT EXISTS(SELECT 1 FROM gold.subs8_cliadd WHERE dateup>=to_char($1::date,'YYYYMMDD')) AS "CLIADD",
             EXISTS(SELECT 1 FROM gold.subs8_clichg WHERE dateup>=to_char($1::date,'YYYYMMDD')) AS "CLICHG",
             EXISTS(SELECT 1 FROM gold.subs8_clidel WHERE dateup>=to_char($1::date,'YYYYMMDD')) AS "CLIDEL"
    `, [businessDate]);
    return { missingFeeds: Object.keys(coverage).filter(feed => !coverage[feed]) };
  } catch (error) {
    return { coverageProbeError: describe(error) };
  }
}

async function runDailyRefresh({
  isPdpa = false,
  configuration = loadConfiguration,
  makeClient = settings => new Client(settings),
  wait = pause,
  write = (entry, failure) => (failure ? console.error : console.log)(JSON.stringify(entry)),
} = {}) {
  const stage = isPdpa ? "PDPA" : "CDB";
  const prefix = stage.toLowerCase();
  const runStarted = performance.now();
  let gold, db, guardFailure, databaseFailure, publication;
  let step, stepStarted, closing = false;
  function log(event, details = {}, failure = false) {
    write({
      timestamp: new Date().toISOString(), stage, step, event, elapsedMs: Math.round(performance.now() - stepStarted),
      ...(publication && { publication: publication.marker, goldRunId: publication.run_id, businessDate: publication.business_date }),
      ...details,
    }, failure);
  }
  async function runStep(name, action) {
    step = name;
    stepStarted = performance.now();
    log("started");
    if (guardFailure) throw guardFailure;
    const result = await action();
    log("completed");
    return result;
  }
  async function connect(settings, onError) {
    // Retry connection setup only. The batch procedure has its own transaction and receipts.
    for (let attempt = 1; ; attempt++) {
      if (guardFailure) throw guardFailure;
      const client = makeClient(settings);
      try {
        await client.connect();
      } catch (error) {
        await client.end().catch(() => {});
        const { code } = describe(error);
        if (attempt === 3 || !transientConnectErrors.has(code) || guardFailure) throw error;
        log("retrying_connection", { code, attempt });
        await wait(attempt * 1000);
        continue;
      }
      client.on("error", onError);
      return client;
    }
  }
  try {
    const config = await runStep("load_configuration", () => configuration(isPdpa));
    if (!config) {
      log("skipped", { reason: `${stage} daily processing is not configured.` });
      return 0;
    }
    gold = await runStep("connect_gold", () => connect({
      connectionString: config.gold, application_name: `${prefix}-daily-publication-guard`,
      connectionTimeoutMillis: 10000, options: "-c default_transaction_read_only=on", statement_timeout: 30000,
    }, error => {
      if (closing) return;
      guardFailure = error;
      log("connection_error", { connection: "GOLD publication guard", ...describe(error) }, true);
      void db?.end().catch(() => {});
    }));
    await runStep("lock_gold_publication", async () => {
      const { rows: [guard] } = await gold.query("SELECT pg_try_advisory_lock_shared(360,1) AS locked");
      if (!guard?.locked) throw new RefreshError("GOLD_BUSY", "Another process holds the GOLD publication lock.");
    });
    await runStep("read_gold_publication", async () => {
      const { rows: [current] } = await gold.query(`
        SELECT to_char(p.completed_at AT TIME ZONE 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"') AS marker,
               r.run_id::text, r.subs8_lbusdt::text AS business_date
        FROM app_meta.source_sync p
        LEFT JOIN LATERAL (
          SELECT run_id,subs8_lbusdt FROM gold_changes.runs
          WHERE source_completed_at=p.completed_at ORDER BY run_id DESC LIMIT 1
        ) r ON true
        WHERE p.source='gold'`);
      if (!current?.marker) throw new RefreshError("GOLD_PUBLICATION_MISSING", "GOLD has no successful publication marker.");
      publication = current;
    });
    const recovery = process.env.RECOVERY_MISSED_AT;
    if (recovery && publication.marker !== process.env.RECOVERY_GOLD_PUBLICATION) {
      throw new RefreshError("RECOVERY_PREVIEW_STALE", "Gold has changed since recovery was confirmed.");
    }
    db = await runStep(`connect_${prefix}`, () => connect({
      connectionString: config.batch, application_name: `${prefix}-daily-processing`,
      connectionTimeoutMillis: 10000, statement_timeout: 1800000, options: "-c lock_timeout=30000",
    }, error => {
      if (closing) return;
      databaseFailure = error;
      log("connection_error", { connection: stage, ...describe(error) }, true);
    }));
    const procedure = recovery ? `${prefix}_daily.recover_missed`
      : isPdpa ? "pdpa_daily.run_after_cdb" : "cdb_daily.run_after_gold";
    const status = await runStep(`execute_${procedure}`, async () => {
      const { rows: [result] } = recovery
        ? await db.query(`CALL ${procedure}($1::timestamptz,$2::timestamptz,NULL)`, [publication.marker, recovery])
        : await db.query(`CALL ${procedure}($1::timestamptz,NULL)`, [publication.marker]);
      if (guardFailure) throw guardFailure;
      if (result?.p_status === "SOURCE_COVERAGE_UNVERIFIED") {
        const details = !isPdpa && publication.business_date ? await publicationCoverage(gold, publication.business_date) : {};
        throw new RefreshError("SOURCE_COVERAGE_UNVERIFIED", "GOLD event coverage for the business date could not be verified.", details);
      }
      if (result?.p_status === "BUSY") {
        throw new RefreshError("BATCH_BUSY", "Another batch holds the processing lock.", { status: "BUSY" });
      }
      if (!successful.has(result?.p_status)) {
        throw new RefreshError("UNEXPECTED_STATUS", "The batch procedure did not return a recognised completion status.",
          { status: /^[A-Z_]{1,64}$/.test(result?.p_status ?? "") ? result.p_status : "NO_STATUS" });
      }
      return result.p_status;
    });
    log("result", { status, totalElapsedMs: Math.round(performance.now() - runStarted) });
    return 0;
  } catch (error) {
    let failure = describe(databaseFailure ?? error);
    if (guardFailure) failure = { code: "GOLD_GUARD_DISCONNECTED", reason: "The GOLD publication guard connection was lost.",
      cause: describe(guardFailure) };
    log("failed", { ...failure, totalElapsedMs: Math.round(performance.now() - runStarted) }, true);
    return 1;
  } finally {
    closing = true;
    await Promise.allSettled([db?.end(), gold?.end()]);
  }
}

if (require.main === module) {
  runDailyRefresh({ isPdpa: process.argv[2] === "--pdpa" }).then(code => { process.exitCode = code; });
}
module.exports = { runDailyRefresh };
