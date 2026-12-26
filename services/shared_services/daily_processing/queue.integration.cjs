// A disposable Gold database. This verifies the state transitions without any Kubernetes resources.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const queue=require('./queue.cjs');
const {Client}=require('../../../workbench_gateway_api/tools/data-import/node_modules/pg');

const port=Number(process.argv[2]);
if (!Number.isInteger(port) || port<1024) throw new Error('Use the port of the disposable database fixture');
const open=database=>new Client({host:'127.0.0.1',port,database,user:'fixture',password:'fixture-only',options:'-c timezone=UTC'});
const actor='test-operator';

async function main() {
  const control=open('postgres');
  await control.connect();
  try {
    assert.equal((await control.query('SHOW cluster_name')).rows[0].cluster_name,'service-processing-fixture');
    await control.query('CREATE DATABASE gold');
  } finally { await control.end(); }

  const db=open('gold');
  const other=open('gold');
  await Promise.all([db.connect(),other.connect()]);
  async function publish(id) {
    await db.query(`INSERT INTO app_meta.source_sync VALUES ('gold',clock_timestamp(),'{}')
       ON CONFLICT(source) DO UPDATE SET completed_at=excluded.completed_at`);
    await db.query(`INSERT INTO app_meta.gold_refresh_job(job_namespace,job_name,source_completed_at,row_counts)
      SELECT $1,$2,completed_at,row_counts FROM app_meta.source_sync WHERE source='gold'`,[queue.namespace,id]);
  }
  try {
    await db.query(`CREATE SCHEMA app_meta;
      CREATE TABLE app_meta.source_sync(source text PRIMARY KEY,completed_at timestamptz NOT NULL,row_counts jsonb NOT NULL)`);
    for (const sql of ['workbench_gateway_api/deployment/gold-refresh/001_job_checkpoint.sql',
      'database/daily-processing/001_service_runs.sql','database/daily-processing/001_service_runs.sql']) {
      const text=fs.readFileSync(path.resolve(__dirname,'../../..',sql),'utf8').replace(/^\\.*$/gm,'');
      await db.query(text);
    }
    const manual={origin:'Manual',actor};
    await assert.rejects(queue.submit(db,'gold',manual),{status:503});
    for (const job of queue.jobs) await queue.claim(db,job);
    await assert.rejects(queue.submit(db,'cdb',manual),{status:409});
    const schedule={origin:'Scheduled',actor,scheduleKey:'gold-schedule-retry'};
    const [first,replayed]=await Promise.all([queue.submit(db,'gold',schedule),queue.submit(other,'gold',schedule)]);
    assert.deepEqual(first,replayed);
    await assert.rejects(queue.submit(other,'gold',manual),{status:409});
    const gold=await queue.claim(db,'gold');
    assert.equal(gold.id,first.id);
    await publish(gold.id);
    const children=['rws','cdb','client360','mastersearch','pdpa'];
    await queue.finish(db,gold,'succeeded',['Published'],children);
    assert.equal(await queue.claim(db,'pdpa'),undefined);
    for (const job of ['rws','client360','mastersearch']) {
      const run=await queue.claim(db,job);
      assert.equal(run.gold_job,gold.id);
      assert.equal(run.checkpoint.name,gold.id);
      await queue.finish(db,run,'succeeded',['Complete'],children);
    }
    const cdb=await queue.claim(db,'cdb');
    await queue.finish(db,cdb,'failed',['Fixture error'],children);
    assert.equal(await queue.claim(db,'pdpa'),undefined);
    const [failedPdpa]=await queue.history(db,'pdpa');
    assert.equal(failedPdpa.status,'failed');
    await assert.rejects(queue.submit(db,'pdpa',manual),{status:409});

    const publication=(await queue.snapshot(db)).checkpoint;
    const backdated=new Date('2026-01-12T02:00:00.000Z');
    async function recoverBackdated(job,missedRun) {
      await db.query('UPDATE app_meta.processing_run SET started_at=$1 WHERE id=$2',[backdated,missedRun]);
      const request={origin:'Recovery',actor,missedRun,publicationStamp:publication.stamp};
      const queued=await queue.submit(db,job,request);
      const claimed=await queue.claim(db,job);
      assert.equal(claimed.id,queued.id);
      assert.equal(claimed.checkpoint.stamp,publication.stamp);
      assert.equal(claimed.missed_at.toISOString(),backdated.toISOString());
      await queue.finish(db,claimed,'succeeded',['Recovered'],children);
      assert.equal((await queue.history(db,job,queued.id)).origin,'Recovery');
    }
    await recoverBackdated('cdb',cdb.id);
    await assert.rejects(queue.submit(db,'pdpa',{
      origin:'Recovery',actor,missedRun:failedPdpa.id,publicationStamp:publication.stamp,
    }),{status:409});

    const missedRws=await queue.submit(db,'rws',manual);
    await queue.finish(db,await queue.claim(db,'rws'),'interrupted',['Fixture interruption'],children);
    await recoverBackdated('rws',missedRws.id);
    await queue.submit(db,'cdb',manual);
    await queue.finish(db,await queue.claim(db,'cdb'),'warning',['CDB WITH_EXCEPTIONS'],children);
    await recoverBackdated('pdpa',failedPdpa.id);
    const pdpa=await queue.submit(db,'pdpa',manual);
    const pdpaRun=await queue.claim(db,'pdpa');
    assert.equal(pdpaRun.id,pdpa.id);
    assert.equal(pdpaRun.checkpoint.name,gold.id);
    await queue.finish(db,pdpaRun,'succeeded',['PDPA APPLIED'],children);
    const snapshot=await queue.snapshot(db);
    assert.equal(snapshot.pdpaComplete,true);
    assert.equal(snapshot.busy,false);
    assert.equal(snapshot.runs.gold[0].status,'succeeded');
    assert.equal((await queue.history(db,'pdpa',pdpa.id)).lines[0],'PDPA APPLIED');

    const missed=await queue.submit(db,'gold',manual);
    await queue.claim(db,'gold');
    // A new holder of the worker's session lock records the stopped run before claiming another.
    assert.equal(await queue.claim(db,'gold'),undefined);
    assert.equal((await queue.history(db,'gold',missed.id)).status,'interrupted');
    const oldPublication=snapshot.checkpoint.stamp;
    await assert.rejects(queue.submit(db,'gold',{origin:'Recovery',actor,missedRun:missed.id,
      publicationStamp:'2020-01-01 00:00:00+00'}),{status:409});
    const recovery=await queue.submit(db,'gold',{origin:'Recovery',actor,missedRun:missed.id,publicationStamp:oldPublication});
    const recoveryRun=await queue.claim(db,'gold');
    assert.equal(recoveryRun.id,recovery.id);
    await publish(recovery.id);
    await queue.finish(db,recoveryRun,'succeeded',['Recovered'],children);
    assert.equal((await queue.snapshot(db)).busy,false);
    assert.equal(await queue.claim(db,'rws'),undefined);
    console.log('PASS: scheduled retry deduplication, manual dispatch, exact Gold publication, CDB/PDPA dependency, interruption and recovery.');
  } finally { await Promise.allSettled([db.end(),other.end()]); }
}

main().catch(error=>{console.error(error);process.exitCode=1;});
