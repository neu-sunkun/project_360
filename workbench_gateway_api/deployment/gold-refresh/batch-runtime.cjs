const path=require('node:path');
const fs=require('node:fs');
const {createRequire}=require('node:module');
const {readCheckpoint}=require('../../tools/data-import/gold-job-checkpoint');
const {loginRole,roleName}=require('../../tools/data-import/role-names');
const {checkCredentials,clientSettings}=require('../../tools/data-import/database-auth');
const toolRequire=createRequire(path.resolve(__dirname,'../../tools/data-import/package.json'));

const batchUrls=['RWS_PROCESSING_DATABASE_URL','CDB_PROCESSING_DATABASE_URL','PDPA_PROCESSING_DATABASE_URL',
  'CDB_REFERENCE_DATABASE_URL','CLIENT360_COPY_DATABASE_URL','MASTERSEARCH_COPY_DATABASE_URL'];
const sourceTables=['dim_account','dim_customer','dim_dealer','dim_account_marketinfo','fact_client_add','fact_client_change','fact_client_delete'];
const subs8Feeds=['subs8_cliadd','subs8_clichg','subs8_clidel'];
const failure=code=>Object.assign(new Error(code),{code});
const knownFailures=new Map([
  ['AccessDenied','ACCESS_DENIED'],
  ['Query read timeout','QUERY_READ_TIMEOUT'],
  ['Connection terminated due to connection timeout','CONNECTION_TIMEOUT'],
  ['Connection terminated unexpectedly','CONNECTION_LOST'],
]);
const safeCode=error=>/^[A-Z0-9_]{2,45}$/.test(error?.code||'')?error.code:
  knownFailures.get(error?.name)??knownFailures.get(error?.message)??'JOB_FAILED';

// Each database has one login, <database>_role. With DATABASE_AUTH=iam the URL carries no password and every
// connection authenticates with an RDS IAM token; otherwise (local fixtures) the URL's password is required.
function databaseUrl(env,key,database) {
  if (!env[key] || !env.RDS_CA_FILE || !path.isAbsolute(env.RDS_CA_FILE)) throw new Error('Database configuration required');
  const value=new URL(env[key]);
  let credentials=true;
  try { checkCredentials(value,env); } catch { credentials=false; }
  if (!['postgres:','postgresql:'].includes(value.protocol) || value.pathname!==`/${database}` || !credentials ||
    value.searchParams.get('sslmode')!=='verify-full' || value.searchParams.get('sslrootcert')!==env.RDS_CA_FILE ||
    [...value.searchParams].length!==2 || [...value.searchParams.keys()].some(key=>!['sslmode','sslrootcert'].includes(key)) ||
    decodeURIComponent(value.username)!==loginRole(database,env)) throw new Error('Explicit database, login and verified TLS required');
  return env[key];
}

// Sets a session's privileges to one of its login's member roles (database/README.md).
async function useRole(client,canonical,env) {
  const name=roleName(canonical,env);
  if (!/^[a-z_][a-z0-9_]*$/.test(name)) throw new Error('Invalid role');
  await client.query(`SET ROLE "${name}"`);
}

function validatePublication(checkpoint) {
  if (!checkpoint || !['GOLD_COMPLETE','RWS_COMPLETE'].includes(checkpoint.stage) || !checkpoint.is_current ||
    !sourceTables.every(table=>Number.isSafeInteger(checkpoint.row_counts?.[table]) && checkpoint.row_counts[table]>=0 &&
      (!table.startsWith('dim_') || checkpoint.row_counts[table]>0))) throw failure('GOLD_NOT_READY');
  if (checkpoint.row_counts.subs8_datepf!==1 ||
      !subs8Feeds.every(name=>Number.isSafeInteger(checkpoint.row_counts[name]) && checkpoint.row_counts[name]>=0)) {
    throw failure('GOLD_SUBS8_NOT_READY');
  }
  if (checkpoint.row_counts.rws_subs8_contract!==1 ||
      !subs8Feeds.every(name=>Number.isSafeInteger(checkpoint.row_counts[`rws_${name}_day_rows`]) &&
        checkpoint.row_counts[`rws_${name}_day_rows`]>=0 &&
        checkpoint.row_counts[`rws_${name}_day_rows`]<=checkpoint.row_counts[name])) throw failure('GOLD_SUBS8_COUNTS_INVALID');
}

async function lockPublication(gold,job,ensureCurrent) {
  const lock=await gold.query('SELECT pg_try_advisory_lock_shared(360,1) AS locked');
  if (!lock.rows[0].locked) throw failure('GOLD_PUBLICATION_BUSY');
  ensureCurrent();
  const checkpoint=await readCheckpoint(gold,job);
  ensureCurrent();
  validatePublication(checkpoint);
  return checkpoint;
}

async function withGold(options,mode,config,processPublication) {
  if (!options.skipCaReadForTest) fs.readFileSync(options.env.RDS_CA_FILE);
  const createClient=options.createClient||(settings=>new (toolRequire('pg').Client)(settings));
  const log=options.log||console.log;
  const connectSettings=(url,settings)=>clientSettings(url,options.env,settings);
  const gold=createClient(connectSettings(config.goldUrl,{application_name:mode==='gold'?'gold-refresh-dispatch':`${mode}-gold-gate`,
    connectionTimeoutMillis:15000,statement_timeout:30000,
    options:mode==='gold'?'-c timezone=UTC':'-c timezone=UTC -c default_transaction_read_only=on'}));
  let disconnected=false,target,targetError;
  const others=[];
  const context={gold,log,stage:'connect Gold',
    ensureCurrent() { if (disconnected) throw failure('GOLD_GUARD_DISCONNECTED'); },
    async connectTarget(subsystem) {
      context.stage=`connect ${subsystem}`;
      target=createClient(connectSettings(config.targetUrl,{application_name:`${subsystem.toLowerCase()}-daily-processing`,
        connectionTimeoutMillis:15000,statement_timeout:1800000,query_timeout:1860000,
        options:'-c timezone=Asia/Singapore -c lock_timeout=30000'}));
      target.on('error',error=>{targetError=error;});
      await target.connect();
      context.ensureCurrent();
      return target;
    },
    // A read-only connection to another database (PDPA reads two CDB reference views).
    async connectReader(url,subsystem) {
      context.stage=`connect ${subsystem}`;
      const reader=createClient(connectSettings(url,{application_name:`${subsystem.toLowerCase()}-reference-read`,
        connectionTimeoutMillis:15000,statement_timeout:1800000,
        options:'-c timezone=UTC -c default_transaction_read_only=on'}));
      reader.on('error',error=>{targetError=error;});
      others.push(reader);
      await reader.connect();
      context.ensureCurrent();
      return reader;
    },
  };
  gold.on('error',()=>{disconnected=true;if (target) void target.end().catch(()=>{});});
  try {
    await gold.connect();
    context.stage='read Gold checkpoint';
    return await processPublication(context);
  } catch (error) {
    const cause=disconnected?failure('GOLD_GUARD_DISCONNECTED'):targetError||error;
    log(`${mode}: ${cause?.diagnosticStage??context.stage} failed (${safeCode(cause)}).`);
    throw cause;
  } finally {
    await Promise.allSettled([target?.end(),...others.map(client=>client.end()),gold.end()]);
  }
}

function reportFailure(error) {
  console.error(`Database Job failed (${safeCode(error)}); inspect stage logs/checkpoints securely.`);
  process.exitCode=1;
}

function launch(mode,run) {
  if (process.argv[2]!==mode) { reportFailure(failure('UNEXPECTED_JOB_MODE')); return; }
  run().catch(reportFailure);
}

module.exports={batchUrls,databaseUrl,useRole,failure,safeCode,validatePublication,lockPublication,withGold,reportFailure,launch};
