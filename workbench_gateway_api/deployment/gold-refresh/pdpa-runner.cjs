const {downstreamBatch}=require('./downstream-batch.cjs');
const {launch}=require('./batch-runtime.cjs');
const {existsSync}=require('node:fs');
const packaged=__dirname+'/owner-pdpa-runner.cjs';
const owned=existsSync(packaged)?require(packaged):require('../../../services/inhousesystems_service/processing/pdpa-runner.cjs');
const batch=owned(downstreamBatch);

if (require.main===module) launch('pdpa',batch.run);
module.exports=batch;
