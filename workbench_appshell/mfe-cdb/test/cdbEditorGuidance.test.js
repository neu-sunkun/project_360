import test from 'node:test';
import assert from 'node:assert/strict';
import {editorIssues,creationRequirements} from '../src/utils/cdbEditorGuidance.js';
const person={key:'authorisation',label:'Authorised person',person:true,fields:[{name:'authorisation_status',label:'Authorisation status',required:true},{name:'full_name',staticGroup:'full_name'}]};
const base={model:{type:'third-party',sections:[person]},rows:{authorisation:[]},creating:true,goldReady:true,numberParts:[],auditNote:'Reviewed'};
test('third party requires an account and a person, but that person need not exist in GOLD',()=>{
  assert.ok(editorIssues(base).some(i=>i.area==='People'));
  const row={isNew:true,manualIdentity:true,idNumber:'MANUAL-ID',values:{full_name:'Manual person',authorisation_status:'ACTIVE'}};
  assert.deepEqual(editorIssues({...base,rows:{authorisation:[row]}}),[]);
  assert.match(creationRequirements('third-party'),/entered manually/);
});
test('validation finds missing required fields across hidden sections and ignores removed rows',()=>{
  const row={isNew:true,goldCustomerId:123,values:{}};
  const issues=editorIssues({...base,rows:{authorisation:[row]},goldReady:false,auditNote:'ab'});
  assert.deepEqual(issues.map(i=>i.area),['Identity','People','Audit note']);
  assert.ok(issues.some(i=>i.message.includes('Authorisation status')));
  assert.ok(!editorIssues({...base,rows:{authorisation:[{...row,deleted:true}]}}).some(i=>i.message.includes('Authorisation status')));
});
test('audit notes use the service character limit rather than an invented word count',()=>{
  const model={type:'individual',sections:[]};
  assert.deepEqual(editorIssues({...base,model,rows:{},auditNote:'abc'}),[]);
  assert.ok(editorIssues({...base,model,rows:{},auditNote:' a '}).some(i=>i.area==='Audit note'));
  assert.ok(editorIssues({...base,model,rows:{},auditNote:'x'.repeat(2001)}).some(i=>i.area==='Audit note'));
});
test('DA requirements follow the selected branch and preserve optional sections',()=>{
  const model={type:'da-sub',sections:[{...person,key:'individual_applicant',label:'Applicant',fields:[]},{...person,key:'corporate_profile',label:'Company',fields:[]}]};
  const input={...base,model,rows:{individual_applicant:[{isNew:true,goldCustomerId:123,values:{}}]},numberParts:['01','00002','003'],daKind:'INDIVIDUAL'};
  assert.deepEqual(editorIssues(input),[]);
  assert.ok(editorIssues({...input,daKind:'CORPORATE'}).some(i=>i.message.includes('company')));
});
