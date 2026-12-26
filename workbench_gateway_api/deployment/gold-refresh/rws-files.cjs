const {createHash}=require('node:crypto');
const {readFile}=require('node:fs/promises');
const {s3Store,publishOutbound}=require('./s3-outbound.cjs');
const path=require('node:path');
const {createRequire}=require('node:module');
const toolRequire=createRequire(path.resolve(__dirname,'../../tools/data-import/package.json'));

const failure=code=>Object.assign(new Error(code),{code});
const maxInputBytes=16*1024*1024;

function configuration(env) {
  const {RWS_S3_BUCKET:bucket,RWS_S3_REGION:region,RWS_S3_INBOUND_PREFIX:inbound,RWS_S3_OUTBOUND_PREFIX:outbound}=env;
  if (typeof bucket!=='string' || !/^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$/.test(bucket) ||
      typeof region!=='string' || !/^[a-z]{2}(?:-[a-z0-9]+)+-\d+$/.test(region) ||
      inbound!=='inbound/RWS' || outbound!=='outbound/RWS') throw failure('RWS_S3_CONFIG_REQUIRED');
  return {bucket,region,inbound,outbound};
}

async function parseInbound(object) {
  try {
    if (!Number.isSafeInteger(object.ContentLength) || object.ContentLength>maxInputBytes) throw failure('RWS_UTRADE_SIZE');
    const bytes=Buffer.from(await object.Body.transformToByteArray());
    if (bytes.length!==object.ContentLength) throw failure('RWS_UTRADE_SIZE');
    const encoding=bytes.subarray(0,3).equals(Buffer.from([0xef,0xbb,0xbf]))?'utf-8':
      bytes.subarray(0,2).equals(Buffer.from([0xff,0xfe]))?'utf-16le':
        bytes.subarray(0,2).equals(Buffer.from([0xfe,0xff]))?'utf-16be':'windows-1252';
    const {parse}=toolRequire('csv-parse/sync');
    const rows=parse(new TextDecoder(encoding,{fatal:true}).decode(bytes),{skip_empty_lines:true}).map(columns=>{
      if (columns.length!==6) throw failure('RWS_UTRADE_COLUMNS');
      const [acctno,name,nric,email,channel,ack]=columns;
      return {acctno,name,nric,email,channel,ack};
    });
    return {rows,hash:createHash('sha256').update(bytes).digest('hex')};
  } catch (error) {
    if (error.code?.startsWith('RWS_')) throw error;
    throw failure('RWS_UTRADE_PARSE_FAILED');
  } finally {object.Body.destroy?.();}
}

async function importInbound(target,store,key,date,log) {
  const object=await store.get(key);
  if (!object) {log(`UTRADE ${date} NO_FILE`);return;}
  const {rows,hash}=await parseInbound(object);
  const result=(await target.query('SELECT rws_processing.import_utrade_file($1::date,$2,$3::jsonb) AS receipt',
    [date,hash,JSON.stringify(rows)])).rows[0]?.receipt;
  if (!['IMPORTED','ALREADY_IMPORTED'].includes(result?.status)) throw failure(
    result?.status==='FILE_CHANGED'?'RWS_UTRADE_FILE_CHANGED':'RWS_UTRADE_IMPORT_FAILED');
  log(`UTRADE ${date} ${result.status}; ${result.staged_rows} rows.`);
}

async function* exportRecords(target,date,snapshot) {
  await target.query('BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
  let committed=false;
  try {
    const actual=await readSnapshot(target,date);
    if (!sameSnapshot(actual,snapshot)) throw failure('RWS_EXPORT_SNAPSHOT_CHANGED');
    yield {snapshot:actual};
    // The database functions own the column order, formatting and eligibility.
    for (const [key,sql] of [['clients','SELECT * FROM rws_processing.outbound_clients()'],
      ['oms','SELECT * FROM rws_processing.outbound_oms()']]) {
      yield {start:key};
      await target.query(`DECLARE rws_export NO SCROLL CURSOR FOR ${sql}`);
      for (;;) {
        const {rows}=await target.query({text:'FETCH FORWARD 1000 FROM rws_export',rowMode:'array'});
        if (rows.length===0) break;
        yield* rows;
      }
      await target.query('CLOSE rws_export');
      yield {end:key};
    }
    await target.query('COMMIT');committed=true;
  } finally {if (!committed) await target.query('ROLLBACK').catch(()=>{});}
}

const sameSnapshot=(a,b)=>Boolean(a && b && a.gold_run_id===b.gold_run_id && a.rws_batch_id===b.rws_batch_id &&
  a.processing_date===b.processing_date && a.source_business_date===b.source_business_date);

async function readSnapshot(target,date) {
  return (await target.query('SELECT rws_processing.outbound_snapshot($1::date) AS snapshot',[date])).rows[0].snapshot;
}

async function runFiles({target,config,date,log,store,exporter,definition,ensureCurrent=()=>{}}) {
  store=store||s3Store(config);
  try {
    // All file stages share the same database session and the caller's Gold publication lock.
    await target.query("SELECT pg_advisory_lock(hashtextextended('rws-s3-files',0))");
    const snapshot=await readSnapshot(target,date);
    ensureCurrent();
    await importInbound(target,store,`${config.inbound}/UTRADE_EIP.csv.${date.replaceAll('-','')}`,date,log);
    await publishOutbound(store,{date,snapshot,outbound:config.outbound,log,ensureCurrent,sameSnapshot,stage:'RWS',
      records:()=>exportRecords(target,date,snapshot),
      exporter:exporter||await import('./batch-export/run.mjs'),
      definition:definition||JSON.parse(await readFile(path.join(__dirname,'rws-outbound/definition.json'),'utf8'))});
  } finally {store.close?.();}
}

module.exports={configuration,runFiles,s3Store};
