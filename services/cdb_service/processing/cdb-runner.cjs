// Runs this service’s processing for a verified Gold publication.
module.exports=(downstreamBatch,cdbOutbound)=>{
  return downstreamBatch({
    mode:'cdb',label:'CDB',urlKey:'CDB_PROCESSING_DATABASE_URL',database:'cdb',runAs:'cdb_batch_runner',
    copies:['cdb'],
    sql:'CALL cdb_daily.run_after_gold($1::timestamptz,NULL)',
    fileConfiguration:cdbOutbound.configuration,
    async afterBatch({config,checkpoint,context,target,options}) {
      const {log,ensureCurrent}=context;
      if (config.files) {
        context.stage='publish CDB Third Party file';
        ensureCurrent();
        await (options.runCdbOutbound||cdbOutbound.runOutbound)({target,config:config.files,date:checkpoint.publication_date,log,ensureCurrent});
      }
    },
  });
};
