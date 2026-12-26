const {reportFailure,validatePublication}=require('./batch-runtime.cjs');

function runner(mode) {
  switch (mode) {
    case 'gold': return require('./gold-runner.cjs');
    case 'coordinate': return require('./gold-coordinator.cjs');
    case 'inhousesystems': return require('./rws-runner.cjs');
    case 'cdb': return require('./cdb-runner.cjs');
    case 'pdpa': return require('./pdpa-runner.cjs');
    case 'client360': return require('./client360-runner.cjs');
    case 'mastersearch': return require('./mastersearch-runner.cjs');
    default: throw new Error('Choose gold, inhousesystems, cdb, pdpa, client360 or mastersearch mode');
  }
}

const configuration=(mode,env)=>runner(mode).configuration(env);
const run=async (options={})=>runner(options.mode).run(options);

if (require.main===module) run({mode:process.argv[2]}).catch(reportFailure);
module.exports={configuration,validatePublication,run};
