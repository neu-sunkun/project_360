const {downstreamBatch}=require('./downstream-batch.cjs');
const {launch}=require('./batch-runtime.cjs');
const {existsSync}=require('node:fs');
const packaged=__dirname+'/owner-cdb-runner.cjs';
const owned=existsSync(packaged)?require(packaged):require('../../../services/cdb_service/processing/cdb-runner.cjs');
const batch=owned(downstreamBatch,require('./cdb-outbound.cjs'));

if (require.main===module) launch('cdb',batch.run);
module.exports=batch;
