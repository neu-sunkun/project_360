const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { readFileSync } = require('node:fs');
const path = require('node:path');
const { parse } = require('dotenv');
const { Client } = require('pg');

const workspace = path.resolve(__dirname, '../../..');

function localUrl(value, database, role) {
  const url = new URL(value);
  if (!['postgres:', 'postgresql:'].includes(url.protocol) ||
      !['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname) || url.pathname !== `/${database}` ||
      (role && decodeURIComponent(url.username) !== role)) {
    throw new Error('Expected a local database and the dedicated CDB runner');
  }
  return url.toString();
}

async function emit(value) {
  if (!process.stdout.write(`${JSON.stringify(value)}\n`)) await once(process.stdout, 'drain');
}

async function stream(date) {
  const goldConfig = parse(readFileSync(path.join(workspace, 'workbench_gateway_api/.env.gold-refresh.local')));
  const cdbConfig = parse(readFileSync(path.join(workspace, '.local/cdb-daily.env')));
  const gold = new Client({ connectionString: localUrl(goldConfig.CLIENT_DATA_ADMIN_URL, 'gold'),
    application_name: 'cdb-outbound-gold-guard', options: '-c default_transaction_read_only=on',
    connectionTimeoutMillis: 10000, statement_timeout: 30000 });
  const cdb = new Client({ connectionString: localUrl(cdbConfig.CDB_PROCESSING_DATABASE_URL, 'cdb', 'cdb_batch_runner'),
    application_name: 'cdb-third-party-outbound', options: '-c default_transaction_read_only=on -c timezone=Asia/Singapore',
    connectionTimeoutMillis: 10000, statement_timeout: 300000 });
  let goldLost = false;
  gold.on('error', () => { goldLost = true; void cdb.end().catch(() => {}); });
  cdb.on('error', () => {});
  try {
    const sql = readFileSync(0, 'utf8').trim();
    await gold.connect();
    const { rows: [guard] } = await gold.query('SELECT pg_try_advisory_lock_shared(360,1) AS locked');
    if (!guard.locked) throw new Error('GOLD publication is busy');
    await cdb.connect();
    await cdb.query('BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
    await cdb.query("SELECT set_config('cdb.outbound_date',$1,true)", [date]);
    const { rows: [{ snapshot }] } = await cdb.query('SELECT cdb_daily.third_party_outbound_snapshot($1::date) AS snapshot', [date]);
    await cdb.query(`DECLARE cdb_export NO SCROLL CURSOR FOR ${sql}`);
    await emit({ snapshot });
    await emit({ start: 'third-party' });
    while (true) {
      const { rows } = await cdb.query('FETCH FORWARD 500 FROM cdb_export');
      if (!rows.length) break;
      for (const { row_data: row } of rows) await emit(row);
    }
    await cdb.query('COMMIT');
    if (goldLost) throw new Error('GOLD publication lock connection was lost');
    await emit({ end: 'third-party' });
  } finally { await Promise.allSettled([cdb.end(), gold.end()]); }
}

async function main([dateOrStream, streamDate]) {
  const streaming = dateOrStream === '--stream';
  const date = streaming ? streamDate : dateOrStream;
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date ?? '')) throw new Error('Provide a Singapore processing date');
  if (streaming) return stream(date);
  const child = spawn(process.execPath, [path.join(workspace, 'services/shared_services/batch-export/run.mjs'),
    path.join(workspace, 'database/cdb/daily-processing/outbound/definition.json'), date,
    path.join(workspace, 'Dropbox/outbound/CDB'), path.join(workspace, '.local/cdb-outbound'),
    '--', process.execPath, __filename, '--stream', date], { stdio: 'inherit', windowsHide: true });
  const [code] = await once(child, 'exit');
  process.exitCode = code ?? 1;
}

main(process.argv.slice(2)).catch(error => {
  const code = /^[A-Z0-9_]{1,32}$/.test(error.code ?? '') ? error.code : 'CDB_EXPORT_FAILED';
  console.error(`CDB Third Party export failed (${code}).`);
  process.exitCode = 1;
});
