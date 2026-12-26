import test from 'node:test';
import assert from 'node:assert/strict';
import {cdbCreatePath,cdbRecordPath,cdbRiskFlag} from '../src/utils/cdbNavigation.js';
test('CDB actions preserve native record IDs and the server-selected account family',()=>{
 for(const type of ['individual','joint','corporate','estate-trustee'])assert.equal(cdbCreatePath({type,goldAccountId:17}),`/clients/inhouse-systems/cdb/${type}/create/17`);
 assert.equal(cdbRecordPath({type:'third-party',id:'00000000-0000-4000-8000-000000000001'}),'/clients/inhouse-systems/cdb/third-party/record/00000000-0000-4000-8000-000000000001');
 for(const value of [{type:null,goldAccountId:17},{type:'da-sub',goldAccountId:17},{type:'individual',goldAccountId:'../17'},{type:'individual',goldAccountId:'2147483648'}])assert.equal(cdbCreatePath(value),null);
 assert.equal(cdbRecordPath({type:'individual',id:'../record'}),null);
 assert.deepEqual([true,false,null].map(cdbRiskFlag),['High','Standard','Not recorded']);
});
