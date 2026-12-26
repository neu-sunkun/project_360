// Runs this service’s processing for a verified Gold publication.
module.exports=(downstreamBatch)=>{
  return downstreamBatch({
    mode:'client360',label:'Client 360',urlKey:'CLIENT360_COPY_DATABASE_URL',database:'centralised_address',copies:['client360'],
  });
};
