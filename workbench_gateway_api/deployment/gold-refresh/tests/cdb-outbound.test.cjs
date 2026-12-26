const assert=require('node:assert/strict');
const {EventEmitter}=require('node:events');
const {Readable}=require('node:stream');
const path=require('node:path');
const test=require('node:test');
const {configuration,runOutbound}=require('../cdb-outbound.cjs');
const {run}=require('../run.cjs');

const date='2026-12-07';
const publication='2026-12-07 02:06:11.55883+00';
const config=configuration({CDB_S3_BUCKET:'fixture-cdb',CDB_S3_REGION:'ap-southeast-1',CDB_S3_OUTBOUND_PREFIX:'outbound/CDB'});
const key='outbound/CDB/ThirdParty_AllClients_20261207.csv';
const ready='outbound/CDB/_runs/2026-12-07/published.json';
const outboundDir=path.resolve(__dirname,'../../../../services/database_jobs/cdb-outbound');

test('publishes the canonical CDB CSV and resumes from the prepared receipt',async()=>{
  const snapshot={gold_run_id:31,processing_date:date,source_business_date:'2026-12-04',cdb_completed_at:'2026-12-07T10:08:00+08:00'};
  const target={async query(sql) {
    if (sql.includes('pg_try_advisory_lock')) return {rows:[{locked:true}]};
    if (sql.includes('third_party_outbound_snapshot')) return {rows:[{snapshot:{...snapshot}}]};
    if (sql.startsWith('DECLARE')) assert.match(sql,/cdb_daily\.third_party_outbound_rows/);
    if (sql.startsWith('FETCH') && ++fetches===1) {
      const row=Array(54).fill(null);
      row[0]='0000007';row[1]='Fixture, Client';
      return {rows:[{row_data:row}]};
    }
    return {rows:[]};
  }};
  const objects=new Map();
  let fetches=0,interrupt=true;
  const store={
    async get(name) {
      const object=objects.get(name);
      return object?{ContentLength:object.bytes.length,Body:{transformToString:async()=>object.bytes.toString()}}:null;
    },
    async putOnce(name,{Body,Metadata}) {
      if (objects.has(name)) return false;
      const bytes=typeof Body==='string'?Buffer.from(Body):Buffer.concat(await Readable.from(Body).toArray());
      objects.set(name,{bytes,Metadata});
      return true;
    },
    async copy(source,name) {
      if (interrupt) throw Error('fixture interruption');
      assert.equal(name,key);
      assert.ok(objects.has(source));
      objects.set(name,objects.get(source));
    },
    async head(name) {
      const {bytes,Metadata}=objects.get(name);
      return {ContentLength:bytes.length,Metadata};
    },
  };
  const exporter=await import('../../../../services/shared_services/batch-export/run.mjs');
  const attempt=()=>runOutbound({target,config,date,log:()=>{},ensureCurrent:()=>{},store,exporter,outboundDir});
  await assert.rejects(attempt(),/fixture interruption/);
  assert.equal(objects.has(ready),false);
  interrupt=false;
  await attempt();
  await attempt();
  assert.equal(fetches,2);
  const lines=objects.get(key).bytes.toString().split('\r\n');
  assert.equal(lines[0].split(',').length,54);
  assert.match(lines[0],/Appoinment_Date/);
  assert.match(lines[1],/^0000007,"Fixture, Client",/);
  assert.equal(JSON.parse(objects.get(ready).bytes).snapshot.gold_run_id,31);
  snapshot.gold_run_id++;
  await assert.rejects(attempt(),{code:'CDB_EXPORT_RECEIPT_CONFLICT'});
});

test('CDB completes only after its outbound delivery and never invokes the Kubernetes API',async()=>{
  const tls='?sslmode=verify-full&sslrootcert=/fixture/ca.pem';
  const env={
    EXPECTED_GOLD_JOB_NAMESPACE:'fixture',EXPECTED_GOLD_JOB_NAME:'gold-fixture',
    EXPECTED_GOLD_SOURCE_COMPLETED_AT:publication,EXPECTED_GOLD_PUBLICATION_DATE:date,
    RDS_CA_FILE:'/fixture/ca.pem',GOLD_PUBLICATION_DATABASE_URL:'postgres://gold_role:fixture@db.invalid/gold'+tls,
    CDB_PROCESSING_DATABASE_URL:'postgres://cdb_role:fixture@db.invalid/cdb'+tls,
    CDB_S3_BUCKET:config.bucket,CDB_S3_REGION:config.region,CDB_S3_OUTBOUND_PREFIX:config.outbound,
    PDPA_DAILY_DISPATCH:'true',
  };
  const checkpoint={
    stage:'GOLD_COMPLETE',is_current:true,source_completed_at:publication,publication_date:date,
    row_counts:{dim_account:1,dim_customer:1,dim_dealer:1,dim_account_marketinfo:1,
      fact_client_add:0,fact_client_change:0,fact_client_delete:0,subs8_datepf:1,subs8_cliadd:1,
      subs8_clichg:1,subs8_clidel:1,rws_subs8_contract:1,rws_subs8_cliadd_day_rows:1,
      rws_subs8_clichg_day_rows:1,rws_subs8_clidel_day_rows:1},
  };
  const events=[];
  const missed='2026-12-04T02:00:00Z';
  let failDelivery=false,dbStatus='APPLIED', recover=false;
  const options={mode:'cdb',env,skipCaReadForTest:true,log:()=>{},
    createClient({connectionString}) {
      const client=new EventEmitter();
      client.connect=async()=>{};
      client.end=async()=>{};
      client.query=async(sql,args)=>{
        if (connectionString.includes('/gold?')) return {rows:[sql.includes('pg_try_advisory_lock')?{locked:true}:checkpoint]};
        // The batch runs as CDB's processing role, a member role of the cdb_role login.
        if (sql.startsWith('SET ROLE')) { assert.equal(sql,'SET ROLE "cdb_batch_runner"'); events.push('role'); return {rows:[]}; }
        assert.match(sql,recover ? /CALL cdb_daily\.recover_missed/ : /CALL cdb_daily\.run_after_gold/);
        assert.deepEqual(args,recover ? [publication,missed] : [publication]);
        events.push('cdb');
        return {rows:[{p_status:dbStatus}]};
      };
      return client;
    },
    async request() { assert.fail('CDB attempted a Kubernetes API request.'); },
    async refreshCopies({sets,publication:copied,target}) {
      assert.deepEqual(sets,['cdb']);
      assert.equal(copied,publication);
      assert.ok(target);
      events.push('copies');
    },
    async runCdbOutbound(delivery) {
      assert.equal(delivery.date,date);
      assert.deepEqual(delivery.config,config);
      events.push('file');
      if (failDelivery) throw Object.assign(Error('fixture delivery error'),{code:'CDB_EXPORT_VERIFY_FAILED'});
    },
  };
  await run(options);
  assert.deepEqual(events.splice(0),['copies','role','cdb','file']);
  dbStatus='ALREADY_PROCESSED';failDelivery=true;
  await assert.rejects(run(options),{code:'CDB_EXPORT_VERIFY_FAILED'});
  assert.deepEqual(events.splice(0),['copies','role','cdb','file']);
  dbStatus='SOURCE_COVERAGE_UNVERIFIED';
  await assert.rejects(run(options),{code:'CDB_SOURCE_COVERAGE_UNVERIFIED'});
  assert.deepEqual(events.splice(0),['copies','role','cdb']);
  recover=true;
  dbStatus='ALREADY_PROCESSED';
  await assert.rejects(run({...options,recovery:{missed,publication:'2026-12-07 00:00:00+00'}}),
    {code:'RECOVERY_PREVIEW_STALE'});
  assert.deepEqual(events,[]);
  await run({...options,recovery:{missed,publication}});
  assert.deepEqual(events,['copies','role','cdb']);
});
