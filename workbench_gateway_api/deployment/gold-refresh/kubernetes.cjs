// In-cluster HTTPS only. Tokens/CA are projected only into dispatching Pods.
const https = require('node:https');
const fs = require('node:fs');
const { createHash } = require('node:crypto');
const identityPattern = /^[a-z0-9]([-a-z0-9]*[a-z0-9])?$/;
const failure=code=>Object.assign(new Error(code),{code});
function identity(value) {
  if (typeof value !== 'string' || value.length > 63 || !identityPattern.test(value)) throw new Error('Invalid workload identity');
  return value;
}
function downstreamName(namespace, goldJob, mode='inhousesystems') {
  return `${mode}-gold-` + createHash('sha256').update(`${namespace}/${goldJob}`).digest('hex').slice(0,24);
}
function apiServer(env) {
  const host = env.KUBERNETES_SERVICE_HOST;
  const port = Number(env.KUBERNETES_SERVICE_PORT_HTTPS || '443');
  if (!host || !/^[a-zA-Z0-9:.\-]+$/.test(host) || !Number.isInteger(port) || port < 1 || port > 65535) throw new Error('In-cluster API endpoint required');
  return `https://${host.includes(':') ? `[${host}]` : host}:${port}`;
}
function client(env, dependencies={}) {
  const base=apiServer(env);
  const readFile=dependencies.readFileSync||fs.readFileSync;
  const send=dependencies.request||https.request;
  return (method, resource, body) => new Promise((resolve,reject) => {
    const token = readFile('/var/run/secrets/job-dispatch/token','utf8').trim();
    const ca = readFile('/var/run/secrets/job-dispatch/ca.crt');
    const data = body ? JSON.stringify(body) : undefined;
    const request = send(new URL(resource,base), { method, ca, rejectUnauthorized:true,
      headers:{Authorization:`Bearer ${token}`,Accept:'application/json', ...(data ? {'Content-Type':'application/json'} : {})} }, response => {
      let content='';
      response.on('data', chunk => {
        content+=chunk;
        if (Buffer.byteLength(content)>1048576) response.destroy(new Error('API response too large'));
      });
      response.on('error',reject);
      response.on('end',()=> {
        try { resolve({status:response.statusCode, body:content ? JSON.parse(content) : null}); }
        catch { reject(new Error('Invalid Kubernetes response')); }
      });
    });
    request.setTimeout(30000,()=>request.destroy(new Error('Kubernetes API timeout')));
    request.on('error',reject);
    request.end(data);
  });
}
async function dispatch(request, env, checkpoint, mode='inhousesystems') {
  if (!['inhousesystems','cdb','pdpa','client360','mastersearch'].includes(mode)) throw new Error('Invalid downstream mode');
  const namespace=identity(env.GOLD_REFRESH_JOB_NAMESPACE);
  const goldJob=identity(env.GOLD_REFRESH_JOB_NAME);
  const cronName=`${mode}-daily-processing`;
  const prefix=`/apis/batch/v1/namespaces/${namespace}`;
  const fetched=await request('GET',`${prefix}/cronjobs/${cronName}`);
  const cron=fetched.body;
  if (fetched.status!==200) throw failure(`DISPATCH_TEMPLATE_HTTP_${fetched.status}`);
  if (cron?.kind!=='CronJob' || cron.apiVersion!=='batch/v1' ||
    cron.metadata?.name!==cronName || cron.metadata.namespace!==namespace || !cron.metadata.uid ||
    cron.spec?.suspend!==true) throw failure('DISPATCH_TEMPLATE_INVALID');
  const template=cron.spec.jobTemplate;
  const container=template?.spec?.template?.spec?.containers?.[0];
  if (template?.spec?.template?.spec?.containers?.length!==1 || container.name!=='processing' ||
    JSON.stringify(container.command)!==JSON.stringify(['node']) ||
    JSON.stringify(container.args)!==JSON.stringify(['/opt/workbench/deployment/gold-refresh/run.cjs',mode])) {
    throw new Error('Unexpected downstream job entry point');
  }
  const expected={EXPECTED_GOLD_JOB_NAMESPACE:namespace,EXPECTED_GOLD_JOB_NAME:goldJob,
    EXPECTED_GOLD_SOURCE_COMPLETED_AT:checkpoint.source_completed_at,EXPECTED_GOLD_PUBLICATION_DATE:checkpoint.publication_date};
  const name=downstreamName(namespace,goldJob,mode);
  const job={apiVersion:'batch/v1',kind:'Job',metadata:{name,namespace,
    labels:{...(template.metadata?.labels||{}),'app.kubernetes.io/name':cronName,'batch.workbench/gold-job':goldJob},
    annotations:{...(template.metadata?.annotations||{}),'batch.workbench/gold-job':goldJob,
      'batch.workbench/gold-publication':checkpoint.source_completed_at},
    ownerReferences:[{apiVersion:'batch/v1',kind:'CronJob',name:cronName,uid:cron.metadata.uid,controller:true,blockOwnerDeletion:false}]},
    spec:structuredClone(template.spec)};
  job.spec.template.metadata={...(job.spec.template.metadata||{}),labels:{...(job.spec.template.metadata?.labels||{}),'batch.workbench/gold-job':goldJob}};
  const target=job.spec.template.spec.containers[0];
  target.env=(target.env||[]).filter(item=>!Object.hasOwn(expected,item.name));
  target.env.push(...Object.entries(expected).map(([key,value])=>({name:key,value})));
  const created=await request('POST',`${prefix}/jobs`,job);
  if (created.status===201) return name;
  if (created.status!==409) throw failure(`DISPATCH_CREATE_HTTP_${created.status}`);
  // A lost response after creation must not produce a duplicate execution.
  const found=await request('GET',`${prefix}/jobs/${name}`);
  const existing=found.body;
  const actual=Object.fromEntries((existing?.spec?.template?.spec?.containers?.[0]?.env||[]).map(item=>[item.name,item.value]));
  if (found.status!==200 || existing?.metadata?.annotations?.['batch.workbench/gold-job']!==goldJob ||
    existing.metadata.annotations['batch.workbench/gold-publication']!==checkpoint.source_completed_at ||
    existing.metadata.ownerReferences?.[0]?.uid!==cron.metadata.uid ||
    Object.entries(expected).some(([key,value])=>actual[key]!==value)) throw failure('DISPATCH_CONFLICT');
  return name;
}
module.exports={identity,downstreamName,apiServer,client,dispatch};
