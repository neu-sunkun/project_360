// Local scheduled entry point. Never targets RDS or invokes setup/PDPA actions.
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const { localGoldReader } = require('./role-names');
const invocationStartedAt = new Date().toISOString();
const refreshLogName = () => `refresh-${invocationStartedAt.replace(/[:.]/g, '-')}-${process.pid}.log`;
let preflightStage = 'Load Gold configuration';

async function main() {
  const checkOnly = process.argv.length === 3 && process.argv[2] === '--check';
  if (process.argv.length > 2 && !checkOnly) throw new Error('arguments');
  const root = path.resolve(__dirname, '../..');
  const configPath = path.join(root, '.env.gold-refresh.local');
  const config = require('dotenv').parse(fs.readFileSync(configPath));
  for (const key of ['CLIENT_DATA_ADMIN_URL', 'REDSHIFT_HOST', 'REDSHIFT_DATABASE', 'REDSHIFT_USERNAME', 'REDSHIFT_PASSWORD']) {
    if (!config[key]) throw new Error('configuration');
  }
  const reader = localGoldReader(config.CLIENT_DATA_ADMIN_URL);
  if (config.REDSHIFT_SSL !== 'true') throw new Error('source-tls-required');
  require.resolve('pg-copy-streams');
  const { Client } = require('pg');
  const target = new Client({ connectionString: config.CLIENT_DATA_ADMIN_URL, connectionTimeoutMillis: 10000,
    statement_timeout: 15000, options: '-c default_transaction_read_only=on' });
  const source = new Client({ host: config.REDSHIFT_HOST, port: Number(config.REDSHIFT_PORT || 5439),
    database: config.REDSHIFT_DATABASE, user: config.REDSHIFT_USERNAME, password: config.REDSHIFT_PASSWORD,
    connectionTimeoutMillis: 10000, query_timeout: 15000,
    // Match the existing importer. Certificate-verification hardening is separate.
    ssl: { rejectUnauthorized: false } });
  try {
    preflightStage = 'Connect to local Gold';
    await target.connect();
    preflightStage = 'Check local Gold metadata';
    const result = await target.query("SELECT completed_at FROM app_meta.source_sync WHERE source='gold'");
    if (result.rows.length !== 1) throw new Error('gold-metadata-required');
    const { rows: [role] } = await target.query('SELECT EXISTS (SELECT 1 FROM pg_roles WHERE rolname=$1) AS present', [reader]);
    if (!role.present) {
      throw Object.assign(new Error('Local Gold reader role is required'), { code: 'LOCAL_GOLD_READER_MISSING' });
    }
    preflightStage = 'Connect to Redshift';
    await source.connect();
    await source.query('SELECT 1');
    console.log(`Read-only preflight passed: local Gold and Redshift authenticated; ${reader} and importer dependencies available.`);
    console.log(`Last successful gold refresh: ${result.rows[0].completed_at.toISOString()}`);
  } finally {
    await Promise.allSettled([target.end(), source.end()]);
  }
  if (checkOnly) return;

  const logDirectory = path.join(root, '.local/gold-refresh-logs');
  fs.mkdirSync(logDirectory, { recursive: true });
  const startedAt = new Date().toISOString();
  const logPath = path.join(logDirectory, refreshLogName());
  const fd = fs.openSync(logPath, 'a');
  let result;
  try {
    fs.writeSync(fd, `Gold refresh started ${startedAt}\n`);
    // Fixed action; no shell expansion or credentials in command-line arguments.
    result = spawnSync(process.execPath, [path.join(__dirname, 'migrate-client-data.js'), '--gold-local'], {
      cwd: __dirname,
      env: { ...process.env, ...config, WORKBENCH_ENV_FILE: configPath },
      stdio: ['ignore', fd, fd],
      timeout: 7200000,
      windowsHide: true,
    });
    const success = !result.error && result.status === 0;
    if (result.error?.code === 'ETIMEDOUT') fs.writeSync(fd, 'Run Gold importer failed (PROCESS_TIMEOUT).\n');
    fs.writeSync(fd, `Gold refresh ${success ? 'succeeded' : 'failed'} ${new Date().toISOString()}\n`);
    const status = { startedAt, finishedAt: new Date().toISOString(), success,
      exitCode: result.status, timedOut: result.error?.code === 'ETIMEDOUT', logPath };
    const tempStatus = path.join(logDirectory, `latest-${process.pid}.tmp`);
    fs.writeFileSync(tempStatus, JSON.stringify(status, null, 2));
    fs.renameSync(tempStatus, path.join(logDirectory, 'latest.json'));
    console.log(`Refresh ${success ? 'succeeded' : 'failed'}; log: ${logPath}`);
    if (!success) process.exitCode = 1;
  } finally { fs.closeSync(fd); }
}

main().catch(error => {
  // Never emit connection strings, passwords, SQL error details or source rows.
  const code = /^[A-Z0-9_]+$/.test(error.code || '') ? error.code : 'PREFLIGHT_FAILED';
  const message = `${preflightStage} failed (${code}).`;
  console.error(message);
  try {
    const directory = path.resolve(__dirname, '../../.local/gold-refresh-logs');
    fs.mkdirSync(directory, { recursive: true });
    fs.appendFileSync(path.join(directory, 'failures.log'), `${new Date().toISOString()} ${message}\n`);
    if (process.argv.length === 2) fs.appendFileSync(path.join(directory, refreshLogName()), `${message}\nGold refresh failed\n`);
  } catch { /* Preserve the original failure exit code even when log storage fails. */ }
  process.exitCode = 1;
});
