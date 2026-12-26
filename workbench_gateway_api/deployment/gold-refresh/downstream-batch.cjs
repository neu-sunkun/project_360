const {jobIdentity}=require('../../tools/data-import/gold-job-checkpoint');
const {batchUrls,databaseUrl,useRole,failure,lockPublication,withGold}=require('./batch-runtime.cjs');
const {refreshCopies}=require('./gold-copies.cjs');

const accepted=new Set(['APPLIED','WITH_EXCEPTIONS','ALREADY_PROCESSED']);
const incomplete=new Set(['FAILED','BUSY','DISABLED','BASELINED','PREPARED','SOURCE_COVERAGE_UNVERIFIED','NEWER_CONSENT_REVIEW_REQUIRED']);
const recoverySql={
  inhousesystems:'CALL rws_processing.recover_missed($1::timestamptz,$2::timestamptz,NULL)',
  cdb:'CALL cdb_daily.recover_missed($1::timestamptz,$2::timestamptz,NULL)',
  pdpa:'CALL pdpa_daily.recover_missed($1::timestamptz,$2::timestamptz,NULL)',
};

// A child Job: refresh its database's copies of Gold (gold-copies.cjs), then, if it has `sql`, run its batch as its
// processing role. Every child logs in to its database as <database>_role and reads Gold as gold_role.
// reference: {urlKey, database, sets} for copies read from a second database (PDPA reads CDB).
function downstreamBatch({mode,label,urlKey,database,runAs,copies=[],reference,sql,fileConfiguration,afterBatch}) {
  function configuration(env, recovery) {
    const allowed=new Set([urlKey,reference?.urlKey].filter(Boolean));
    if (env.CLIENT_DATA_ADMIN_URL || env.REDSHIFT_PASSWORD || batchUrls.some(key=>!allowed.has(key) && env[key])) {
      throw new Error('Downstream credentials must be isolated by database');
    }
    const job=jobIdentity({GOLD_REFRESH_JOB_NAMESPACE:env.EXPECTED_GOLD_JOB_NAMESPACE,GOLD_REFRESH_JOB_NAME:env.EXPECTED_GOLD_JOB_NAME});
    if (!job || !env.EXPECTED_GOLD_SOURCE_COMPLETED_AT || env.EXPECTED_GOLD_SOURCE_COMPLETED_AT.length>64 ||
      !Number.isFinite(Date.parse(env.EXPECTED_GOLD_SOURCE_COMPLETED_AT)) || !/^\d{4}-\d{2}-\d{2}$/.test(env.EXPECTED_GOLD_PUBLICATION_DATE||'')) {
      throw new Error('Exact expected gold publication required; no latest-publication fallback');
    }
    if (recovery && !sql) throw new Error('Recovery applies to batch processing only');
    const targetUrl=databaseUrl(env,urlKey,database);
    return {job,goldUrl:databaseUrl(env,'GOLD_PUBLICATION_DATABASE_URL','gold'),targetUrl,
      referenceUrl:reference ? databaseUrl(env,reference.urlKey,reference.database) : null,
      files:recovery ? null : fileConfiguration?.(env)};
  }

  async function run(options={}) {
    const env=options.env||process.env;
    const {recovery}=options;
    const config=configuration(env,recovery);
    return withGold({...options,env},mode,config,async context=>{
      const {gold,log,ensureCurrent}=context;
      const checkpoint=await lockPublication(gold,config.job,ensureCurrent);
      if (checkpoint.source_completed_at!==env.EXPECTED_GOLD_SOURCE_COMPLETED_AT ||
        checkpoint.publication_date!==env.EXPECTED_GOLD_PUBLICATION_DATE) throw failure('EXPECTED_GOLD_MISMATCH');
      if (recovery && recovery.publication!==checkpoint.source_completed_at) throw failure('RECOVERY_PREVIEW_STALE');
      log(`Expected gold publication verified for ${config.job.namespace}/${config.job.name}.`);
      const target=await context.connectTarget(label);
      const sources={gold};
      if (reference) sources[reference.source]=await context.connectReader(config.referenceUrl,reference.label);
      context.stage=`refresh ${label} copies`;
      await (options.refreshCopies||refreshCopies)({sources,target,env,log,publication:checkpoint.source_completed_at,
        sets:[...copies,...(reference?.sets||[])]});
      ensureCurrent();
      if (!sql) { log(`${label} copies refreshed; ${mode} Job complete.`); return; }
      await useRole(target,runAs,env);
      context.stage=`run ${label} SQL batch`;
      log(`${label} stage started.`);
      const result=await target.query(recovery ? recoverySql[mode] : sql,
        recovery ? [checkpoint.source_completed_at,recovery.missed] : [checkpoint.source_completed_at]);
      const row=result.rows[0];
      if (result.rows.length!==1 || !accepted.has(row?.p_status)) {
        const status=incomplete.has(row?.p_status)?row.p_status:'UNEXPECTED_STATUS';
        log(`${label} ${status}; processing incomplete.`);
        throw failure(`${label}_${status}`);
      }
      ensureCurrent();
      if (!recovery && afterBatch) await afterBatch({env,config,checkpoint,context,target,row,options});
      ensureCurrent();
      log(`${label} ${row.p_status}; ${mode} Job complete.${row.p_batch ? ` Batch ${row.p_batch}.` : ''}`);
    });
  }
  return {configuration,run};
}

module.exports={downstreamBatch};
