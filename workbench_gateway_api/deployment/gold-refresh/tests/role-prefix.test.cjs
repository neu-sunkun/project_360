const {test}=require('node:test');
const assert=require('node:assert/strict');
const {databaseUrl}=require('../batch-runtime.cjs');

const ca='/etc/database-ca/ca-bundle.pem';
const url=(user,password='fixture')=>
  `postgresql://${user}${password?`:${password}`:''}@db.example.invalid:5432/inhousesystems?sslmode=verify-full&sslrootcert=${encodeURIComponent(ca)}`;
const env=(user,prefix,extra={})=>({RWS_PROCESSING_DATABASE_URL:url(user,extra.password),RDS_CA_FILE:ca,
  ...(prefix===undefined?{}:{DATABASE_ROLE_PREFIX:prefix}),...(extra.auth?{DATABASE_AUTH:extra.auth}:{})});
const key='RWS_PROCESSING_DATABASE_URL';

test('a job logs in to a database only as its one login, <database>_role, with the environment prefix',()=> {
  assert.ok(databaseUrl(env('uat_inhousesystems_role','uat_'),key,'inhousesystems'));
  assert.ok(databaseUrl(env('inhousesystems_role'),key,'inhousesystems'));
  assert.throws(()=>databaseUrl(env('inhousesystems_role','uat_'),key,'inhousesystems'),/login/);
  assert.throws(()=>databaseUrl(env('dev_inhousesystems_role','uat_'),key,'inhousesystems'),/login/);
  // The retired per-purpose logins are no longer accepted.
  assert.throws(()=>databaseUrl(env('uat_rws_batch_runner','uat_'),key,'inhousesystems'),/login/);
});

test('with IAM authentication the URL carries no password; otherwise it must',()=> {
  assert.ok(databaseUrl(env('uat_inhousesystems_role','uat_',{password:'',auth:'iam'}),key,'inhousesystems'));
  assert.throws(()=>databaseUrl(env('uat_inhousesystems_role','uat_',{auth:'iam'}),key,'inhousesystems'),/login/);
  assert.throws(()=>databaseUrl(env('uat_inhousesystems_role','uat_',{password:''}),key,'inhousesystems'),/login/);
});

test('an invalid prefix stops the job',()=> {
  assert.throws(()=>databaseUrl(env('x_inhousesystems_role','x_'),key,'inhousesystems'),/DATABASE_ROLE_PREFIX/);
});

test('Gold worker and coordinator log in to Gold as gold_role in their environment', () => {
  const worker = require('../gold-runner.cjs').configuration;
  const coordinator = require('../gold-coordinator.cjs').configuration;
  const base = {DATABASE_ROLE_PREFIX:'uat_', GOLD_REFRESH_JOB_NAMESPACE:'fixture',
    GOLD_REFRESH_JOB_NAME:'test-refresh', RDS_CA_FILE:ca};
  const source = {...base, REDSHIFT_HOST:'db.invalid', REDSHIFT_USERNAME:'fixture',
    REDSHIFT_DATABASE:'fixture', REDSHIFT_PASSWORD:'fixture', REDSHIFT_SSL:'true', REDSHIFT_SSL_CA_FILE:ca};
  const gold = user => url(user).replace('/inhousesystems?', '/gold?');
  const login = gold('uat_gold_role');
  const run = value => worker({...source, CLIENT_DATA_ADMIN_URL:value});
  const check = value => coordinator({...base, RWS_DAILY_DISPATCH:'true', GOLD_PUBLICATION_DATABASE_URL:value});
  assert.equal(run(login).goldUrl, login);
  assert.equal(check(login).goldUrl, login);
  for (const wrong of ['uat_gold_refresh_writer','uat_inhousesystems_gold_reader','dev_gold_role','prod_gold_role']) {
    assert.throws(() => run(gold(wrong)), /login/, wrong);
    assert.throws(() => check(gold(wrong)), /login/, wrong);
  }
});

test('the coordinator can start the copy-only Client 360 and Master Search Jobs', () => {
  const coordinator = require('../gold-coordinator.cjs').configuration;
  const gold = url('uat_gold_role').replace('/inhousesystems?', '/gold?');
  const config = coordinator({DATABASE_ROLE_PREFIX:'uat_', GOLD_REFRESH_JOB_NAMESPACE:'fixture', GOLD_REFRESH_JOB_NAME:'run',
    RDS_CA_FILE:ca, GOLD_PUBLICATION_DATABASE_URL:gold, RWS_DAILY_DISPATCH:'true',
    CLIENT360_DAILY_DISPATCH:'true', MASTERSEARCH_DAILY_DISPATCH:'true'});
  assert.deepEqual(config.children, ['inhousesystems','client360','mastersearch']);
});
