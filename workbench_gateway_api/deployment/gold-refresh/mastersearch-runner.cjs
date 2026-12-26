const {downstreamBatch}=require('./downstream-batch.cjs');
const {launch}=require('./batch-runtime.cjs');
const {existsSync}=require('node:fs');
const packaged=__dirname+'/owner-mastersearch-runner.cjs';
const owned=existsSync(packaged)?require(packaged):require('../../../services/mastersearch_service/processing/mastersearch-runner.cjs');
const batch=owned(downstreamBatch);

if (require.main===module) launch('mastersearch',batch.run);
module.exports=batch;
