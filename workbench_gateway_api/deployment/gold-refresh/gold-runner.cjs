const path=require('node:path');
const {existsSync}=require('node:fs');
const runtime=require('./batch-runtime.cjs');
const checkpoint=require('../../tools/data-import/gold-job-checkpoint');
const packaged=__dirname+'/owner-gold-runner.cjs';
const owned=existsSync(packaged)?require(packaged):require('../../../services/client360_service/processing/gold-runner.cjs');
const batch=owned(runtime,checkpoint,path.resolve(__dirname,'../../tools/data-import/migrate-client-data.js'));

if (require.main===module) {
  if (process.argv[2]==='coordinate') runtime.launch('coordinate',require('./gold-coordinator.cjs').run);
  else runtime.launch('gold',batch.run);
}
module.exports=batch;
