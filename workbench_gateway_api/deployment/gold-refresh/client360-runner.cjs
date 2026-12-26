const {downstreamBatch}=require('./downstream-batch.cjs');
const {launch}=require('./batch-runtime.cjs');
const {existsSync}=require('node:fs');
const packaged=__dirname+'/owner-client360-runner.cjs';
const owned=existsSync(packaged)?require(packaged):require('../../../services/client360_service/processing/client360-runner.cjs');
const batch=owned(downstreamBatch);

if (require.main===module) launch('client360',batch.run);
module.exports=batch;
