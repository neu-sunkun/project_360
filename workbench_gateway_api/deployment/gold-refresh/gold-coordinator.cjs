const {execFile}=require('node:child_process');
const {createHash}=require('node:crypto');
const {mkdtemp,readFile,unlink,rmdir,writeFile}=require('node:fs/promises');
const {tmpdir}=require('node:os');
const path=require('node:path');
const {jobIdentity}=require('../../tools/data-import/gold-job-checkpoint');
const kube=require('./kubernetes.cjs');
const {batchUrls,databaseUrl,failure,safeCode,lockPublication,withGold}=require('./batch-runtime.cjs');

const parentLabel='batch.workbench/coordinator-job';
const entry='/opt/workbench/deployment/gold-refresh/run.cjs';
const tokenRoot='/var/run/secrets/job-dispatch';

function configuration(env) {
  const job=jobIdentity(env);
  if (!job || batchUrls.some(key=>env[key]) || env.CLIENT_DATA_ADMIN_URL || env.REDSHIFT_PASSWORD) {
    throw failure('COORDINATOR_CREDENTIALS_INVALID');
  }
  const seconds=Number(env.GOLD_WAIT_TIMEOUT_SECONDS||'10500');
  if (!Number.isInteger(seconds) || seconds<1 || seconds>10500) throw failure('GOLD_WAIT_CONFIG_INVALID');
  const children=[];
  if (env.RWS_DAILY_DISPATCH==='true') children.push('inhousesystems');
  if (env.CDB_DAILY_DISPATCH==='true') children.push('cdb');
  // Copy-only children: Client 360's and Master Search's local Gold tables.
  if (env.CLIENT360_DAILY_DISPATCH==='true') children.push('client360');
  if (env.MASTERSEARCH_DAILY_DISPATCH==='true') children.push('mastersearch');
  if (!children.length) throw failure('COORDINATOR_HAS_NO_CHILDREN');
  const runPdpa=env.PDPA_DAILY_DISPATCH==='true';
  if (runPdpa && !children.includes('cdb')) throw failure('PDPA_REQUIRES_CDB');
  const cdbSeconds=Number(env.CDB_WAIT_TIMEOUT_SECONDS||'6000');
  if (runPdpa && (!Number.isInteger(cdbSeconds) || cdbSeconds<1 || cdbSeconds>6000)) {
    throw failure('CDB_WAIT_CONFIG_INVALID');
  }
  return {job,goldUrl:databaseUrl(env,'GOLD_PUBLICATION_DATABASE_URL','gold'),seconds,children,runPdpa,cdbSeconds};
}

const workerName=({namespace,name})=>'gold-work-'+createHash('sha256').update(`${namespace}/${name}`).digest('hex').slice(0,24);

async function getOrCreateWorker(request,job,spec,recovery) {
  const prefix=`/apis/batch/v1/namespaces/${job.namespace}/jobs`;
  const parent=await request('GET',`${prefix}/${job.name}`);
  if (parent.status!==200 || parent.body?.metadata?.name!==job.name || !parent.body.metadata.uid) {
    throw failure('GOLD_COORDINATOR_NOT_FOUND');
  }
  const name=workerName(job);
  const owner={apiVersion:'batch/v1',kind:'Job',name:job.name,uid:parent.body.metadata.uid};
  const body={apiVersion:'batch/v1',kind:'Job',metadata:{name,namespace:job.namespace,labels:{[parentLabel]:job.name},
    ownerReferences:[owner]},spec};
  const pod=spec?.template?.spec;
  const container=pod?.containers?.[0];
  if (pod?.containers?.length!==1 || pod.automountServiceAccountToken!==false || container.name!=='refresh' ||
    JSON.stringify(container.command)!==JSON.stringify(['node']) ||
    JSON.stringify(container.args)!==JSON.stringify([entry,'gold']) ||
    pod.serviceAccountName===parent.body.spec?.template?.spec?.serviceAccountName) {
    throw failure('GOLD_WORKER_TEMPLATE_INVALID');
  }
  if (recovery) {
    container.args=['/opt/workbench/deployment/gold-refresh/recover.cjs','gold'];
    container.env=[...(container.env||[]).filter(item=>!item.name.startsWith('RECOVERY_')),
      {name:'RECOVERY_MISSED_AT',value:recovery.missed},
      {name:'RECOVERY_GOLD_PUBLICATION',value:recovery.publication}];
  }

  let result=await request('GET',`${prefix}/${name}`);
  if (result.status===404) {
    result=await request('POST',prefix,body);
    if (result.status===409) result=await request('GET',`${prefix}/${name}`);
  }
  if (![200,201].includes(result.status)) throw failure(`GOLD_WORKER_HTTP_${result.status}`);
  const metadata=result.body?.metadata;
  if (metadata?.name!==name || metadata.namespace!==job.namespace || !metadata.uid || metadata.labels?.[parentLabel]!==job.name ||
    !metadata.ownerReferences?.some(ref=>ref.kind===owner.kind && ref.name===owner.name && ref.uid===owner.uid)) {
    throw failure('GOLD_WORKER_CONFLICT');
  }
  return {name,uid:metadata.uid,resource:`${prefix}/${name}`};
}

function hasCondition(job,type) {
  return job?.status?.conditions?.some(condition=>condition.type===type && condition.status==='True');
}

async function waitForWorker(env,namespace,worker,seconds,request,errorPrefix='GOLD_WORKER') {
  const directory=await mkdtemp(path.join(tmpdir(),'gold-wait-'));
  const file=path.join(directory,'kubeconfig');
  const controller=new AbortController();
  try {
    // The projected token rotates in place. Keep only its path in the private kubeconfig.
    const config={apiVersion:'v1',kind:'Config',clusters:[{name:'in-cluster',cluster:{
      server:kube.apiServer(env),'certificate-authority':`${tokenRoot}/ca.crt`}}],
    users:[{name:'coordinator',user:{tokenFile:`${tokenRoot}/token`}}],
    contexts:[{name:'in-cluster',context:{cluster:'in-cluster',user:'coordinator',namespace}}],
    'current-context':'in-cluster'};
    await writeFile(file,JSON.stringify(config),{mode:0o600,flag:'wx'});
    const wait=condition=>new Promise((resolve,reject)=>{
      execFile('/usr/local/bin/kubectl',['--kubeconfig',file,'wait',`--for=condition=${condition}`,
        `job/${worker.name}`,`--timeout=${seconds}s`],{timeout:(seconds+10)*1000,signal:controller.signal},error=>{
        if (error) reject(error);
        else resolve(condition);
      });
    });
    let condition;
    try { condition=await Promise.race([wait('Complete'),wait('Failed')]); }
    catch {
      const final=await request('GET',worker.resource);
      if (final.body?.metadata?.uid===worker.uid && hasCondition(final.body,'Failed')) throw failure(`${errorPrefix}_FAILED`);
      throw failure(`${errorPrefix}_WAIT_UNSUCCESSFUL`);
    }
    if (condition==='Failed') throw failure(`${errorPrefix}_FAILED`);
  } finally {
    controller.abort();
    await unlink(file).catch(()=>{});
    await rmdir(directory).catch(()=>{});
  }
}

async function run(options={}) {
  const env=options.env||process.env;
  const config=configuration(env);
  const log=options.log||console.log;
  const request=options.request||kube.client(env);
  const spec=options.workerSpec||JSON.parse(await readFile('/etc/gold-worker/spec.json','utf8'));
  const recovery=env.RECOVERY_MISSED_AT ? {missed:env.RECOVERY_MISSED_AT,publication:env.RECOVERY_GOLD_PUBLICATION} : null;
  const worker=await getOrCreateWorker(request,config.job,spec,recovery);
  log(`Waiting for Gold worker Job ${worker.name} to complete.`);
  await (options.waitForWorker||waitForWorker)(env,config.job.namespace,worker,config.seconds,request);
  const completed=await request('GET',worker.resource);
  if (completed.status!==200 || completed.body?.metadata?.uid!==worker.uid || !hasCondition(completed.body,'Complete')) {
    throw failure('GOLD_WORKER_NOT_COMPLETE');
  }
  log(`Gold worker Job ${worker.name} completed.`);
  if (env.GOLD_IMPORT_ONLY==='true') return;
  const goldJob={namespace:config.job.namespace,name:worker.name};
  const identity={GOLD_REFRESH_JOB_NAMESPACE:goldJob.namespace,GOLD_REFRESH_JOB_NAME:goldJob.name};
  let dispatchError,cdbJobName;
  const checkpoint=await withGold({...options,env},'gold-coordinator',config,async context=>{
    const {gold,ensureCurrent}=context;
    context.stage='verify Gold worker checkpoint';
    const checkpoint=await lockPublication(gold,goldJob,ensureCurrent);
    context.stage='create downstream Jobs';
    for (const mode of config.children) {
      ensureCurrent();
      try {
        const name=await kube.dispatch(request,identity,checkpoint,mode);
        if (mode==='cdb') cdbJobName=name;
        log(`Started ${mode} Job ${name} for Gold worker ${worker.name}.`);
      } catch (error) {
        log(`Gold handoff to ${mode} failed (${safeCode(error)}).`);
        dispatchError??=error;
      }
    }
    ensureCurrent();
    return checkpoint;
  });
  if (config.runPdpa && cdbJobName) {
    const resource=`/apis/batch/v1/namespaces/${goldJob.namespace}/jobs/${cdbJobName}`;
    const cdb=await request('GET',resource);
    const metadata=cdb.body?.metadata;
    if (cdb.status!==200 || metadata?.name!==cdbJobName || metadata.namespace!==goldJob.namespace || !metadata.uid ||
        metadata.annotations?.['batch.workbench/gold-job']!==goldJob.name ||
        metadata.annotations?.['batch.workbench/gold-publication']!==checkpoint.source_completed_at) {
      throw failure('CDB_JOB_PUBLICATION_MISMATCH');
    }
    const child={name:cdbJobName,uid:metadata.uid,resource};
    log(`Waiting for CDB Job ${child.name} to complete before starting PDPA.`);
    await (options.waitForWorker||waitForWorker)(env,goldJob.namespace,child,config.cdbSeconds,request,'CDB_JOB');
    const finished=await request('GET',resource);
    if (finished.status!==200 || finished.body?.metadata?.uid!==child.uid || !hasCondition(finished.body,'Complete')) {
      throw failure('CDB_JOB_NOT_COMPLETE');
    }
    log(`CDB Job ${child.name} completed.`);
    // Release the Gold lock during the CDB wait. Reacquire it to verify that
    // the original publication is still current before creating PDPA.
    await withGold({...options,env},'gold-coordinator',config,async context=>{
      const {gold,ensureCurrent}=context;
      context.stage='verify original Gold checkpoint for PDPA';
      const current=await lockPublication(gold,goldJob,ensureCurrent);
      if (current.source_completed_at!==checkpoint.source_completed_at ||
          current.publication_date!==checkpoint.publication_date) throw failure('EXPECTED_GOLD_MISMATCH');
      context.stage='create PDPA Job';
      const name=await kube.dispatch(request,identity,current,'pdpa');
      ensureCurrent();
      log(`Started PDPA Job ${name} for Gold worker ${worker.name} after CDB Job ${child.name} completed.`);
    });
  }
  if (dispatchError) throw dispatchError;
}

module.exports={configuration,getOrCreateWorker,workerName,waitForWorker,run};
