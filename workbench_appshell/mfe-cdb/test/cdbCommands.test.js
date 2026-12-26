import test from "node:test";
import assert from "node:assert/strict";
import {commandBody,prepareRows} from "../src/utils/cdbCommands.js";
const section={key:"corporate_person",person:true,fields:[{name:"remarks"},{name:"email_address",staticGroup:"email_address"}],rows:[{id:"native-person",values:{remarks:"old",email_address:null},effective:{email_address:"gold@example.invalid"},goldCustomerId:123,idNumber:"ID-001"}]};
const model={type:"corporate",version:"aggregate-version",sections:[section]};
const body=rows=>commandBody({model,rows,creating:false,auditNote:"Verified edit",commandId:"command-one"});

test('read-only GOLD prefilling does not turn static data into a local profile copy',()=>{
 const createModel={type:'corporate',sections:[{key:'account_profile',root:true,rows:[],fields:[{name:'registered_address_line_1',staticGroup:'registered_address'}]}]};
 const rows=prepareRows(createModel,true);rows.account_profile[0].effective={registered_address_line_1:'Authoritative GOLD value'};
 const result=commandBody({model:createModel,rows,creating:true,goldAccountId:17,auditNote:'Create reviewed profile',commandId:'one'});
 assert.deepEqual(result.profile,{});assert.deepEqual(result.changes,[]);assert.equal(result.goldAccountId,17);
});
test("ordinary edits retain native IDs, submit only changed fields and never resend identity links",()=>{
 const rows=prepareRows(model,false);rows.corporate_person[0].values.remarks="new";
 assert.deepEqual(body(rows).changes,[{entity:"corporate_person",id:"native-person",action:"update",values:{remarks:"new"},overrides:{},useGold:[]}]);
 assert.equal(body(rows).version,"aggregate-version");
});
test("an explicit manual null remains a clear instead of falling back to GOLD",()=>{
 const rows=prepareRows(model,false);rows.corporate_person[0].modes.email_address="manual";rows.corporate_person[0].values.email_address=null;
 assert.equal(body(rows).changes[0].overrides.email_address,null);
});
test("return to GOLD is a separate intent without copying a GOLD static value",()=>{
 const rows=prepareRows(model,false);rows.corporate_person[0].modes.email_address="gold";
 assert.deepEqual(body(rows).changes[0].useGold,["email_address"]);assert.deepEqual(body(rows).changes[0].overrides,{});
});
test("unchanged forms make no updates and discarding a new row cannot delete a native record",()=>{
 const rows=prepareRows(model,false);assert.equal(body(rows).changes.length,0);
 rows.corporate_person.push({id:"new-row",isNew:true,deleted:true});assert.equal(body(rows).changes.length,0);
 rows.corporate_person[0].deleted=true;assert.deepEqual(body(rows).changes,[{entity:"corporate_person",id:"native-person",action:"remove"}]);
});
test("DA commands include only the selected branch and retain number components as text",()=>{
 const da={type:"da-sub",sections:[{key:"individual_applicant",person:true,fields:[],rows:[]},{key:"corporate_profile",person:true,fields:[],rows:[]}]};
 const rows={individual_applicant:[{id:"applicant",isNew:true,values:{},modes:{},effective:{},idNumber:"I"}],corporate_profile:[{id:"company",isNew:true,values:{},modes:{},effective:{},idNumber:"C"}]};
 const result=commandBody({model:da,rows,creating:true,daKind:"INDIVIDUAL",numberParts:["01","00002","003"],auditNote:"Create",commandId:"id"});
 assert.deepEqual(result.numberParts,["01","00002","003"]);assert.equal(result.changes.length,1);assert.equal(result.changes[0].entity,"individual_applicant");
});
