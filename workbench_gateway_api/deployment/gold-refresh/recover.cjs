const { reportFailure, failure } = require('./batch-runtime.cjs');

async function recover(mode, env = process.env) {
  const missed = env.RECOVERY_MISSED_AT;
  const publication = env.RECOVERY_GOLD_PUBLICATION;
  if (!missed || !Number.isFinite(Date.parse(missed)) || !publication || !Number.isFinite(Date.parse(publication))) {
    throw failure('RECOVERY_INPUT_INVALID');
  }
  switch (mode) {
    case 'gold': return require('./gold-runner.cjs').run({ env });
    case 'coordinate': return require('./gold-coordinator.cjs').run({ env: {...env, GOLD_IMPORT_ONLY:'true'} });
    case 'inhousesystems': return require('./rws-runner.cjs').run({ env, recovery: { missed, publication } });
    case 'cdb': return require('./cdb-runner.cjs').run({ env, recovery: { missed, publication } });
    case 'pdpa': return require('./pdpa-runner.cjs').run({ env, recovery: { missed, publication } });
    default: throw failure('RECOVERY_INPUT_INVALID');
  }
}

if (require.main===module) recover(process.argv[2]).catch(reportFailure);
module.exports={recover};
