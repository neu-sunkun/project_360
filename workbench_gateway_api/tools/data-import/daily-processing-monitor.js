const fs = require("node:fs/promises");
const path = require("node:path");
const { createHash } = require("node:crypto");
const { createServer } = require("node:net");
const { execFile, spawn } = require("node:child_process");
const { promisify } = require("node:util");
const { parse } = require("dotenv");
const { Client } = require("pg");

const root = path.resolve(__dirname, "../..");
const data = path.join(root, ".local/daily-processing");
const inbox = path.join(data, "requests");
const output = path.join(data, "status");
const logs = path.join(root, ".local/gold-refresh-logs");
const activity = path.join(logs, "activity");
const shell = path.join(process.env.SystemRoot || "C:/Windows", "System32/WindowsPowerShell/v1.0/powershell.exe");
const execute = promisify(execFile);
const jobKeys = ["gold", "rws", "cdb", "pdpa"];
const uuid = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;
const code = /^[A-Z0-9_]{3,45}$/;
const success = new Set(["APPLIED", "WITH_EXCEPTIONS", "ALREADY_PROCESSED", "PUBLISHED", "ALREADY_PUBLISHED"]);
const failure = new Set(["FAILED", "DISABLED", "BUSY", "SOURCE_COVERAGE_UNVERIFIED", "NEWER_CONSENT_REVIEW_REQUIRED"]);
const exactPublication = column => `to_char(${column} AT TIME ZONE 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"') as verified_publication`;
const latestQueries = {
  gold: ["gold", `select completed_at, completed_at as publication, ${exactPublication('completed_at')}
    from app_meta.source_sync s where source='gold' and exists (select from gold_changes.runs r
      where r.source_completed_at=s.completed_at and r.subs8_lbusdt is not null and r.projection_version=2)`],
  rws: ["inhousesystems", "select applied_at as completed_at, source_completed_at as publication, status from rws_processing.daily_status where applied_at is not null and reversed_at is null and rule_version='subs8-v1' and status in ('APPLIED','WITH_EXCEPTIONS') order by applied_at desc limit 1"],
  cdb: ["cdb", `select completed_at,publication,${exactPublication('publication')} from cdb_daily.batch where completed_at is not null order by completed_at desc limit 1`],
  pdpa: ["inhousesystems", `select completed_at,publication,${exactPublication('publication')} from pdpa_daily.batch where restored_at is null and completed_at is not null order by completed_at desc limit 1`],
  mastersearch: ["mastersearch", "select completed_at,completed_at as publication from app_meta.source_sync where source='gold'"],
  directory: ["entra_access", "select last_successful_sync_at as completed_at, last_successful_sync_at between now()-max_directory_age and now() as fresh from rbac.sync_state where is_active order by last_successful_sync_at asc nulls first limit 1"],
};
let child = null;
let stopping = false;
let metadata = [];
let scheduler = {};
let checkedAt = 0;

async function readJson(file) {
  try {
    const stat = await fs.lstat(file);
    if (!stat.isFile() || stat.size > 16000) return null;
    return JSON.parse((await fs.readFile(file, "utf8")).replace(/^\uFEFF/, ""));
  } catch (error) {
    if (error.code === "ENOENT" || error instanceof SyntaxError) return null;
    throw error;
  }
}

async function list(directory) {
  try { return await fs.readdir(directory); }
  catch (error) { if (error.code !== "ENOENT") throw error; return []; }
}

async function writeSnapshot(snapshot) {
  const file = path.join(output, "snapshot.json");
  const temporary = file + ".tmp";
  await fs.writeFile(temporary, JSON.stringify(snapshot), "utf8");
  await fs.rename(temporary, file);
}

async function readStatus() {
  const [operator, task] = await Promise.all([
    fs.readFile(path.join(root, ".env.gold-refresh.local"), "utf8").catch(() => ""),
    execute(shell, ["-NoProfile", "-NonInteractive", "-Command",
      "$t=Get-ScheduledTask -TaskName 'Workbench Gold Refresh (Local)' -TaskPath '\\' -ErrorAction Stop; " +
      "$i=$t|Get-ScheduledTaskInfo; [pscustomobject]@{running=($t.State -eq 'Running'); enabled=($t.State -ne 'Disabled'); " +
      "lastRun=$i.LastRunTime.ToUniversalTime().ToString('o'); nextRun=$i.NextRunTime.ToUniversalTime().ToString('o')}|ConvertTo-Json -Compress"],
    { windowsHide: true, timeout: 8000 }).then(result => JSON.parse(result.stdout)).catch(() => ({})),
  ]);
  let source;
  try {
    source = new URL(parse(operator).CLIENT_DATA_ADMIN_URL);
    if (!["localhost", "127.0.0.1", "[::1]"].includes(source.hostname) || source.pathname !== "/gold") source = null;
  } catch { source = null; }
  metadata = await Promise.all(Object.entries(latestQueries).map(async ([id, [database, query]]) => {
    if (!source) return { id, available: false };
    const target = new URL(source);
    target.pathname = "/" + database;
    const db = new Client({ connectionString: target.toString(), connectionTimeoutMillis: 2500,
      query_timeout: 4500, application_name: "workbench-daily-processing-monitor" });
    try {
      await db.connect();
      await db.query("set default_transaction_read_only=on; set statement_timeout='4s'");
      const row = (await db.query(query)).rows[0] || {};
      return { id, available: true, completedAt: row.completed_at || null, verifiedPublication: row.verified_publication || null,
        publication: row.publication || null, fresh: row.fresh, status: row.status };
    } catch { return { id, available: false }; }
    finally { await db.end().catch(() => {}); }
  }));
  scheduler = task;
  checkedAt = Date.now();
}

async function tail(file) {
  const handle = await fs.open(file, "r").catch(() => null);
  if (!handle) return "";
  try {
    const end = (await handle.stat()).size;
    const buffer = Buffer.alloc(Math.min(end, 12000));
    await handle.read(buffer, 0, buffer.length, end - buffer.length);
    return buffer.toString("utf8");
  } finally { await handle.close(); }
}

const goldDiagnosticStages = new Set([
  "Load Gold configuration", "Connect to local Gold", "Check local Gold metadata", "Connect to Redshift",
  "Connect to target database", "Prepare publication", "Copy and validate source data", "Write publication tables",
  "Validate Gold business date", "Commit source snapshot", "Build database indexes",
  "Record publication checkpoint", "Grant reader access", "Commit publication", "Run Gold importer",
]);
const localBatchSteps = new Map([
  ["load_configuration", "Load processing configuration"], ["connect_gold", "Connect to Gold"],
  ["lock_gold_publication", "Lock Gold publication"], ["read_gold_publication", "Read Gold publication"],
  ["connect_cdb", "Connect to CDB"], ["connect_pdpa", "Connect to PDPA"],
  ["execute_cdb_daily.run_after_gold", "Run CDB database batch"], ["execute_pdpa_daily.run_after_cdb", "Run PDPA database batch"],
  ["execute_cdb_daily.recover_missed", "Recover CDB processing"], ["execute_pdpa_daily.recover_missed", "Recover PDPA processing"],
]);

// Return only fixed messages and validated diagnostic codes, never raw paths, SQL or client data.
function diagnostics(value) {
  const lines = new Set();
  for (const line of value.split(/\r?\n/)) {
    try {
      const message = JSON.parse(line.replace(/^\uFEFF/, ""));
      const stage = localBatchSteps.get(message.step);
      if (stage && ["failed", "connection_error"].includes(message.event) && code.test(message.code || "")) {
        lines.add(`${stage} failed (${message.code}).`);
      }
      for (const key of ["code", "sqlState", "status", "p_status"]) {
        if (code.test(message[key] || "")) lines.add(key + " " + message[key]);
      }
      if (Number.isInteger(message.exitCode)) lines.add("Exit code " + message.exitCode);
      for (const routine of Array.isArray(message.routines) ? message.routines : []) {
        if (/^(cdb_daily|pdpa_daily)\.[a-z0-9_]+:[0-9]+$/.test(routine)) lines.add("Database routine " + routine);
      }
    } catch { /* Text from the legacy runners is matched below. */ }
    const phase = line.trim().match(/^([A-Za-z][A-Za-z0-9 /-]{0,79}) failed \(([A-Z0-9_]{3,45})\)\.$/);
    if (phase && goldDiagnosticStages.has(phase[1])) {
      lines.add(phase[0]);
      continue;
    }
    const known = line.match(/(?:failed|error|status)\s*\(([A-Z0-9_]{3,45})\)|\b(SQLSTATE)\s+([A-Z0-9]{5})|\b(NO_FILE|WITH_EXCEPTIONS|ALREADY_IMPORTED|ALREADY_PUBLISHED|FILE_CHANGED|SOURCE_COVERAGE_UNVERIFIED)\b/i);
    const marker = known?.[1] || known?.[3] || known?.[4];
    if (marker && code.test(marker)) lines.add(marker);
  }
  return [...lines].slice(-24);
}

const legacyName = /^(refresh|rws|cdb|cdb-outbound|pdpa)-(\d{4}-\d{2}-\d{2}T\d{2}-\d{2}-\d{2}-\d{3}Z)-\d+\.log$/;

async function collectRuns() {
  const names = (await list(logs)).filter(name => legacyName.test(name)).sort().reverse();
  const recent = (await list(activity)).filter(name => uuid.test(name.slice(0, -5)) && name.endsWith(".json"));
  const recorded = (await Promise.all(recent.map(name => readJson(path.join(activity, name)))))
    .filter(run => run && uuid.test(run.id) && jobKeys.includes(run.job) && Number.isFinite(Date.parse(run.startedAt)));
  const groups = Object.fromEntries(jobKeys.map(key => [key, []]));
  for (const key of jobKeys) {
    const tracked = recorded.filter(run => run.job === key).sort((a,b) => Date.parse(b.startedAt)-Date.parse(a.startedAt)).slice(0, 8);
    const stageLogs = names.filter(name => {
      const stage = legacyName.exec(name)[1];
      return stage === (key === "gold" ? "refresh" : key) || key === "cdb" && stage === "cdb-outbound";
    });
    const legacy = stageLogs.slice(0, 7).map(name => {
      const timestamp = legacyName.exec(name)[2].replace(/T(\d\d)-(\d\d)-(\d\d)-(\d\d\d)Z/, "T$1:$2:$3.$4Z");
      return { id: name.slice(0,-4), startedAt: timestamp, job: key, legacy: true, name };
    });
    const runs = [...tracked, ...legacy.filter(item => !tracked.some(run => matchesTime(item.startedAt, run)))]
      .sort((a,b) => Date.parse(b.startedAt)-Date.parse(a.startedAt)).slice(0, 8);
    groups[key] = await Promise.all(runs.map(async run => {
      const associated = run.name ? [run.name] : stageLogs.filter(name => {
        const timestamp = legacyName.exec(name)[2].replace(/T(\d\d)-(\d\d)-(\d\d)-(\d\d\d)Z/, "T$1:$2:$3.$4Z");
        return matchesTime(timestamp, run);
      }).slice(0, 4);
      const raw = (await Promise.all(associated.flatMap(name => {
        const file = path.join(logs, name);
        return [tail(file), tail(file + ".stderr"), tail(file.replace(/\.log$/, ".stderr.log"))];
      }))).join("\n");
      let status = run.status;
      if (run.legacy) {
        const states = [...raw.matchAll(/"(?:p_)?status"\s*:\s*"([A-Z_]+)"|\b(?:RWS|CDB|PDPA)\s+(APPLIED|WITH_EXCEPTIONS|ALREADY_PROCESSED|FAILED|DISABLED)|Gold refresh (succeeded|failed)/g)]
          .map(match => match[1] || match[2] || match[3]);
        status = states.some(state => failure.has(state) || state === "failed") || /"event"\s*:\s*"failed"/.test(raw)
          ? "failed" : states.some(state => success.has(state) || state === "succeeded") || /\bWITH_EXCEPTIONS\b/.test(raw) ? "succeeded" : "unknown";
      }
      if (status === "running" && !scheduler.running && !child && Date.now() - Date.parse(run.startedAt) > 60000) status = "interrupted";
      if (status === "succeeded" && /\bWITH_EXCEPTIONS\b/.test(raw)) status = "warning";
      if (status === "succeeded" && /\bDISABLED\b/.test(raw)) status = "disabled";
      const log = diagnostics(raw);
      if (Number.isInteger(run.exitCode)) log.unshift("Exit code " + run.exitCode);
      return { id: run.id, startedAt: run.startedAt, finishedAt: run.finishedAt || null,
        origin: run.recoveryOf ? "Recovery" : run.requestId ? "Manual" : "Scheduled", status, log: [...new Set(log)] };
    }));
  }
  return groups;
}

function matchesTime(timestamp, run) {
  const time = Date.parse(timestamp);
  return time >= Date.parse(run.startedAt) - 1000 &&
    time <= (Date.parse(run.finishedAt) || Date.now()) + 1000;
}

async function claimRequest() {
  if (child || scheduler.running || !scheduler.enabled) return;
  const names = (await list(inbox)).filter(name => name.endsWith(".json") && uuid.test(name.slice(0,-5)));
  for (const name of names) {
    const file = path.join(inbox, name);
    const request = await readJson(file);
    const recovery = request?.recovery;
    const validRecovery = !recovery || (/^[a-zA-Z0-9][a-zA-Z0-9.-]{0,100}$/.test(recovery.run) &&
      Number.isFinite(Date.parse(recovery.missedAt)) && Number.isFinite(Date.parse(recovery.publication)));
    if (!request || request.id + ".json" !== name || !jobKeys.includes(request.job) || !validRecovery ||
        !Number.isFinite(Date.parse(request.requestedAt))) {
      await fs.unlink(file);
      continue;
    }
    const startedAt = new Date().toISOString();
    if (Math.abs(Date.now() - Date.parse(request.requestedAt)) > 90000) {
      await fs.mkdir(activity, { recursive: true });
      await fs.writeFile(path.join(activity, request.id + ".json"), JSON.stringify({
        id: request.id, job: request.job, requestId: request.id, startedAt, finishedAt: startedAt, status: "expired",
      }));
      await fs.unlink(file);
      continue;
    }
    const claimed = path.join(inbox, request.id + ".running");
    await fs.rename(file, claimed);
    child = { id: request.id, job: request.job, startedAt, recoveryOf: recovery?.run };
    const env = { ...process.env };
    delete env.RECOVERY_MISSED_AT;
    delete env.RECOVERY_GOLD_PUBLICATION;
    delete env.RECOVERY_ORIGINAL_RUN;
    if (recovery) {
      env.RECOVERY_MISSED_AT = recovery.missedAt;
      env.RECOVERY_GOLD_PUBLICATION = recovery.publication;
      env.RECOVERY_ORIGINAL_RUN = recovery.run;
    }
    const runner = spawn(shell, ["-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
      "-File", path.join(root, "scripts/Invoke-LocalGoldRefresh.ps1"), "-NodePath", process.execPath,
      "-Job", request.job, "-RequestId", request.id], { env, windowsHide: true, stdio: "ignore", shell: false });
    const finish = async exitCode => {
      try {
        // If the chain lock was busy, no stage record was created. Retain an explicit failure.
        const known = (await Promise.all((await list(activity)).filter(file => uuid.test(file.slice(0,-5)))
          .map(file => readJson(path.join(activity, file))))).some(run => run?.requestId === request.id);
        if (!known) {
          await fs.mkdir(activity, { recursive: true });
          await fs.writeFile(path.join(activity, request.id + ".json"), JSON.stringify({
            ...child, requestId: request.id, finishedAt: new Date().toISOString(),
            status: exitCode === 0 ? "succeeded" : "failed", exitCode,
          }));
        }
      } finally {
        await fs.unlink(claimed).catch(() => {});
        child = null;
        checkedAt = 0;
      }
    };
    runner.once("error", () => finish(1).catch(() => {}));
    runner.once("exit", exitCode => finish(exitCode).catch(() => {}));
    break;
  }
}

// Windows releases the pipe when the process exits, including a forced stop.
// Key it by the actual workspace so only one instance can publish or claim work.
async function acquireMonitor(directory) {
  const canonical = (await fs.realpath(directory)).toLowerCase();
  const identity = createHash("sha256").update(canonical).digest("hex");
  const server = createServer(peer => peer.destroy());
  return new Promise((resolve, reject) => {
    server.once("error", error => {
      if (error.code === "EADDRINUSE") resolve(null);
      else reject(error);
    });
    server.listen(`\\\\.\\pipe\\workbench-daily-processing-${identity}`, () => resolve(server));
  });
}

async function loop() {
  await fs.mkdir(output, { recursive: true });
  await fs.mkdir(inbox, { recursive: true });
  const guard = await acquireMonitor(data);
  if (!guard) return;
  try {
    await fs.writeFile(path.join(data, "monitor.pid"), String(process.pid));
    for (;;) {
      try {
        if (Date.now() - checkedAt > 30000) await readStatus();
        if (!stopping && !process.argv.includes("--once")) await claimRequest();
        await writeSnapshot({ checkedAt: new Date(checkedAt).toISOString(), scheduler,
          activeJob: child?.job || null, runs: await collectRuns(), metadata });
      } catch { /* Keep the last good snapshot. Its timestamp will mark it unavailable. */ }
      if ((stopping && !child) || process.argv.includes("--once")) break;
      await new Promise(resolve => setTimeout(resolve, 3500));
    }
  } finally {
    guard.close();
  }
}
if (require.main === module) {
  process.on("SIGINT", () => { stopping = true; });
  process.on("SIGTERM", () => { stopping = true; });
  loop().catch(() => { process.exitCode = 1; });
}
module.exports = { acquireMonitor, diagnostics, matchesTime };
