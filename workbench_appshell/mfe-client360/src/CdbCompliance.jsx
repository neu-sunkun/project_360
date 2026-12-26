import React,{useEffect,useState} from 'react';
import {cdbCreatePath,cdbRecordPath,cdbRiskFlag,cdbTypeLabel} from './utils/cdbNavigation';
import {formatDateTime} from './utils/dateTime';

export default function CdbCompliance({apiClient,clientId,accountId,navigate}){
  const [data,setData]=useState({items:[],availableAccounts:[]}),[page,setPage]=useState(0),[refresh,setRefresh]=useState(0);
  const [loading,setLoading]=useState(true),[error,setError]=useState(''),[selected,setSelected]=useState('');
  useEffect(()=>{
    const controller=new AbortController();setLoading(true);setError('');setData({items:[],availableAccounts:[]});setSelected('');
    if(!clientId){setLoading(false);setError('CDB information is unavailable for this profile.');return ()=>controller.abort();}
    apiClient.get(`/cdb/clients/${encodeURIComponent(clientId)}/accounts`,{params:{page},signal:controller.signal})
      .then(({data})=>{if(!controller.signal.aborted){setData(data);const preferred=data.availableAccounts.find(a=>String(a.goldAccountId)===String(accountId))||data.availableAccounts[0];setSelected(String(preferred?.goldAccountId||''));}})
      .catch(()=>{if(!controller.signal.aborted)setError('CDB risk information could not be loaded.');})
      .finally(()=>{if(!controller.signal.aborted)setLoading(false);});
    return ()=>controller.abort();
  },[apiClient,clientId,accountId,page,refresh]);
  const candidate=data.availableAccounts.find(a=>String(a.goldAccountId)===selected),create=cdbCreatePath(candidate);
  return <section style={panel} aria-label="CDB risk information">
    <div style={heading}><div style={headingTop}><div><p style={eyebrow}>Risk Management</p><h3 style={title}>CDB</h3></div>
      {!loading&&!error&&data.availableAccounts.length>0&&<button type="button" style={primary} disabled={!create||!navigate} onClick={()=>navigate(create)}>Create</button>}
    </div><p style={subtitle}>AML/CFT and tax risk records for this client’s linked accounts.</p>
      {!loading&&!error&&data.availableAccounts.length>0&&<label style={selectionLabel}>Account for a new CDB record
        <select aria-label="CDB account to create" value={selected} onChange={e=>setSelected(e.target.value)} style={selectionControl}>{data.availableAccounts.map(a=><option key={a.goldAccountId} value={String(a.goldAccountId)}>{a.number} · {cdbTypeLabel(a.type)}</option>)}</select>
      </label>}
      {!loading&&!error&&candidate&&!create&&<p style={subtitle}>This account’s type needs confirmation before a CDB record can be created.</p>}
      {!loading&&!error&&data.hasMoreAvailable&&<p style={subtitle}>First 50 available accounts shown. Open CDB to search other accounts.</p>}
    </div>
    {loading&&<p role="status" style={notice}>Loading CDB risk information…</p>}
    {error&&<div style={notice}><p role="alert" style={{margin:'0 0 10px',color:'var(--wb-red,#b42318)'}}>{error}</p>{clientId&&<button type="button" style={button} onClick={()=>setRefresh(v=>v+1)}>Retry</button>}</div>}
    {!loading&&!error&&!data.items.length&&<p style={notice}>{page?'No CDB records are available on this page.':'No CDB records are available for this client’s linked accounts.'}</p>}
    {!loading&&!error&&data.items.length>0&&<>
      <div style={records}>{data.items.map(record=><article key={`${record.type}:${record.id}`} style={recordCard}>
        <div style={recordHeading}><div><strong>Account {record.number}</strong><p style={subtitle}>{cdbTypeLabel(record.type)} · {record.status||'Status not recorded'}</p></div><button type="button" style={button} disabled={!navigate||!cdbRecordPath(record)} onClick={()=>navigate(cdbRecordPath(record))}>View CDB record</button></div>
        <dl style={fieldGrid}>{[['AML/CFT risk',record.amlHigh],['Tax risk',record.taxHigh]].map(([label,value])=><div key={label}><dt style={fieldLabel}>{label}</dt><dd style={fieldValue}><span style={{...pill,background:value===true?'var(--wb-amber-50,#fff8e6)':value===false?'var(--wb-teal-50,#e6f4ef)':'#eef1f4',color:value===true?'#996600':value===false?'var(--wb-teal,#0d6e56)':'#607080'}}>{cdbRiskFlag(value)}</span></dd></div>)}</dl>
        {['AML','TAX'].map(area=>{const risks=(record.risks||[]).filter(r=>r.area===area);return risks.length>0&&<div key={area} style={riskGroup}><strong style={fieldLabel}>{area==='AML'?'AML/CFT':'Tax'} risk reasons</strong><ul style={riskList}>{risks.map(risk=><li key={risk.id} style={riskItem}><strong>{risk.label}</strong>{risk.code&&<span> · {risk.code}</span>}<span style={scope}> · {({ACCOUNT:'Account',HOLDER:'Holder',CORPORATE_PERSON:'Corporate person',AUTHORISATION:'Authorised third party',TRUSTEE:'Trustee'})[risk.subjectKind]||'Linked subject'}</span>{risk.remarks&&<p style={subtitle}>{risk.remarks}</p>}</li>)}</ul></div>;})}
        <p style={subtitle}>Last updated: {record.updatedAt?formatDateTime(record.updatedAt):'Not recorded'}</p>
      </article>)}</div><p style={{...subtitle,padding:'0 18px 14px',margin:0}}>Classifications use recorded CDB flags. Linked risk reasons are separate assignments.</p>
    </>}
    {!loading&&!error&&(data.hasPrevious||data.hasNext)&&<div style={pagination}><span>Page {page+1}</span><div style={{display:'flex',gap:7}}><button type="button" style={button} disabled={!data.hasPrevious} onClick={()=>setPage(v=>v-1)}>Previous</button><button type="button" style={button} disabled={!data.hasNext} onClick={()=>setPage(v=>v+1)}>Next</button></div></div>}
  </section>;
}
const panel={minWidth:0,alignSelf:'start',border:'1px solid var(--wb-n200,#dbe4ee)',borderRadius:10,background:'#fff',boxShadow:'0 1px 2px #162a3d0d',color:'var(--wb-navy,#1a3a5c)'};
const heading={padding:'16px 18px 12px',borderBottom:'1px solid #eef2f6'},headingTop={display:'flex',justifyContent:'space-between',alignItems:'flex-start',gap:12};
const eyebrow={margin:0,color:'var(--wb-teal,#0f766e)',fontSize:10,fontWeight:700,textTransform:'uppercase',letterSpacing:'.05em'},title={margin:'4px 0 0',fontSize:15};
const subtitle={margin:'7px 0 0',color:'#607080',fontSize:12,lineHeight:1.5},notice={margin:0,padding:'16px 18px 20px',color:'#607080',fontSize:12,lineHeight:1.6};
const button={border:'1px solid #c8d3df',borderRadius:6,padding:'7px 10px',background:'#fff',color:'var(--wb-navy,#1a3a5c)',fontSize:12,cursor:'pointer'},primary={...button,background:'var(--wb-navy,#1a3a5c)',color:'#fff',fontWeight:650};
const selectionLabel={display:'grid',gap:6,marginTop:12,fontSize:11,color:'#607080'},selectionControl={width:'100%',minWidth:0,padding:'7px 8px',border:'1px solid #c8d3df',borderRadius:6,background:'#fff',fontSize:12,color:'var(--wb-navy,#1a3a5c)'};
const records={display:'grid',gap:10,maxHeight:360,overflowY:'auto',padding:'14px 18px'},recordCard={minWidth:0,padding:12,border:'1px solid #e2e9ef',borderRadius:7,background:'#f8fafc'},recordHeading={display:'flex',justifyContent:'space-between',gap:8,flexWrap:'wrap',fontSize:12};
const fieldGrid={display:'grid',gridTemplateColumns:'repeat(2,minmax(0,1fr))',gap:'12px 14px',margin:'14px 0 0'},fieldLabel={color:'#607080',fontSize:10,fontWeight:650},fieldValue={margin:'4px 0 0',fontSize:12,overflowWrap:'anywhere'},pill={display:'inline-block',padding:'3px 8px',borderRadius:999,fontSize:11,fontWeight:650};
const riskGroup={marginTop:12},riskList={listStyle:'none',padding:0,margin:'6px 0 0',display:'grid',gap:6},riskItem={padding:'7px 9px',border:'1px solid #e2e9ef',borderRadius:6,background:'#fff',fontSize:11,overflowWrap:'anywhere'},scope={color:'#607080'};
const pagination={display:'flex',justifyContent:'space-between',alignItems:'center',flexWrap:'wrap',gap:8,padding:'0 18px 14px',fontSize:11,color:'#607080'};
