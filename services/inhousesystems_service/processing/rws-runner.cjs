// Runs this service’s processing for a verified Gold publication.
module.exports=(downstreamBatch,rwsFiles)=>{
  return downstreamBatch({
    mode:'inhousesystems',label:'RWS',urlKey:'RWS_PROCESSING_DATABASE_URL',database:'inhousesystems',runAs:'rws_batch_runner',
    copies:['inhousesystems','rws'],
    sql:'CALL rws_processing.run_expected_daily_rws_from_gold($1::timestamptz)',
    fileConfiguration:rwsFiles.configuration,
    async afterBatch({config,checkpoint,context,target,row,options}) {
      const {log,ensureCurrent}=context;
      context.stage='run RWS file stages';
      log(`RWS ${row.p_status}; checking UTRADE and outbound delivery.`);
      await (options.runRwsFiles||rwsFiles.runFiles)({target,config:config.files,date:checkpoint.publication_date,log,ensureCurrent});
    },
  });
};
