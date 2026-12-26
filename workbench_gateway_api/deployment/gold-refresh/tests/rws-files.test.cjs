const assert=require('node:assert/strict');
const {test}=require('node:test');
const {readFile}=require('node:fs/promises');
const {Readable}=require('node:stream');
const {configuration,runFiles,s3Store}=require('../rws-files.cjs');
const definition=require('../rws-outbound/definition.json');

const date='2026-12-04';
const config=configuration({RWS_S3_BUCKET:'360-clients',RWS_S3_REGION:'ap-southeast-1',
  RWS_S3_INBOUND_PREFIX:'inbound/RWS',RWS_S3_OUTBOUND_PREFIX:'outbound/RWS'});
const input='inbound/RWS/UTRADE_EIP.csv.20261204';
const detail='outbound/RWS/EIP_clients.csv';
const oms='outbound/RWS/USG_ERPT_FEIPFLG_20261204';

async function fixture() {
  const exporter=await import('../../../../services/shared_services/batch-export/run.mjs');
  const objects=new Map();
  const calls=[];
  const logs=[];
  let cursor=null,fetched=false,exports=0,imported=null,failCopy=false;
  const snapshot={gold_run_id:3,rws_batch_id:'sample',processing_date:date,source_business_date:'2026-12-03'};
  const target={async query(sql,parameters) {
    const text=typeof sql==='string'?sql:sql.text;
    if (text.includes('outbound_snapshot')) {assert.deepEqual(parameters,[date]);return {rows:[{snapshot}]};}
    if (text.includes('import_utrade_file')) {
      assert.equal(parameters[0],date);assert.match(parameters[1],/^[0-9a-f]{64}$/);
      const status=imported?'ALREADY_IMPORTED':'IMPORTED';imported=JSON.parse(parameters[2]);return {rows:[{receipt:{status,staged_rows:1}}]};
    }
    if (text.startsWith('BEGIN')) exports++;
    if (text.startsWith('DECLARE')) {cursor=text.includes('outbound_clients')?'clients':'oms';fetched=false;}
    if (text.startsWith('FETCH') && !fetched) {
      fetched=true;
      return {rows:cursor==='clients'?[['7',null,'quoted, field',null,0,null,null,null,null,null,null]]:[['0000007']]};
    }
    return {rows:[]};
  }};
  const store={
    async get(key){
      calls.push(['get',key]);
      const bytes=objects.get(key)?.bytes;
      return bytes?{ContentLength:bytes.length,Body:{transformToString:async()=>bytes.toString(),transformToByteArray:async()=>bytes}}:null;
    },
    async putOnce(key,value){
      if (objects.has(key)) return false;
      const bytes=typeof value.Body==='string'?Buffer.from(value.Body):await Readable.from(value.Body).toArray().then(Buffer.concat);
      objects.set(key,{bytes,metadata:value.Metadata});return true;
    },
    async copy(source,key){
      calls.push(['copy',key]);
      if (failCopy && key===detail) throw Error('fixture copy interruption');
      const value=objects.get(source);assert.ok(value);objects.set(key,value);
    },
    async head(key){const value=objects.get(key);return {ContentLength:value.bytes.length,Metadata:value.metadata};},
  };
  return {objects,calls,logs,run:()=>runFiles({target,config,date,log:value=>logs.push(value),store,exporter,definition}),
    imports:()=>imported,exportCount:()=>exports,failCopy:value=>{failCopy=value;}};
}

test('checks only today’s exact key and publishes the two expected paths when the input is absent',async()=>{
  const f=await fixture();
  f.objects.set('inbound/RWS/UTRADE_EIP.csv.20261203',{bytes:Buffer.from('old')});
  await f.run();
  assert.deepEqual(f.calls.filter(([,key])=>key.startsWith('inbound/')),[['get',input]]);
  assert.equal(f.imports(),null);
  assert.equal(f.objects.get(oms).bytes.toString(),'0000007\r\n');
  assert.ok(f.objects.get(detail).bytes.toString().includes('"quoted, field"'));
  assert.ok(f.objects.has('outbound/RWS/_runs/2026-12-04/published.json'));
});

test('validates CSV and resumes from its durable prepared receipt after a failed copy',async()=>{
  const f=await fixture();
  f.objects.set(input,{bytes:Buffer.from('0000007,"Surname, Given",,mail@example.invalid,1,raw\r\n')});
  f.failCopy(true);
  await assert.rejects(f.run(),/fixture copy interruption/);
  assert.equal(f.objects.has('outbound/RWS/_runs/2026-12-04/published.json'),false);
  f.failCopy(false);
  await f.run();await f.run();
  assert.equal(f.exportCount(),1);
  assert.deepEqual(f.imports(),[{acctno:'0000007',name:'Surname, Given',nric:'',email:'mail@example.invalid',channel:'1',ack:'raw'}]);
  assert.equal(f.calls.filter(([action])=>action==='copy').length,4);
  assert.match(f.logs.at(-1),/ALREADY_PUBLISHED/);
});

test('rejects malformed inbound data before exporting',async()=>{
  const f=await fixture();
  f.objects.set(input,{bytes:Buffer.from('7,too,few\r\n')});
  await assert.rejects(f.run(),{code:'RWS_UTRADE_COLUMNS'});
  assert.equal(f.exportCount(),0);
});

test('distinguishes an absent private S3 key from a denial for an existing key',async()=>{
  const error=Object.assign(Error('denied'),{$metadata:{httpStatusCode:403}});
  let contents=[];
  const store=s3Store(config,{async send(command){
    if (command.constructor.name==='GetObjectCommand') {assert.equal(command.input.Key,input);throw error;}
    assert.equal(command.constructor.name,'ListObjectsV2Command');
    assert.deepEqual(command.input,{Bucket:'360-clients',Prefix:input,MaxKeys:1});
    return {Contents:contents};
  }});
  assert.equal(await store.get(input),null);
  contents=[{Key:input}];
  await assert.rejects(store.get(input),error);
});
