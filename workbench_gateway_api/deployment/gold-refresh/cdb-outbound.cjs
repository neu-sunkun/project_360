const {readFile}=require('node:fs/promises');
const path=require('node:path');
const {s3Store,publishOutbound}=require('./s3-outbound.cjs');

const failure=code=>Object.assign(new Error(code),{code});

function configuration(env) {
  const {CDB_S3_BUCKET:bucket,CDB_S3_REGION:region,CDB_S3_OUTBOUND_PREFIX:outbound}=env;
  if (!bucket && !region && !outbound) return null;
  if (!/^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$/.test(bucket ?? '') ||
      !/^[a-z]{2}(?:-[a-z0-9]+)+-\d+$/.test(region ?? '') || outbound!=='outbound/CDB') {
    throw failure('CDB_S3_CONFIG_INVALID');
  }
  return {bucket,region,outbound};
}

const sameSnapshot=(a,b)=>Boolean(a && b && a.gold_run_id===b.gold_run_id &&
  a.processing_date===b.processing_date && a.source_business_date===b.source_business_date &&
  a.cdb_completed_at===b.cdb_completed_at);

async function readSnapshot(target,date) {
  const {rows}=await target.query('SELECT cdb_daily.third_party_outbound_snapshot($1::date) AS snapshot',[date]);
  const snapshot=rows[0]?.snapshot;
  if (!snapshot?.gold_run_id || snapshot.processing_date!==date || !snapshot.source_business_date ||
      !snapshot.cdb_completed_at) throw failure('CDB_EXPORT_SNAPSHOT_INVALID');
  return snapshot;
}

async function* exportRecords(target,date,snapshot,sql) {
  await target.query('BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
  let committed=false;
  try {
    const actual=await readSnapshot(target,date);
    if (!sameSnapshot(actual,snapshot)) throw failure('CDB_EXPORT_SNAPSHOT_CHANGED');
    await target.query("SELECT set_config('cdb.outbound_date',$1,true)",[date]);
    await target.query(`DECLARE cdb_export NO SCROLL CURSOR FOR ${sql}`);
    yield {snapshot:actual};
    yield {start:'third-party'};
    for (;;) {
      const {rows}=await target.query('FETCH FORWARD 500 FROM cdb_export');
      if (!rows.length) break;
      for (const {row_data} of rows) yield row_data;
    }
    await target.query('COMMIT');
    committed=true;
    yield {end:'third-party'};
  } finally {
    if (!committed) await target.query('ROLLBACK').catch(()=>{});
  }
}

async function runOutbound({target,config,date,log,ensureCurrent,store,exporter,outboundDir=path.join(__dirname,'cdb-outbound')}) {
  const {rows}=await target.query("SELECT pg_try_advisory_lock(hashtextextended('cdb-s3-outbound',0)) AS locked");
  if (!rows[0]?.locked) throw failure('CDB_EXPORT_BUSY');
  try {
    const snapshot=await readSnapshot(target,date);
    ensureCurrent();
    const definition=JSON.parse(await readFile(path.join(outboundDir,'definition.json'),'utf8'));
    const batchExporter=exporter||await import('./batch-export/run.mjs');
    const sql=(await readFile(path.join(outboundDir,'export.sql'),'utf8')).trim();
    store=store||s3Store(config);
    await publishOutbound(store,{date,snapshot,outbound:config.outbound,log,ensureCurrent,
      sameSnapshot,stage:'CDB',records:()=>exportRecords(target,date,snapshot,sql),
      definition,exporter:batchExporter});
  } finally {
    store?.close?.();
    await target.query("SELECT pg_advisory_unlock(hashtextextended('cdb-s3-outbound',0))").catch(()=>{});
  }
}

module.exports={configuration,runOutbound};
