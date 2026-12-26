const {downstreamBatch}=require('./downstream-batch.cjs');
const {launch}=require('./batch-runtime.cjs');
const {existsSync}=require('node:fs');
const packaged=__dirname+'/owner-rws-runner.cjs';
const owned=existsSync(packaged)?require(packaged):require('../../../services/inhousesystems_service/processing/rws-runner.cjs');
const batch=owned(downstreamBatch,require('./rws-files.cjs'));

if (require.main===module) launch('inhousesystems',batch.run);
module.exports=batch;
