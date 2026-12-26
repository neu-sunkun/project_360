const {createServer}=require('node:http');
const {setTimeout:delay}=require('node:timers/promises');
const {createRequire}=require('node:module');
const path=require('node:path');
const queue=require('./queue.cjs');
const batchRoot=path.resolve(__dirname,'../../../workbench_gateway_api/deployment/gold-refresh');
const toolRoot=path.resolve(__dirname,'../../../workbench_gateway_api/tools/data-import');
const {batchUrls,databaseUrl,safeCode}=require(path.join(batchRoot,'batch-runtime.cjs'));
const {clientSettings}=require(path.join(toolRoot,'database-auth.js'));
const {Client}=createRequire(path.join(toolRoot,'package.json'))('pg');

const owners={
  client360:['gold','client360'],
  inhousesystems:['rws','pdpa'],
  cdb:['cdb'],
  mastersearch:['mastersearch'],
};
const allowedUrls={
  gold:[],client360:['CLIENT360_COPY_DATABASE_URL'],mastersearch:['MASTERSEARCH_COPY_DATABASE_URL'],
  rws:['RWS_PROCESSING_DATABASE_URL'],cdb:['CDB_PROCESSING_DATABASE_URL'],
  pdpa:['PDPA_PROCESSING_DATABASE_URL','CDB_REFERENCE_DATABASE_URL'],
};
const children=['rws','cdb','client360','mastersearch','pdpa'];
const runId=/^run-[a-f0-9-]{36}$/;

function runnerEnv(config,run) {
  const env={...config};
  delete env.RECOVERY_MISSED_AT;
  delete env.RECOVERY_GOLD_PUBLICATION;
  for (const key of batchUrls) if (!allowedUrls[run.job].includes(key)) delete env[key];
  if (run.job==='gold') {
    env.CLIENT_DATA_ADMIN_URL=env.GOLD_PUBLICATION_DATABASE_URL;
    delete env.GOLD_PUBLICATION_DATABASE_URL;
    env.GOLD_REFRESH_JOB_NAMESPACE=queue.namespace;
    env.GOLD_REFRESH_JOB_NAME=run.id;
    if (run.missed_at) {
      env.RECOVERY_MISSED_AT=run.missed_at.toISOString();
      env.RECOVERY_GOLD_PUBLICATION=run.checkpoint.stamp;
    }
  } else {
    for (const key of Object.keys(env)) if (key.startsWith('REDSHIFT_')) delete env[key];
    delete env.CLIENT_DATA_ADMIN_URL;
    const checkpoint=run.checkpoint;
    env.EXPECTED_GOLD_JOB_NAMESPACE=checkpoint.namespace;
    env.EXPECTED_GOLD_JOB_NAME=checkpoint.name;
    env.EXPECTED_GOLD_SOURCE_COMPLETED_AT=checkpoint.stamp;
    env.EXPECTED_GOLD_PUBLICATION_DATE=checkpoint.date;
  }
  return env;
}

async function runJob(config,run) {
  const env=runnerEnv(config,run);
  const recovery=run.missed_at?{missed:run.missed_at.toISOString(),publication:run.checkpoint.stamp}:undefined;
  const runner=require(path.join(batchRoot,`${run.job}-runner.cjs`));
  const lines=[];
  let status='succeeded';
  let recordedFailure=false;
  const log=message=>{
    const line=String(message);
    // Keep only outcome or failure codes in the dashboard, never source rows, URLs or credentials.
    if (lines.length>=16) return;
    const outcome=line.match(/^(RWS|CDB|PDPA) (APPLIED|WITH_EXCEPTIONS|ALREADY_PROCESSED)\b/);
    if (outcome) {
      lines.push(outcome[0]);
      if (outcome[2]==='WITH_EXCEPTIONS') status='warning';
    }
    const failure=line.match(/^(?:[a-z][a-z0-9]*: )?([A-Za-z][A-Za-z0-9 /-]{0,79}) failed \(([A-Z0-9_]{2,45})\)\.?$/);
    if (failure) {
      lines.push(`${failure[1]} failed (${failure[2]}).`);
      recordedFailure=true;
    }
  };
  try {
    await runner.run({env,log,recovery});
    if (!lines.length) lines.push('Service processing completed.');
    return {status,lines};
  } catch(error) {
    if (!recordedFailure) lines.push(`Prepare job failed (${safeCode(error)}).`);
    return {status:'failed',lines};
  }
}

function worker(config,run=runJob) {
  const owned=owners[config.PROCESSING_OWNER];
  if (!owned) throw new Error('Unknown processing owner');
  const url=databaseUrl(config,'GOLD_PUBLICATION_DATABASE_URL','gold');
  const controller=new AbortController();

  async function connect() {
    const db=new Client(clientSettings(url,config,{application_name:'workbench-service-processing',
      connectionTimeoutMillis:4000,statement_timeout:8000,options:'-c timezone=UTC'}));
    db.on('error',()=>{});
    await db.connect();
    return db;
  }

  async function poll(job) {
    while (!controller.signal.aborted) {
      let db;
      try {
        db=await connect();
        const {rows:[state]}=await db.query('SELECT pg_try_advisory_lock(361,$1) AS owned',[queue.jobs.indexOf(job)]);
        while (state.owned && !controller.signal.aborted) {
          const next=await queue.claim(db,job);
          if (next) {
            const result=await run(config,next);
            await queue.finish(db,next,result.status,result.lines,children);
          }
          await delay(4000,undefined,{signal:controller.signal}).catch(()=>{});
        }
      } catch(error) {
        console.error(`Processing worker ${job} operation failed (${safeCode(error)}).`);
      } finally {
        if (db) await db.end().catch(()=>{});
      }
      await delay(4000,undefined,{signal:controller.signal}).catch(()=>{});
    }
  }

  async function control(input) {
    const action=input.action;
    if (typeof action!=='string' ||
        (action==='submit'? !owned.includes(input.job): config.PROCESSING_OWNER!=='client360')) {
      throw queue.denied(404,'Unknown processing operation');
    }
    const safeActor=/^[A-Za-z0-9._:-]{1,200}$/;
    if (action==='submit' &&
        (!['Scheduled','Manual','Recovery'].includes(input.origin) || !safeActor.test(input.actor??'') ||
          (input.origin==='Scheduled' && !/^[a-z0-9][-a-z0-9]{0,62}$/.test(input.scheduleKey??'')) ||
          (input.origin==='Recovery' && (!runId.test(input.missedRun??'') || typeof input.publicationStamp!=='string')))) {
      throw queue.denied(400,'Invalid processing request');
    }
    const db=await connect();
    try {
      if (action==='snapshot') return await queue.snapshot(db);
      if (action==='history' && queue.jobs.includes(input.job) && runId.test(input.run??'')) {
        const result=await queue.history(db,input.job,input.run);
        if (!result) throw queue.denied(404,'Run history is unavailable');
        return result;
      }
      if (action==='submit') return await queue.submit(db,input.job,input);
      throw queue.denied(404,'Unknown processing operation');
    } finally {
      await db.end().catch(()=>{});
    }
  }

  return {control,start:()=>Promise.all(owned.map(poll)),stop:()=>controller.abort()};
}

function serve(config=process.env) {
  const runtime=worker(config);
  const server=createServer(async (request,response)=>{
    response.setHeader('Content-Type','application/json');
    response.setHeader('Cache-Control','no-store');
    try {
      if (request.method!=='POST' || request.url!=='/control') throw queue.denied(404,'Unknown processing operation');
      let length=0;
      const parts=[];
      for await (const part of request) {
        length+=part.length;
        if (length>4096) throw queue.denied(413,'Processing request is too large');
        parts.push(part);
      }
      let input;
      try { input=JSON.parse(Buffer.concat(parts)); }
      catch { throw queue.denied(400,'Invalid processing request'); }
      if (!input || Array.isArray(input) || typeof input!=='object') throw queue.denied(400,'Invalid processing request');
      response.end(JSON.stringify(await runtime.control(input)));
    } catch(error) {
      response.statusCode=error.status??503;
      response.end(JSON.stringify({error:error.status?error.message:'Daily Processing is unavailable'}));
    }
  });
  server.requestTimeout=15000;
  server.listen(8097,'127.0.0.1',()=>{ void runtime.start(); });
  process.once('SIGTERM',()=>{
    runtime.stop();
    server.close();
    // Exit the container even if an earlier database operation is still in progress.
    setTimeout(()=>process.exit(0),25000).unref();
  });
}

if (require.main===module) serve();
module.exports={worker,runnerEnv,serve};
