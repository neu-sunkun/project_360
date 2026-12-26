// Runs this service’s processing for a verified Gold publication.
module.exports=(downstreamBatch)=>{
  return downstreamBatch({
    mode:'mastersearch',label:'Master Search',urlKey:'MASTERSEARCH_COPY_DATABASE_URL',database:'mastersearch',copies:['mastersearch'],
  });
};
