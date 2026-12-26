const {readFile}=require('node:fs/promises');

async function dispatch(env=process.env,request=fetch) {
  const origin=new URL(env.GATEWAY_ORIGIN);
  if (origin.protocol!=='https:' || origin.username || origin.password || origin.pathname!=='/' ||
      origin.search || origin.hash || !['gold','rws','cdb','pdpa'].includes(env.PROCESSING_JOB) ||
      !/^[a-z0-9][-a-z0-9]{0,62}$/.test(env.SCHEDULE_EXECUTION_ID??'')) {
    throw new Error('Schedule configuration is invalid');
  }
  const token=(await readFile('/run/secrets/scheduler/token','utf8')).trim();
  const target=new URL(`/internal/daily-processing/schedule/${env.PROCESSING_JOB}`,origin);
  const response=await request(target,{method:'POST',redirect:'error',signal:AbortSignal.timeout(25000),
    headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json'},
    body:JSON.stringify({executionId:env.SCHEDULE_EXECUTION_ID})});
  await response.body?.cancel();
  if (response.status!==202) throw new Error(`Schedule request returned HTTP ${response.status}`);
  console.log(`Processing request accepted for ${env.PROCESSING_JOB}.`);
}

if (require.main===module) dispatch().catch(error=>{
  console.error(/^Schedule (configuration|request)/.test(error.message)?error.message:'Schedule request failed.');
  process.exitCode=1;
});

module.exports={dispatch};
