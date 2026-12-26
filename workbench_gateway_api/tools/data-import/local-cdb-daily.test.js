const assert = require("node:assert/strict");
const { EventEmitter } = require("node:events");
const test = require("node:test");
const { runDailyRefresh } = require("./local-cdb-daily");

const publication = { marker: "2026-12-07T02:06:11.558830Z", run_id: "31", business_date: "2026-12-04" };
const procedureStep = "execute_cdb_daily.run_after_gold";

function fakeClient(responses = []) {
  const client = new EventEmitter();
  client.connect = async () => {};
  client.end = async () => {};
  client.queries = [];
  client.query = async (sql, args) => {
    client.queries.push({ sql, args });
    const next = responses.shift();
    if (typeof next === "function") return next();
    if (next instanceof Error) throw next;
    return { rows: [next] };
  };
  return client;
}

async function scenario(gold, batch, options = {}) {
  const entries = [];
  const clients = [gold, batch].flat();
  const code = await runDailyRefresh({
    configuration: () => ({ gold: "gold fixture", batch: "batch fixture" }),
    makeClient: () => clients.shift(),
    wait: async () => {},
    write: (entry, stderr) => entries.push({ ...entry, stderr }),
    ...options,
  });
  return { code, entries, failure: entries.find(entry => entry.event === "failed") };
}

test("logs each step and pins the procedure to the publication with its microseconds", async () => {
  const gold = fakeClient([{ locked: true }, publication]);
  const batch = fakeClient([{ p_status: "APPLIED" }]);
  const { code, entries } = await scenario(gold, batch);
  assert.equal(code, 0);
  assert.deepEqual(entries.filter(entry => entry.event === "started").map(entry => entry.step),
    ["load_configuration", "connect_gold", "lock_gold_publication", "read_gold_publication", "connect_cdb", procedureStep]);
  assert.deepEqual(batch.queries[0].args, [publication.marker]);
  assert.equal(entries.at(-1).goldRunId, "31");
  assert.equal(entries.at(-1).businessDate, "2026-12-04");
  assert.equal(entries.at(-1).status, "APPLIED");
  assert.equal(entries.some(entry => entry.stderr), false);
});

test("identifies a client timeout with no SQLSTATE and the failing connection step", async () => {
  const gold = Array.from({ length: 3 }, () => {
    const client = fakeClient();
    client.connect = async () => { throw new Error("timeout expired"); };
    return client;
  });
  const batch = fakeClient();
  const { code, failure, entries } = await scenario(gold, batch);
  assert.equal(code, 1);
  assert.equal(failure.step, "connect_gold");
  assert.equal(failure.code, "CONNECTION_TIMEOUT");
  assert.equal(failure.stderr, true);
  assert.equal(batch.queries.length, 0);
  assert.deepEqual(entries.filter(entry => entry.event === "retrying_connection").map(entry => entry.attempt), [1, 2]);
});

test("retries transient PDPA connections before executing the batch once", async () => {
  const goldTimeout = fakeClient();
  goldTimeout.connect = async () => { throw new Error("timeout expired"); };
  const unavailableBatch = fakeClient();
  unavailableBatch.connect = async () => { throw Object.assign(new Error("starting up"), { code: "57P03" }); };
  const gold = fakeClient([{ locked: true }, publication]);
  const batch = fakeClient([{ p_status: "APPLIED" }]);
  const { code, entries } = await scenario([goldTimeout, gold], [unavailableBatch, batch], { isPdpa: true });
  assert.equal(code, 0);
  assert.deepEqual(entries.filter(entry => entry.event === "retrying_connection").map(entry => entry.step),
    ["connect_gold", "connect_pdpa"]);
  assert.equal(batch.queries.length, 1);
  assert.match(batch.queries[0].sql, /CALL pdpa_daily\.run_after_cdb/);
  assert.deepEqual(batch.queries[0].args, [publication.marker]);
});

test("does not retry rejected credentials or a batch that has started", async () => {
  const rejected = fakeClient();
  rejected.connect = async () => { throw Object.assign(new Error("credentials rejected"), { code: "28P01" }); };
  const badLogin = await scenario(rejected, fakeClient());
  assert.equal(badLogin.failure.code, "28P01");
  assert.equal(badLogin.entries.some(entry => entry.event === "retrying_connection"), false);

  const batch = fakeClient([new Error("Connection terminated unexpectedly")]);
  const lost = await scenario(fakeClient([{ locked: true }, publication]), batch);
  assert.equal(lost.failure.code, "CONNECTION_LOST");
  assert.equal(batch.queries.length, 1);
  assert.equal(lost.entries.some(entry => entry.event === "retrying_connection"), false);
});

test("distinguishes a busy publication lock from a missing publication", async () => {
  const busy = await scenario(fakeClient([{ locked: false }]), fakeClient());
  assert.equal(busy.failure.code, "GOLD_BUSY");
  assert.equal(busy.failure.step, "lock_gold_publication");
  const missing = await scenario(fakeClient([{ locked: true }]), fakeClient());
  assert.equal(missing.failure.code, "GOLD_PUBLICATION_MISSING");
  assert.equal(missing.failure.step, "read_gold_publication");
});

test("reports SQLSTATE and routine lines while excluding the raw error and SQL", async () => {
  const error = Object.assign(new Error("sensitive client value"), { code: "23505", severity: "ERROR",
    constraint: "example_unique_key", detail: "sensitive details",
    where: 'SQL statement "sensitive SQL"\nPL/pgSQL function cdb_daily.capture_sources(cdb_daily.batch) line 9 at SQL statement\nPL/pgSQL function cdb_daily.run_after_gold(timestamp with time zone,text) line 38 at CALL' });
  const { code, failure, entries } = await scenario(fakeClient([{ locked: true }, publication]), fakeClient([error]));
  assert.equal(code, 1);
  assert.equal(failure.step, procedureStep);
  assert.equal(failure.sqlState, "23505");
  assert.equal(failure.constraint, "example_unique_key");
  assert.deepEqual(failure.routines, ["cdb_daily.capture_sources:9", "cdb_daily.run_after_gold:38"]);
  assert.equal(JSON.stringify(entries).includes("sensitive"), false);
});

test("names the missing source feeds and preserves the failure exit code", async () => {
  const gold = fakeClient([{ locked: true }, publication, { CLIADD: false, CLICHG: true, CLIDEL: false }]);
  const { code, failure } = await scenario(gold, fakeClient([{ p_status: "SOURCE_COVERAGE_UNVERIFIED" }]));
  assert.equal(code, 1);
  assert.equal(failure.code, "SOURCE_COVERAGE_UNVERIFIED");
  assert.deepEqual(failure.missingFeeds, ["CLIADD", "CLIDEL"]);
  assert.deepEqual(gold.queries.at(-1).args, [publication.business_date]);
});

test("attributes the lost GOLD guard to the connection even when CDB is executing", async () => {
  const gold = fakeClient([{ locked: true }, publication]);
  const batch = fakeClient([() => {
    gold.emit("error", new Error("Connection terminated unexpectedly"));
    throw new Error("Connection terminated");
  }]);
  const { code, failure, entries } = await scenario(gold, batch);
  assert.equal(code, 1);
  assert.equal(failure.step, procedureStep);
  assert.equal(failure.code, "GOLD_GUARD_DISCONNECTED");
  assert.equal(failure.cause.code, "CONNECTION_LOST");
  assert.equal(entries.find(entry => entry.event === "connection_error").connection, "GOLD publication guard");
});

test("keeps the PDPA procedure and busy status distinct", async () => {
  const { code, failure } = await scenario(fakeClient([{ locked: true }, publication]), fakeClient([{ p_status: "BUSY" }]), { isPdpa: true });
  assert.equal(code, 1);
  assert.equal(failure.stage, "PDPA");
  assert.equal(failure.step, "execute_pdpa_daily.run_after_cdb");
  assert.equal(failure.code, "BATCH_BUSY");
});
