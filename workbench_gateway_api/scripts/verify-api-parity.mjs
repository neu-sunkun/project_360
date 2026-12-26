// Signed, isolated fixture identity; live gold/CARS reads only. PIF uses private container files.
// Requires the frozen Node migration-reference image and built Java image, plus the existing Docker network.
import { createServer } from 'node:http';
import { generateKeyPairSync, randomUUID, sign } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
const root=fileURLToPath(new URL('../',import.meta.url));
const {privateKey,publicKey}=generateKeyPairSync('rsa',{modulusLength:2048});
const jwk={...publicKey.export({format:'jwk'}),kid:'fixture-key',alg:'RS256',use:'sig'};
const jwks=createServer((req,res)=>{res.writeHead(200,{'Content-Type':'application/json'});res.end(JSON.stringify({keys:[jwk]}));});
await new Promise(resolve=>jwks.listen(0,'0.0.0.0',resolve));
const keys=`http://host.docker.internal:${jwks.address().port}/keys`;
const issuer='http://fixture.workbench.invalid/realm',audience='workbench-contract-fixture';
const oid=randomUUID(),issued=Math.floor(Date.now()/1000);
function token(roles=['sup'],subject=oid){const encode=value=>Buffer.from(JSON.stringify(value)).toString('base64url');const header=encode({alg:'RS256',kid:'fixture-key'}),payload=encode({iss:issuer,aud:audience,sub:subject,oid:subject,iat:issued,exp:issued+3600,roles,name:'Fixture Operator',preferred_username:'fixture@example.invalid'}),input=`${header}.${payload}`;return `${input}.${sign('RSA-SHA256',Buffer.from(input),privateKey).toString('base64url')}`;}
const docker=(args,env={})=>execFileSync('docker',args,{cwd:root,env:{...process.env,...env},stdio:['ignore','pipe','pipe'],encoding:'utf8'});
const fixtureEnv={WORKBENCH_API_ALIAS:'backend-shadow',WORKBENCH_BACKEND_PORT:'4100',EXPORT_WORKER_DISABLED:'true',TEST_JWKS_URI:keys};
const compose=['compose','-p','workbench_backend_shadow','-f','docker-compose.yml','-f','compose/test-auth.yml'];
const nodeName='workbench-node-contract-fixture';
const referenceImage=process.env.NODE_REFERENCE_IMAGE||'workbench-node-migration-reference';
let nodeStarted=false;
let checks=0;
async function request(port,path,{method='GET',body,roles,subject}={}){const response=await fetch(`http://localhost:${port}${path}`,{method,headers:{Authorization:`Bearer ${token(roles,subject)}`,...(body?{'Content-Type':'application/json'}:{})},...(body?{body:JSON.stringify(body)}:{})});const text=await response.text();return {status:response.status,body:response.headers.get('Content-Type')?.includes('json')?JSON.parse(text):text};}
function differences(a,b,prefix='body',out=[]){if(Object.is(a,b))return out;if(a&&b&&typeof a==='object'&&typeof b==='object'){for(const key of new Set([...Object.keys(a),...Object.keys(b)])){if(out.length>=8)break;differences(a[key],b[key],`${prefix}.${key}`,out);}}else out.push(prefix);return out;}
async function same(path,options){const [node,java]=await Promise.all([request(4200,path,options),request(4100,path,options)]);const label=path.split('?')[0].replace(/\d+/g,':id');assert.equal(java.status,node.status,`${label}: HTTP status`);assert.deepEqual(java.body,node.body,`${label}: response contract differs (${differences(node.body,java.body).join(', ')})`);checks++;return java.body;}
try{
  docker([...compose,'up','-d','--no-build','--wait','--wait-timeout','120','api'],fixtureEnv);
  docker(['run','-d','--name',nodeName,'--network','workbench_appshell_default','-p','4200:4000','--env-file','.env.local','-e','AUTH_PROVIDERS=keycloak','-e','BYPASS_AUTH=false','-e','ENTRA_DEV_DEFAULT_ROLE=','-e',`KEYCLOAK_ISSUER=${issuer}`,'-e',`KEYCLOAK_JWKS_URI=${keys}`,'-e',`KEYCLOAK_API_AUDIENCE=${audience}`,'-e','REDIS_URL=','-e','MASTER_SEARCH_STORE_URL=postgresql://workbench:workbench_local_only@search-db:5432/workbench','-e','PIF_DATA_FILE=/app/fixture-pif/submissions.json','--entrypoint','node',referenceImage,'-e',"require('./src/exports/masterSearchReport').registerMasterSearchReport();require('./src/exports/pdpaAuditReport').registerPdpaAuditReport();require('./src/app').createApp({watch:false}).app.listen(4000)" ]);nodeStarted=true;
  for(let i=0;i<50;i++){try{if((await fetch('http://localhost:4200/health')).ok)break;}catch{}await new Promise(resolve=>setTimeout(resolve,200));}
  await same('/api/modules');
  await same('/api/notifications/summary');
  await same('/api/master-search/columns');
  await same('/api/client-information/account-categories');
  const clients=await same('/api/client-information/clients?size=2');
  if(clients.items.length){const first=clients.items[0];await same(`/api/client-information/accounts/${encodeURIComponent(first.accountId)}`);if(first.clientId)await same(`/api/client-information/clients/by-account/${encodeURIComponent(first.accountId)}`);}
  const pdpa=await same('/api/inhouse-systems/pdpa/accounts?size=2');
  await same('/api/inhouse-systems/pdpa/account-groups');
  if(pdpa.items.length){const first=pdpa.items[0];await same(`/api/inhouse-systems/pdpa/existing-accounts/consent?accountNumber=${encodeURIComponent(first.accountNumber)}${first.applicantIndex==null?'':`&applicantIndex=${first.applicantIndex}`}`);}
  await same('/api/inhouse-systems/pdpa/audit-history/search',{method:'POST',body:{size:2}});
  for(const path of ['/api/exports/reports','/api/pif','/api/services/pif/pif','/api/reporting/reports','/api/reporting/reports/trade-activity','/api/reporting/reports/trade-activity/data?filter.clientName=acme&sortBy=quantity&sortDir=asc&pageSize=5','/api/reporting/reports/client-accounts-summary/data?pageSize=5','/api/reporting/reports/trade-activity/export?filter.side=BUY'])await same(path);
  for(const port of [4100,4200]){
    const invalid=await request(port,'/api/pif',{method:'POST',body:{},roles:['tr']});assert.equal(invalid.status,400);
    const created=await request(port,'/api/pif',{method:'POST',roles:['tr'],body:{clients:[{id:'TEST',name:'Fixture Client',email:'fixture@example.invalid'}],instrument:'TEST.EQ',orderType:'buy',quantity:1,priceType:'market',tradeDate:'2026-10-12'}});assert.equal(created.status,201);assert.equal(created.body.status,'Pending Verification');
    const unique=created.body.uniqueId;assert.equal((await request(port,`/api/pif/${unique}/history`,{roles:['tr'],subject:randomUUID()})).status,403);
    assert.equal((await request(port,`/api/pif/${unique}/verify`,{method:'POST',roles:['pwm'],body:{outcome:'Verified'}})).status,200);
    assert.equal((await request(port,`/api/pif/${unique}/verify`,{method:'POST',roles:['pwm'],body:{outcome:'Verified'}})).status,409);checks++;
  }
  if(process.env.PLAYWRIGHT_MODULE_PATH){const {verifyUiApi}=await import('./verify-ui-api.mjs');await verifyUiApi({token:token(),backendUrl:'http://localhost:4100'});}
  const sessionResponse=await fetch('http://localhost:4100/api/auth/session',{headers:{Authorization:`Bearer ${token()}`}});
  assert.equal(sessionResponse.status,200);
  const sessionId=sessionResponse.headers.get('x-session-id');assert.ok(sessionId);
  const controller=new AbortController();
  try{
    const response=await fetch('http://localhost:4100/api/notifications/stream',{headers:{Authorization:`Bearer ${token()}`,'x-session-id':sessionId},signal:controller.signal});
    assert.equal(response.status,200);const chunk=await response.body.getReader().read();assert.match(new TextDecoder().decode(chunk.value),/event:notifications|event: notifications/);checks++;
  }finally{controller.abort();}
  console.log(`PASS ${checks} signed API parity/functional checks; actual client/CARS records were read-only`);
}catch(error){console.error(`FAIL API verification: ${error.message.split('\n')[0]}`);process.exitCode=1;}
finally{
  if(nodeStarted){
    try{docker(['exec','-e',`FIXTURE_OWNER=keycloak:${oid}`,nodeName,'node','-e',"const {Client}=require('pg');const db=new Client({connectionString:process.env.MASTER_SEARCH_STORE_URL});db.connect().then(()=>db.query('delete from master_search_history where owner_key=$1',[process.env.FIXTURE_OWNER])).finally(()=>db.end())"]);}catch{console.error('Fixture history cleanup could not complete; inspect only the generated fixture owner.');process.exitCode=1;}
    docker(['rm','-f',nodeName]);
  }
  await new Promise(resolve=>jwks.close(resolve));
}
