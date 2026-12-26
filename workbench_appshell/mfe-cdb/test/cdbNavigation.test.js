import test from 'node:test';
import assert from 'node:assert/strict';
import {cdbEntry} from '../src/utils/cdbNavigation.js';
const base='/clients/inhouse-systems/cdb';
test('Client 360 CDB links select the native profile or typed create screen without saving',()=>{
 for(const type of ['individual','joint','corporate','estate-trustee'])assert.deepEqual(cdbEntry(`${base}/${type}/create/17`),{type,tab:'Create',id:null,goldAccountId:17});
 assert.equal(cdbEntry(`${base}/third-party/record/00000000-0000-4000-8000-000000000001`).id,'00000000-0000-4000-8000-000000000001');
 assert.equal(cdbEntry(`${base}/corporate`).type,'corporate');assert.equal(cdbEntry(base).tab,'Accounts');
 for(const suffix of ['individual/create/2147483648','da-sub/create/17','corporate/record/invalid','bad/create/17','../individual/create/17','individual/create/0'])assert.ok(cdbEntry(`${base}/${suffix}`).error);
});
test('CDB completion notifications open the correct family and owned export',()=>{
 const id='00000000-0000-4000-8000-000000000001';
 for(const type of ['individual','joint','corporate','third-party','estate-trustee','da-sub'])assert.deepEqual(cdbEntry(`${base}/${type}/reports/exports/${id}`),{type,tab:'Reports',id:null,goldAccountId:null,exportId:id});
 for(const suffix of ['individual/reports/exports/bad','bad/reports/exports/'+id,'individual/reports/exports/'+id+'/extra'])assert.ok(cdbEntry(`${base}/${suffix}`).error);
});
