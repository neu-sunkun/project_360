const {test}=require('node:test');
const assert=require('node:assert/strict');
const {EventEmitter}=require('node:events');
const {client,dispatch,downstreamName}=require('../kubernetes.cjs');
test('dispatch HTTPS pins CA, rotates token reads and bounds response/time',async ()=> {
  let tokenReads=0,requestCount=0,responseText='{"kind":"CronJob"}',code=200;
  const request=client({KUBERNETES_SERVICE_HOST:'10.0.0.1',KUBERNETES_SERVICE_PORT_HTTPS:'443'},{
    readFileSync:(file)=>file.endsWith('/token')?`fixture-token-${++tokenReads}`:Buffer.from('fixture-ca'),
    request:(url,options,callback)=> {
      requestCount++;
      assert.equal(url.origin,'https://10.0.0.1');
      assert.equal(options.rejectUnauthorized,true);
      assert.equal(options.ca.toString(),'fixture-ca');
      assert.equal(options.headers.Authorization,`Bearer fixture-token-${requestCount}`);
      const outgoing=new EventEmitter();
      outgoing.setTimeout=ms=>assert.equal(ms,30000);
      outgoing.end=()=>queueMicrotask(()=> {
        const response=new EventEmitter();response.statusCode=code;
        response.destroy=error=>response.emit('error',error);
        callback(response);response.emit('data',Buffer.from(responseText));response.emit('end');
      });
      return outgoing;
    }
  });
  assert.equal((await request('GET','/apis/batch/v1/namespaces/fixture/cronjobs/template')).body.kind,'CronJob');
  code=403;assert.equal((await request('POST','/apis/batch/v1/namespaces/fixture/jobs',{})).status,403);
  responseText='invalid-json';await assert.rejects(request('GET','/apis/batch/v1/namespaces/fixture/jobs/id'));
  responseText='x'.repeat(1048577);await assert.rejects(request('GET','/apis/batch/v1/namespaces/fixture/jobs/id'));
  assert.equal(tokenReads,4);
  assert.throws(()=>client({KUBERNETES_SERVICE_HOST:'http://untrusted'}));
  assert.equal(downstreamName('fixture','gold-run'),downstreamName('fixture','gold-run'));
  assert.notEqual(downstreamName('fixture','gold-run'),downstreamName('other','gold-run'));
  assert.ok(downstreamName('x'.repeat(63),'y'.repeat(63)).length<=63);
});

test('CDB dispatch retains its independent image, pins the publication and handles a duplicate create',async ()=>{
  const cron=structuredClone(require('../cdb.cronjob.template.json'));
  Object.assign(cron.metadata,{namespace:'fixture',uid:'cdb-template'});
  const image='fixture/cdb-job:standalone';
  cron.spec.jobTemplate.spec.template.spec.containers[0].image=image;
  const env={GOLD_REFRESH_JOB_NAMESPACE:'fixture',GOLD_REFRESH_JOB_NAME:'gold-run'};
  const checkpoint={source_completed_at:'2026-11-23T02:10:01.123456Z',publication_date:'2026-11-23'};
  let job;
  const request=async (method,resource,payload)=>{
    if (resource.endsWith('/cronjobs/cdb-daily-processing')) return {status:200,body:cron};
    if (method==='POST') {
      if (job) return {status:409};
      job=payload;
      return {status:201,body:job};
    }
    return {status:200,body:job};
  };
  const expected=downstreamName('fixture','gold-run','cdb');
  assert.equal(await dispatch(request,env,checkpoint,'cdb'),expected);
  assert.equal(await dispatch(request,env,checkpoint,'cdb'),expected);
  assert.equal(job.metadata.ownerReferences[0].uid,'cdb-template');
  assert.equal(job.spec.template.spec.containers[0].image,image);
  const args=Object.fromEntries(job.spec.template.spec.containers[0].env.map(item=>[item.name,item.value]));
  assert.equal(args.EXPECTED_GOLD_SOURCE_COMPLETED_AT,checkpoint.source_completed_at);
  await assert.rejects(dispatch(request,env,{...checkpoint,source_completed_at:'2026-11-23T02:11:00Z'},'cdb'),{code:'DISPATCH_CONFLICT'});
});
