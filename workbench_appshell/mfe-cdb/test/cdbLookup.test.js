import test from 'node:test';
import assert from 'node:assert/strict';
import {createLookupSearch,LOOKUP_DELAY_MS} from '../src/utils/cdbLookup.js';
const settle=()=>new Promise(resolve=>setImmediate(resolve));

test('creation account type is sent to the owning service without changing prefix search',async t=>{
 t.mock.timers.enable({apis:['setTimeout']});const calls=[];
 const finder=createLookupSearch({get:async(path,config)=>{calls.push(config.params);return {data:[]};}},'accounts',()=>{},'corporate');
 finder.update('1123');t.mock.timers.tick(LOOKUP_DELAY_MS);await settle();assert.deepEqual(calls,[{kind:'accounts',query:'1123',type:'corporate'}]);finder.dispose();
});
test('lookups wait for three trimmed characters and debounce rapid typing',async t=>{
  t.mock.timers.enable({apis:['setTimeout']});const calls=[],states=[];
  const finder=createLookupSearch({get:async(path,config)=>{calls.push({path,...config.params});return {data:[]};}},'accounts',state=>states.push(state));
  finder.update(' ab ');t.mock.timers.tick(1000);assert.equal(calls.length,0);
  finder.update('abc');t.mock.timers.tick(LOOKUP_DELAY_MS-1);assert.equal(calls.length,0);
  finder.update(' abcd ');t.mock.timers.tick(LOOKUP_DELAY_MS);await settle();
  assert.deepEqual(calls,[{path:'/cdb/lookup',kind:'accounts',query:'abcd'}]);assert.equal(states.at(-1).loading,false);finder.dispose();
});
test('obsolete responses cannot replace a newer suggestion list even if abort is ignored',async t=>{
  t.mock.timers.enable({apis:['setTimeout']});const requests=[],states=[];
  const finder=createLookupSearch({get:(path,config)=>new Promise(resolve=>requests.push({resolve,signal:config.signal}))},'customers',state=>states.push(state));
  finder.update('old');t.mock.timers.tick(LOOKUP_DELAY_MS);finder.update('new');assert.equal(requests[0].signal.aborted,true);t.mock.timers.tick(LOOKUP_DELAY_MS);
  requests[1].resolve({data:[{id:2}]});await settle();requests[0].resolve({data:[{id:1}]});await settle();
  assert.deepEqual(states.at(-1).items,[{id:2}]);assert.equal(states.at(-1).query,'new');finder.dispose();
});
test('shortened input, disabled lookup and unmount cancel pending work and clear suggestions',async t=>{
  t.mock.timers.enable({apis:['setTimeout']});let calls=0;const states=[];
  const finder=createLookupSearch({get:async()=>{calls++;return {data:[{id:1}]};}},'dealers',state=>states.push(state));
  finder.update('abc');finder.update('ab');t.mock.timers.tick(1000);assert.equal(calls,0);assert.deepEqual(states.at(-1).items,[]);
  finder.update('abc',false);t.mock.timers.tick(1000);assert.equal(calls,0);
  finder.update('abc');finder.dispose();t.mock.timers.tick(1000);assert.equal(calls,0);
});
