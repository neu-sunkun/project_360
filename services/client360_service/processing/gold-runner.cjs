const path=require('node:path');
const fs=require('node:fs');
const {spawn}=require('node:child_process');
const {createInterface}=require('node:readline');

module.exports=({batchUrls,databaseUrl,lockPublication,withGold},{jobIdentity,readCheckpoint},importerPath)=>{
  function configuration(env) {
    const job=jobIdentity(env);
    if (!job || batchUrls.some(key=>env[key]) || env.GOLD_PUBLICATION_DATABASE_URL) {
      throw new Error('Gold-only job identity and credentials required');
    }
    for (const key of ['REDSHIFT_HOST','REDSHIFT_DATABASE','REDSHIFT_USERNAME','REDSHIFT_PASSWORD','REDSHIFT_SSL_CA_FILE']) {
      if (!env[key]) throw new Error('Source configuration required');
    }
    if (env.REDSHIFT_SSL!=='true' || !path.isAbsolute(env.REDSHIFT_SSL_CA_FILE)) throw new Error('Verified source TLS required');
    return {job,goldUrl:databaseUrl(env,'CLIENT_DATA_ADMIN_URL','gold')};
  }

  function runImporter(env) {
    const childEnv={...env,WORKBENCH_ENV_FILE:'/dev/null'};
    return new Promise((resolve,reject) => {
      const child=spawn(process.execPath,[importerPath,'--gold'],
        {env:childEnv,stdio:['inherit','inherit','pipe'],shell:false});
      let diagnostic, timedOut=false;
      child.stderr.pipe(process.stderr,{end:false});
      const lines=createInterface({input:child.stderr});
      lines.on('line',line=>{
        const marker=line.match(/^([A-Za-z][A-Za-z0-9 /-]{0,79}) failed \(([A-Z0-9_]{2,45})\)\.$/);
        if (marker) diagnostic={diagnosticStage:marker[1],code:marker[2]};
      });
      const timeout=setTimeout(()=>{timedOut=true;child.kill('SIGTERM');},7200000);
      child.once('error',error=>{clearTimeout(timeout);reject(error);});
      child.once('close',(code,signal)=>{
        clearTimeout(timeout);
        if (code===0&&!signal) resolve();
        else reject(Object.assign(new Error('Gold import failed'),
          diagnostic??{code:timedOut?'GOLD_IMPORT_TIMEOUT':'GOLD_IMPORT_FAILED'}));
      });
    });
  }

  async function run(options={}) {
    const env=options.env||process.env;
    const config=configuration(env);
    if (!options.skipCaReadForTest) fs.readFileSync(env.REDSHIFT_SSL_CA_FILE);
    return withGold({...options,env},'gold',config,async context=>{
      const {gold,log,ensureCurrent}=context;
      const chain=await gold.query('SELECT pg_try_advisory_lock(360,2) AS locked');
      if (!chain.rows[0].locked) throw new Error('Another gold dispatcher is active');
      if (!await readCheckpoint(gold,config.job)) {
        context.stage='import Gold';
        log('Gold import started.');
        await (options.runImporter||runImporter)(env);
      } else log('Gold already committed for this Job; verifying its publication.');
      context.stage='verify Gold publication';
      const checkpoint=await lockPublication(gold,config.job,ensureCurrent);
      log(`Workbench Gold checkpoint ${checkpoint.source_completed_at} ${checkpoint.publication_date}`);
      log(`Gold publication verified for ${config.job.name}.`);
    });
  }
  return {configuration,run};
};
