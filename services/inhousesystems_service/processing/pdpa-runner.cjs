// Runs this service’s processing for a verified Gold publication.
module.exports=(downstreamBatch)=>{
  return downstreamBatch({
    mode:'pdpa',label:'PDPA',urlKey:'PDPA_PROCESSING_DATABASE_URL',database:'inhousesystems',runAs:'pdpa_batch_runner',
    copies:['inhousesystems','pdpa'],
    // The committed CDB batch's two reference views, read as cdb_role; this replaces the pdpa_cdb foreign server.
    reference:{urlKey:'CDB_REFERENCE_DATABASE_URL',database:'cdb',source:'cdb',label:'CDB reference',sets:['pdpa-cdb']},
    sql:'CALL pdpa_daily.run_after_cdb($1::timestamptz,NULL)',
  });
};
