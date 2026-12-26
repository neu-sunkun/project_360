import { activeSections } from './cdbCommands.js';
export const AUDIT_NOTE_MIN = 3;
export const AUDIT_NOTE_MAX = 2000;
export const editorArea=section=>section.root?'Account':section.person?'People':section.key.endsWith('risk_assessment')?'Risk assessments':'Other details';
export function creationRequirements(type,daKind) {
  if(type==='third-party')return 'Select the account in GOLD and add at least one authorised person. The person can come from GOLD or be entered manually if absent.';
  if(type==='da-sub')return `Enter all three DA number components and add ${daKind==='CORPORATE'?'the company':'at least one applicant'} under People. Use GOLD for their details where available.`;
  if(type==='joint')return 'Select a GOLD account with at least two linked holders. Its verified holders are added automatically.';
  return 'Select the account in GOLD. Additional declarations, people and risk assignments are optional unless required for your review.';
}
const blank=value=>value==null||typeof value==='string'&&!value.trim();
export function editorIssues({model,rows,creating,daKind,numberParts,goldReady,auditNote}) {
  const issues=[];
  if(creating&&model.type!=='da-sub'&&!goldReady)issues.push({area:'Identity',message:'Select an account from the GOLD suggestions.'});
  if(creating&&model.type==='da-sub'&&numberParts.some(blank))issues.push({area:'Identity',message:'Enter all three DA number components.'});
  const needed=creating&&model.type==='third-party'?'authorisation':creating&&model.type==='da-sub'?(daKind==='CORPORATE'?'corporate_profile':'individual_applicant'):null;
  if(needed&&!(rows[needed]||[]).some(row=>!row.deleted))issues.push({area:'People',message:needed==='authorisation'?'Add at least one authorised person.':needed==='corporate_profile'?'Add the DA company.':'Add at least one DA applicant.'});
  for(const section of activeSections(model,creating,daKind))for(const row of rows[section.key]||[]){
    if(row.deleted)continue;
    const area=editorArea(section);
    if(row.isNew&&section.person&&!row.goldCustomerId){
      if(!row.manualIdentity)issues.push({area,message:`${section.label}: select a person / company from GOLD, or choose “absent from GOLD”.`});
      else if(blank(row.idNumber)||blank(row.values.full_name))issues.push({area,message:`${section.label}: ID / registration number and full name are required for a manual entry.`});
    }
    for(const field of section.fields)if(field.required&&!field.staticGroup&&blank(row.values[field.name]))issues.push({area,message:`${section.label}: ${field.label} is required.`});
  }
  if(auditNote.trim().length<AUDIT_NOTE_MIN||auditNote.length>AUDIT_NOTE_MAX)issues.push({area:'Audit note',message:'Enter an audit note of 3–2,000 characters explaining the change.'});
  return issues;
}
