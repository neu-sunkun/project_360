import React, { useEffect, useId, useRef, useState } from "react";
import useCdbRead from "./useCdbRead";
import { activeSections, commandBody, emptyRow, prepareRows } from "./utils/cdbCommands";
import GoldFinder from "./GoldFinder";
import FieldHelp from "./FieldHelp";
import { AUDIT_NOTE_MIN, AUDIT_NOTE_MAX, creationRequirements, editorArea, editorIssues } from "./utils/cdbEditorGuidance";

const typeLabels={individual:"Individual",joint:"Joint",corporate:"Corporate","third-party":"Third Party","estate-trustee":"Estate & Trustee","da-sub":"DA Sub Account"};
const names={account:"Account details",account_profile:"Account details",estate_profile:"Estate details",corporate_profile:"DA company",holder:"Joint holders",individual_applicant:"DA individual applicants",corporate_person:"Corporate people",authorisation:"Authorised third parties",trustee_assignment:"Trustees / administrators",risk_assessment:"AML/CFT risks",tax_risk_assessment:"Tax risks",account_risk_assessment:"Account AML/CFT risks",account_tax_risk_assessment:"Account tax risks",holder_risk_assessment:"Holder AML/CFT risks",holder_tax_risk_assessment:"Holder tax risks",person_risk_assessment:"Person AML/CFT risks",person_tax_risk_assessment:"Person tax risks",trustee_risk_assessment:"Trustee AML/CFT risks",trustee_tax_risk_assessment:"Trustee tax risks",individual_risk_assessment:"Applicant AML/CFT risks",individual_tax_risk_assessment:"Applicant tax risks",corporate_risk_assessment:"Company AML/CFT risks",corporate_tax_risk_assessment:"Company tax risks"};
const groupLabels={full_name:"Full name",contact_number:"Contact number",date_of_birth:"Date of birth",email_address:"Email address",nationality:"Nationality",address:"Address",employer_address:"Employer address",registered_address:"Registered address",id_expiry_date:"ID expiry",date_of_incorporation:"Date of incorporation"};
const caption=s=>names[s.key]||s.label;
const category=editorArea;
const labelRow=(row,index)=>row.values?.full_name||row.effective?.full_name||row.idNumber||row.label||`Record ${index+1}`;
const errorText=e=>e?.response?.data?.error||"CDB could not complete this request. Retry when the connection is available.";

export default function CdbEditor({apiClient,type,accountId,initialGoldAccountId=null,initialArea="Account",onClose,onSaved,onNavigationChange}) {
  const result=useCdbRead(apiClient,accountId?`/cdb/accounts/${type}/${accountId}/editor`:"/cdb/editor",accountId?{}:{type});
  if(result.loading)return <p className="cdb-state" role="status">Loading record editor…</p>;
  if(result.error)return <div className="cdb-notice cdb-error" role="alert">The editor could not be loaded.<button onClick={result.retry}>Retry</button><button onClick={onClose}>Back</button></div>;
  if(!result.data)return null;
  return <EditorForm key={`${type}:${accountId||"new"}:${result.data.version||"create"}`} apiClient={apiClient} model={result.data} creating={!accountId} initialGoldAccountId={initialGoldAccountId} initialArea={initialArea} onClose={onClose} onSaved={onSaved} onReload={result.retry} onNavigationChange={onNavigationChange}/>;
}

function EditorForm({apiClient,model,creating,initialGoldAccountId,initialArea,onClose,onSaved,onReload,onNavigationChange}) {
  const [rows,setRows]=useState(()=>prepareRows(model,creating)),[area,setArea]=useState(creating&&model.type==='third-party'?'People':initialArea),[dirty,setDirty]=useState(false);
  const [goldAccount,setGoldAccount]=useState(()=>creating&&initialGoldAccountId?{id:initialGoldAccountId}:null),[daKind,setDaKind]=useState(model.daKind||"INDIVIDUAL"),[parts,setParts]=useState(["","",""]),[note,setNote]=useState("");
  const [phase,setPhase]=useState("editing"),[failure,setFailure]=useState(null),[pendingCommand,setPendingCommand]=useState(null);
  const [attempted,setAttempted]=useState(false),[noteTouched,setNoteTouched]=useState(false);
  const editor=useRef(null),dialog=useRef(null),mounted=useRef(true),validationRef=useRef(null),identityRef=useRef(null),auditRef=useRef(null);
  const gold=useCdbRead(apiClient,creating&&model.type!=="da-sub"&&goldAccount?`/cdb/gold-accounts/${goldAccount.id}/preview`:null,{type:model.type});
  const chooseGoldAccount=item=>{setGoldAccount(item);if(item)setDirty(true);setRows(previous=>Object.fromEntries(model.sections.map(section=>[section.key,!section.root?previous[section.key]:(previous[section.key]||[]).map(row=>({...row,values:Object.fromEntries(Object.entries(row.values).filter(([name])=>!section.fields.some(f=>f.name===name&&f.staticGroup))),effective:{},modes:{}}))])));};
  const sections=activeSections(model,creating,daKind),busy=phase==="saving",uncertain=phase==="uncertain";
  const issues=attempted?editorIssues({model,rows,creating,daKind,numberParts:parts,goldReady:!!gold.data&&!gold.loading,auditNote:note}):[];
  useEffect(()=>{onNavigationChange?.(()=>!busy&&!uncertain&&(!dirty||window.confirm('Discard unsaved CDB changes?')),busy||uncertain);return ()=>onNavigationChange?.(null,false);},[dirty,busy,uncertain,onNavigationChange]);
  useEffect(()=>{mounted.current=true;return ()=>{mounted.current=false;};},[]);
  useEffect(()=>{
    const warn=e=>{if(dirty){e.preventDefault();e.returnValue="";}};
    const guard=e=>{if(!dirty||busy||!e.target.closest?.('a[href]')||editor.current?.contains(e.target))return;if(!window.confirm("Leave this editor and discard unsaved changes?")){e.preventDefault();e.stopImmediatePropagation();}};
    window.addEventListener("beforeunload",warn);document.addEventListener("click",guard,true);
    return ()=>{window.removeEventListener("beforeunload",warn);document.removeEventListener("click",guard,true);};
  },[dirty,busy]);
  useEffect(()=>{if((busy||uncertain)&&!dialog.current?.open)dialog.current?.showModal();else if(!busy&&!uncertain&&dialog.current?.open)dialog.current.close();},[busy,uncertain]);
  const update=(key,id,change)=>{setDirty(true);setRows(previous=>({...previous,[key]:previous[key].map(row=>row.id===id?change(row):row)}));};
  const close=()=>{if(!busy&&!uncertain&&(!dirty||window.confirm("Discard unsaved CDB changes?")))onClose();};
  const add=section=>{setDirty(true);setRows(previous=>({...previous,[section.key]:[...(previous[section.key]||[]),emptyRow(section)]}));};
  const save=async command=>{
    setPhase("saving");setFailure(null);
    try{
      const path=creating?`/cdb/accounts/${model.type}`:`/cdb/accounts/${model.type}/${model.accountId}/changes`;
      const {data}=await apiClient.post(path,command,{timeout:60000});
      if(!mounted.current)return;setDirty(false);setPhase("saved");onSaved({id:data.accountId,type:data.type,operationId:data.operationId});
    }catch(error){
      if(!mounted.current)return;
      const status=error?.response?.status,ambiguous=!status||status>=500;
      setPhase(ambiguous?"uncertain":"editing");setFailure({message:errorText(error),conflict:error?.response?.data?.code==="CDB_CONFLICT"});
    }
  };
  const submit=event=>{
    event.preventDefault();if(busy||uncertain)return;
    setAttempted(true);
    const missing=editorIssues({model,rows,creating,daKind,numberParts:parts,goldReady:!!gold.data&&!gold.loading,auditNote:note});
    if(missing.length){if(['Account','People','Risk assessments','Other details'].includes(missing[0].area))setArea(missing[0].area);requestAnimationFrame(()=>validationRef.current?.focus());return;}
    const body=commandBody({model,rows,creating,daKind,numberParts:parts,goldAccountId:goldAccount?.id,auditNote:note,commandId:crypto.randomUUID()});
    if(!creating&&!body.changes.length){setFailure({message:"There are no changes to save."});return;}
    setPendingCommand(body);save(body);
  };
  const check=async()=>{
    if(!pendingCommand)return;setPhase("saving");
    try{const {data}=await apiClient.get(`/cdb/commands/${pendingCommand.commandId}`);if(data.committed){setDirty(false);setPhase("saved");onSaved({id:data.accountId,type:data.type,operationId:data.operationId});}else{setPhase("uncertain");setFailure({message:"No committed save was found. Retry the same saved request to complete it safely."});}}
    catch(error){setPhase("uncertain");setFailure({message:errorText(error)});}
  };
  const hasPending=Object.values(rows).flat().some(row=>!row.deleted&&row.goldLoading);
  const noteInvalid=(attempted||noteTouched)&&note.trim().length<AUDIT_NOTE_MIN;
  const requiredPeople=creating&&(model.type==='third-party'||model.type==='da-sub');
  return <div ref={editor} className="cdb-editor">
    <button className="cdb-back" type="button" disabled={busy||uncertain} onClick={close}>Back to {creating?"accounts":"record"}</button>
    <header className="cdb-editor-heading"><div><h3>{creating?"Create":"Edit"} {typeLabels[model.type]} record</h3><p className="cdb-field-hint">{creating?creationRequirements(model.type,daKind):`Account ${model.accountNumber} · Existing identities and links are retained.`}</p></div><span className="cdb-pill good">Audited changes</span></header>
    <div className="cdb-form-guide"><span><span className="cdb-required">*</span> Required to save. Unmarked fields are optional.</span><FieldHelp label="required and optional fields">An added person or supporting row must have its own required fields completed. Leave optional sections empty when they do not apply. GOLD details stay read-only unless you explicitly choose an approved manual override.</FieldHelp></div>
    {issues.length>0&&<div ref={validationRef} tabIndex={-1} role="alert" className="cdb-validation"><strong>Complete the required details</strong><ul>{issues.map((issue,index)=><li key={index}><button type="button" className="cdb-link" onClick={()=>{if(issue.area==='Identity')identityRef.current?.scrollIntoView({block:'start'});else if(issue.area==='Audit note')auditRef.current?.focus();else setArea(issue.area);}}>{issue.area}: {issue.message}</button></li>)}</ul></div>}
    {failure&&<div role="alert" className="cdb-notice cdb-error"><div><p>{failure.message}</p>{failure.conflict&&<button type="button" onClick={()=>{if(window.confirm("Reload the current record? This discards your unsaved form values."))onReload();}}>Reload current record</button>}</div></div>}
    {uncertain&&<div className="cdb-notice" role="status"><p>Your form and original save request are retained. Editing is locked until the outcome is resolved.</p><div className="cdb-buttons"><button type="button" onClick={check}>Check save status</button><button type="button" onClick={()=>save(pendingCommand)}>Retry same save</button></div></div>}
    <form onSubmit={submit} noValidate>
      <fieldset className="cdb-editor-fieldset" disabled={busy||uncertain}>
        {creating&&<section ref={identityRef} className="cdb-panel"><h3>Account identity</h3>
          {model.type==="da-sub"?<>
            <label className="cdb-field"><span>DA kind <span className="cdb-required">*</span></span><select required value={daKind} onChange={e=>{setDaKind(e.target.value);setDirty(true);}}><option value="INDIVIDUAL">Individual</option><option value="CORPORATE">Corporate</option></select></label>
            <div className="cdb-editor-grid">{parts.map((part,i)=><label key={i}><span>DA number component {i+1} <span className="cdb-required">*</span></span><input required maxLength={40} value={part} onChange={e=>{setParts(v=>v.map((p,n)=>n===i?e.target.value:p));setDirty(true);}}/></label>)}</div>
            <p className="cdb-field-hint">Retain leading zeros. These three components form the DA account number.</p>
          </>:<>
            <GoldFinder apiClient={apiClient} kind="accounts" accountType={['individual','joint','corporate'].includes(model.type)?model.type:undefined} title="Find account in GOLD" required help="Select an existing GOLD account to identify this CDB record. The account identity is read-only. Associated people can be entered manually where the approved fields allow it." selected={gold.data||goldAccount} onClear={()=>chooseGoldAccount(null)} onSelect={chooseGoldAccount}/>
            {gold.loading&&<p role="status">Loading GOLD account…</p>}{gold.error&&<p role="alert">The GOLD account could not be loaded. Select it again before saving.</p>}
            {gold.data&&<div className="cdb-compact"><h4>{gold.data.number} · {gold.data.name}</h4><p>GOLD account identity is read-only.</p>{gold.data.members?.map(p=><div className="cdb-compact" key={p.id}><h4>{p.name} · {p.idNumber}</h4>{p.details&&<dl className="cdb-summary">{[[p.kind==='2'?"Date of incorporation":"Date of birth",p.kind==='2'?p.details.dateOfIncorporation:p.details.dateOfBirth],["Nationality",p.kind==='2'?null:p.details.nationality],["Contact number",p.details.contactNumber],["Email address",p.details.email],[p.details.addressKind==='mailing'?"Mailing address":"Residential address",p.details.address],["Postal code / state / country",[p.details.postalCode,p.details.state,p.details.country].filter(Boolean).join(' · ')]].filter(([,value])=>value!=null&&value!=='').map(([label,value])=><div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>}</div>)}{model.type==="joint"&&<p className="cdb-field-hint">All verified GOLD holders are linked automatically. Save this record before editing individual holders.</p>}</div>}
          </>}
        </section>}
        <div className="cdb-tabs" aria-label="Record editor sections">{["Account","People","Risk assessments","Other details"].map(name=><button key={name} type="button" aria-pressed={area===name} onClick={()=>setArea(name)}>{name}{name==='People'&&requiredPeople&&<span className="cdb-required" aria-label="required"> *</span>}</button>)}</div>
        {sections.filter(s=>category(s)===area).map(section=>{
          const visible=(rows[section.key]||[]).filter(r=>!r.deleted),jointCreate=creating&&model.type==="joint"&&section.key==="holder";
          const mandatorySection=creating&&(model.type==='third-party'&&section.key==='authorisation'||model.type==='da-sub'&&section.key===(daKind==='CORPORATE'?'corporate_profile':'individual_applicant'));
          return <section className="cdb-panel" key={section.key}><div className="cdb-panel-heading"><h3>{caption(section)}</h3>{!section.root&&!jointCreate&&!(section.key==="corporate_profile"&&visible.length)&&<button type="button" onClick={()=>add(section)}>Add {section.person?"person":"record"}</button>}</div>
            {jointCreate?<p className="cdb-muted">Holders are created from the selected GOLD account. Save the account before editing individual holders.</p>:!visible.length?<p className="cdb-field-hint">{mandatorySection?"Add the required person / company here. A GOLD match is preferred; manual entry is available when absent.":"Optional section. Add a row only if it applies; its marked fields then become required."}</p>:visible.map((row,i)=><RowEditor key={row.id||"profile"} apiClient={apiClient} model={model} section={section} row={creating&&section.root?{...row,effective:gold.data?.rootStatic?.[section.key]||{},goldLoading:gold.loading}:row} index={i} rows={rows} onChange={fn=>update(section.key,row.id,fn)} onRemove={()=>update(section.key,row.id,r=>({...r,deleted:true}))}/>)}
          </section>;
        })}
        {!sections.some(s=>category(s)===area)&&<p className="cdb-state">There are no editable sections in this area for this account type.</p>}
        <section className="cdb-panel">
          <div className="cdb-label-row"><label htmlFor="cdb-audit-note">Audit note <span className="cdb-required">*</span></label><FieldHelp label="audit note">Explain what is being created or changed and why. This note is stored with your verified identity and the before/after history of the saved changes.</FieldHelp></div>
          <textarea ref={auditRef} id="cdb-audit-note" required minLength={AUDIT_NOTE_MIN} maxLength={AUDIT_NOTE_MAX} aria-describedby="cdb-audit-note-hint" aria-invalid={noteInvalid||undefined} rows={3} value={note} onBlur={()=>setNoteTouched(true)} onChange={e=>{setNote(e.target.value);setDirty(true);}} placeholder="Example: Updated authorisation after client review"/>
          <p id="cdb-audit-note-hint" className={noteInvalid?'cdb-field-hint cdb-field-error':'cdb-field-hint'}>Required · 3–2,000 characters. Explain the change and its reason.<span className="cdb-character-count">{note.length.toLocaleString('en-SG')} / 2,000</span></p>
          <div className="cdb-toolbar"><button type="submit" className="cdb-primary" disabled={hasPending}>{creating?"Create record":"Save changes"}</button><button type="button" onClick={close}>Cancel</button></div>
        </section>
      </fieldset>
    </form>
    <dialog ref={dialog} className="cdb-saving-dialog" onCancel={event=>event.preventDefault()} aria-labelledby="cdb-saving-title"><h3 id="cdb-saving-title">{uncertain?"Confirm save outcome":"Saving CDB record"}</h3>{uncertain?<><p>{failure?.message}</p><p>Your original request is retained. Check its status or retry that same request safely.</p><div className="cdb-buttons"><button type="button" onClick={check}>Check save status</button><button type="button" onClick={()=>save(pendingCommand)}>Retry same save</button></div></>:<p>Please wait while the record and its audit history are committed together.</p>}</dialog>
  </div>;
}

function RowEditor({apiClient,model,section,row,index,rows,onChange,onRemove}) {
  const controller=useRef(null),[failure,setFailure]=useState(null);
  useEffect(()=>()=>controller.current?.abort(),[]);
  const set=(name,value)=>onChange(previous=>({...previous,values:{...previous.values,[name]:value}}));
  const pickGold=async selected=>{
    controller.current?.abort();const request=new AbortController();controller.current=request;setFailure(null);
    onChange(previous=>({...previous,goldCustomerId:selected.id,idNumber:selected.idNumber,manualIdentity:false,goldLoading:true,effective:{},modes:{},goldLabel:selected}));
    try{const {data}=await apiClient.get(`/cdb/gold-customers/${selected.id}/preview`,{params:{type:model.type,entity:section.key},signal:request.signal});if(!request.signal.aborted)onChange(previous=>({...previous,effective:data.values,goldLoading:false,label:data.name}));}
    catch(e){if(!request.signal.aborted){onChange(previous=>({...previous,goldLoading:false}));setFailure(errorText(e));}}
  };
  const fields=section.fields.filter(f=>!f.staticGroup),groups=[...new Set(section.fields.map(f=>f.staticGroup).filter(Boolean))];
  const mode=(group,value)=>onChange(previous=>{
    const values={...previous.values};if(value==="manual")for(const f of section.fields.filter(f=>f.staticGroup===group))values[f.name]=Object.hasOwn(row.effective,f.name)?row.effective[f.name]:previous.values[f.name]??null;
    return {...previous,values,modes:{...previous.modes,[group]:value}};
  });
  return <article className="cdb-compact cdb-editor-row"><div className="cdb-panel-heading"><div><h4>{section.root?"Account declarations":labelRow(row,index)}</h4>{!section.root&&<p>{row.isNew?"New record":"Existing record · links retained"}</p>}</div>{!section.root&&(row.isNew||section.deletable)&&<button type="button" onClick={onRemove}>{row.isNew?"Discard new row":"Remove assignment"}</button>}</div>
    {section.person&&(row.isNew?<>
      <GoldFinder apiClient={apiClient} kind="customers" title="Find person / company in GOLD" required={!row.manualIdentity} help="Select a GOLD match to use its static details. If the person or company is absent, choose the manual-entry option and provide an ID / registration number and full name." selected={row.goldLabel} onSelect={pickGold} onClear={()=>{controller.current?.abort();onChange(previous=>({...previous,goldCustomerId:null,idNumber:'',goldLabel:null,effective:{},goldLoading:false,manualIdentity:false,modes:{}}));}}/>
      {section.key!=="holder"&&<button type="button" onClick={()=>{controller.current?.abort();setFailure(null);onChange(previous=>({...previous,manualIdentity:true,goldCustomerId:null,goldLabel:null,idNumber:'',effective:{},goldLoading:false,values:Object.fromEntries(Object.entries(previous.values).filter(([key])=>!section.fields.some(f=>f.name===key&&f.staticGroup))),modes:Object.fromEntries(groups.map(g=>[g,"manual"]))}));}}>Person / company is absent from GOLD</button>}
      {row.manualIdentity&&<><p className="cdb-field-hint">Manual entry: ID / registration number and full name are required. Other static details are optional.</p><label className="cdb-field">ID / registration number <span className="cdb-required">*</span><input required value={row.idNumber||""} onChange={e=>onChange(previous=>({...previous,idNumber:e.target.value}))}/></label></>}
      {row.goldLoading&&<p role="status">Loading GOLD static data…</p>}{failure&&<p role="alert">{failure}</p>}
    </>:<p className="cdb-field-hint">ID / registration number: {row.idNumber}. {row.goldCustomerId?"Linked to GOLD.":"Approved local fallback."} Identity and GOLD links are retained.</p>)}
    <div className="cdb-editor-grid">{fields.map(field=><EditField key={field.name} apiClient={apiClient} field={field} recordedReference={row.recordedReferences?.[field.name]} value={row.values[field.name]} onChange={v=>set(field.name,v)} model={model} rows={rows} disabled={!row.isNew&&[section.parent,"holder_id","corporate_person_id","authorisation_id","trustee_assignment_id","applicant_id","source_corporate_person_id"].includes(field.name)}/>)}</div>
    {groups.map(group=>{const selected=row.modes[group]||"current",source=row.effective[group+"_source"]||row.sources?.[group]||(Object.hasOwn(row.effective,group+"_source")?"Not available in GOLD":"GOLD first");return <section className="cdb-static-group" key={group}><div className="cdb-static-heading"><h4>{groupLabels[group]||section.fields.find(f=>f.staticGroup===group)?.label||group}</h4><label>Source<select value={selected} onChange={e=>mode(group,e.target.value)} disabled={row.goldLoading}><option value="current">Keep current ({source})</option><option value="manual">Manual override</option><option value="gold" disabled={!row.goldCustomerId&&!section.root}>Use GOLD again</option></select></label></div>{selected==="gold"?<p className="cdb-muted">The local override will be removed. The current GOLD value will apply, including an empty value if GOLD has none.</p>:<div className="cdb-editor-grid">{section.fields.filter(f=>f.staticGroup===group).map(field=><EditField key={field.name} apiClient={apiClient} field={{...field,required:row.isNew&&row.manualIdentity&&field.name==='full_name'}} value={selected==="manual"?row.values[field.name]:Object.hasOwn(row.effective,field.name)?row.effective[field.name]:row.values[field.name]} onChange={v=>set(field.name,v)} model={model} rows={rows} disabled={selected!=="manual"||row.goldLoading}/>)}</div>}</section>;})}
  </article>;
}

const fieldHints={
  is_high_aml_risk:"This records the AML/CFT classification flag. Specific AML reasons are added separately under Risk assessments; assigning a reason does not automatically change this flag.",
  is_high_tax_aml_risk:"This records the tax classification flag. Specific tax reasons are added separately under Risk assessments.",
  risk_type_id:"Required for an added risk assignment. The list is limited to this subject and the selected AML or tax category.",
  authorisation_status:"Required for each authorised person. Select the status supported by the authorisation being recorded.",
  is_primary:"Marks the primary entry for this person. If another entry is already primary, unmark it in this same save first.",
  applicant_sequence:"Required for a DA individual applicant. Use a positive, unique sequence within this DA record."
};
function EditField({apiClient,field,value,onChange,model,rows,disabled,recordedReference}) {
  const id=useId(),ref=field.reference,help=fieldHints[field.name]||(field.required?'Required for this added row. Leave the section empty instead if it does not apply.':null);
  if(ref?.gold||ref?.schema==="shared")return <div className="cdb-editor-wide"><GoldFinder apiClient={apiClient} kind={ref.gold||(ref.table==="account"?"cdb-accounts":"customers")} title={field.label} required={field.required} help={help||"Optional link. Select a suggestion to use it; leave it empty when it does not apply."} selected={value?{id:value,name:"Existing link retained"}:null} onSelect={item=>onChange(item.id)} disabled={disabled}/>{value!=null&&!disabled&&<button type="button" onClick={()=>onChange(null)}>Clear {field.label.toLowerCase()}</button>}</div>;
  let options=field.lookupKey?model.lookups[field.lookupKey]:null;
  if(ref&&!options){const section=model.sections.find(s=>s.key===ref.table);options=section?(rows[section.key]||[]).filter(r=>!r.deleted&&r.id).map((r,i)=>({value:r.id,label:labelRow(r,i),active:true})):[];}
  const common={id,disabled,required:field.required},label=<div className="cdb-label-row"><label htmlFor={id}>{field.label}{field.required&&<span className="cdb-required"> *</span>}</label>{help&&<FieldHelp label={field.label}>{help}</FieldHelp>}</div>;
  let control;
  if(options||field.choices?.length||field.type==="bool"){
    const risk=field.name==='risk_type_id',list=(options||field.choices?.map(v=>({value:v,label:v.replaceAll('_',' '),active:true}))||[]).filter(o=>!risk||o.active!==false),boolean=field.type==="bool";
    const retainedRisk=risk&&value!=null&&!list.some(o=>String(o.value)===String(value));
    control=<>{retainedRisk&&<p className="cdb-field-hint">Recorded risk: <strong>{recordedReference?.label||"Existing risk type"}</strong>{recordedReference?.active===false?" (inactive)":""}. Retained unless replaced or removed.</p>}<select {...common} value={retainedRisk||value==null?"":String(value)} onChange={e=>onChange(e.target.value===""?null:boolean?e.target.value==="true":field.type==="int4"?Number(e.target.value):e.target.value)}><option value="" disabled={retainedRisk}>{retainedRisk?"Select an active risk to replace the recorded type":boolean?"Not recorded":"Select…"}</option>{boolean?<><option value="true">Yes</option><option value="false">No</option></>:<>{!risk&&value!=null&&!list.some(o=>String(o.value)===String(value))&&<option value={value}>Existing link (unchanged)</option>}{list.map(o=><option key={o.value} value={o.value} disabled={o.active===false&&String(value)!==String(o.value)}>{o.label}{o.active===false?" (inactive)":""}</option>)}</>}</select></>;
  }else if(field.name==="remarks"||field.name.endsWith('_text'))control=<textarea {...common} rows={3} maxLength={20000} value={value??""} onChange={e=>onChange(e.target.value)}/>;
  else control=<input {...common} type={field.type==="date"?"date":field.type==="int4"||field.type==="numeric"?"number":"text"} step={field.type==="numeric"?"any":undefined} maxLength={20000} value={value??""} onChange={e=>onChange(e.target.value===""?null:field.type==="int4"?Number(e.target.value):e.target.value)}/>;
  return <div className={`cdb-editor-field${field.name==='remarks'||field.name.endsWith('_text')?' cdb-editor-wide':''}`}>{label}{control}</div>;
}
