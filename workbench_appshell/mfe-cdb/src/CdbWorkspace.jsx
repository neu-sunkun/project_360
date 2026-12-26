import React, { useCallback, useEffect, useRef, useState } from "react";
import { CDB_ACCOUNT_TYPES as types, blankCdbFilters, cdbCalendarDate as day, cdbTypeFromPath } from "./utils/cdbReviewModel";
import { formatDateTime } from "./utils/dateTime";
import useCdbRead from "./useCdbRead";
import { cdbStyles } from "./cdbStyles";
import CdbEditor from "./CdbEditor";
import CdbRiskTagFilter, { CdbRiskTagMatches } from "./CdbRiskTagFilter";
import useCdbReportExport, { pendingExport } from "./useCdbReportExport";
import { cdbEntry } from "./utils/cdbNavigation";

const label = key => types.find(type => type.key === key)?.label || key;
const text = value => value == null || value === "" ? "Not recorded" : typeof value === "boolean" ? value ? "Yes" : "No" : Array.isArray(value) ? value.map(item => typeof item === "object" && item ? item.label || item.former_name || item.country_code || JSON.stringify(item) : item).filter(Boolean).join(" · ") || "Not recorded" : typeof value === "object" ? JSON.stringify(value) : String(value);
const personKey = person => `${person.scope}:${person.id}`;
const route = account => `/cdb/accounts/${account.type}/${account.id}`;
const totalText = value => new Intl.NumberFormat("en-SG").format(value || 0);
const tabLabels = { Accounts: "Account List", Create: "Create Record", Reports: "Reports", History: "View History Log" };
const sourceLabel = value => ({ GOLD: "GOLD", LEGACY: "Legacy fallback", MANUAL: "Manual", MIXED: "Field-level sources", UNAVAILABLE: "No GOLD match" }[value] || value);
function Badge({ children, tone = "" }) { return <span className={`cdb-pill ${tone}`}>{children}</span>; }
function RiskBadge({ value }) { return <span title={value === true ? "Recorded high-risk flag is true" : value === false ? "Recorded high-risk flag is false; Standard is a display label, not a new assessment" : "No high-risk flag recorded"}><Badge tone={value === true ? "warn" : value === false ? "good" : ""}>{value === true ? "High" : value === false ? "Standard" : "Not recorded"}</Badge></span>; }
function Fields({ values, sources = {} }) { return <dl className="cdb-summary">{values.map(([name,value,source]) => <div key={name}><dt>{name}{source && sources[source] && <Badge tone={sources[source] === "GOLD" ? "gold" : "manual"}>{sourceLabel(sources[source])}</Badge>}</dt><dd>{text(value)}</dd></div>)}</dl>; }
function Deferred({ children }) { return <button type="button" disabled title="Available in the operational phase">{children}</button>; }
function ResultState({ result, noun = "records" }) {
  if (result.loading) return <p className="cdb-state" role="status">Loading {noun}…</p>;
  if (result.error) return <div className="cdb-notice cdb-error" role="alert"><p>{result.error === 403 ? "Access to these CDB records was denied." : result.error === 404 ? "This CDB record could not be found." : "CDB data could not be retrieved. Retry the request."}</p><button type="button" onClick={result.retry}>Retry</button></div>;
  return null;
}
function Pager({ data, loading, offset, setOffset, pageSize = 25 }) { return <div className="cdb-paging"><button type="button" disabled={loading || offset === 0} onClick={() => setOffset(Math.max(0,offset-pageSize))}>Previous</button><span aria-live="polite">{data ? data.total ? `${totalText(offset+1)}–${totalText(Math.min(offset+pageSize,data.total))} of ${totalText(data.total)}` : "0 records" : "Loading results"}</span><button type="button" disabled={loading || !data || offset+pageSize >= data.total} onClick={() => setOffset(offset+pageSize)}>Next</button></div>; }

export default function CdbWorkspace({ apiClient, pathname, onBack, onViewGoldClient, operational=false, status="ready", onRetry }) {
  const entry=cdbEntry(pathname);
  const workspaceReady = status === "ready";
  const canSelectCreate = !workspaceReady || operational;
  const initialTab = entry.tab === "Create" && !canSelectCreate ? "Accounts" : entry.tab;
  const [listType,setListType] = useState(() => cdbTypeFromPath(pathname));
  const [selectedTab,setTab] = useState(initialTab);
  const tab = selectedTab === "Create" && !canSelectCreate ? "Accounts" : selectedTab;
  const [filters,setFilters] = useState(blankCdbFilters);
  const [offset,setOffset] = useState(0);
  const [trail,setTrail] = useState(()=>entry.id?[{id:entry.id,type:entry.type}]:[]);
  const [initialGoldAccountId,setInitialGoldAccountId]=useState(entry.goldAccountId);
  const [selection,setSelection] = useState({});
  const [editor,setEditor] = useState(null);
  const [navigationLocked,setNavigationLocked]=useState(false);
  const navigationGuard=useRef(null);
  const onNavigationChange=useCallback((guard,locked)=>{navigationGuard.current=guard;setNavigationLocked(locked);},[]);
  const allowNavigation=()=>!navigationLocked&&(!navigationGuard.current||navigationGuard.current());
  const changeTab=next=>{if(!editor&&tab===next)return true;if(!allowNavigation())return false;setEditor(null);setInitialGoldAccountId(null);setTab(next);return true;};
  const current = trail.at(-1), type = editor?.type || current?.type || listType;
  const detail = useCdbRead(apiClient,workspaceReady && current ? route(current) : null);
  const account = detail.data?.id === current?.id && detail.data?.type === current?.type ? detail.data : null;
  const goldClientId = account?.goldClientId;
  const key = current ? `${current.type}:${current.id}` : "";
  const tabs = useRef([]);
  useEffect(() => {const next=cdbEntry(pathname);if(next.type!==listType)setFilters(blankCdbFilters());setListType(next.type);setTrail(next.id?[{id:next.id,type:next.type}]:[]);setEditor(null);setInitialGoldAccountId(next.goldAccountId);setTab(initialTab);setOffset(0);},[pathname,initialTab]);
  const open = item => { setTrail(previous => [...previous,{id:item.id,type:item.type}]);setTab("Accounts"); };
  const chooseType = event => { if(!allowNavigation())return;setEditor(null);setInitialGoldAccountId(null);setListType(event.target.value);setTrail([]);setFilters(blankCdbFilters());setOffset(0); };
  const updateSelection = change => setSelection(previous => ({...previous,[key]:{...previous[key],...change}}));
  function tabKey(event,index) {
    const enabled=operational?[0,1,2,3]:[0,2,3];let next;
    if(event.key === "ArrowRight") next=enabled[(enabled.indexOf(index)+1)%enabled.length];
    if(event.key === "ArrowLeft") next=enabled[(enabled.indexOf(index)+enabled.length-1)%enabled.length];
    if(event.key === "Home") next=0;if(event.key === "End") next=3;
    if(next !== undefined){event.preventDefault();if(changeTab(["Accounts","Create","Reports","History"][next]))tabs.current[next]?.focus();}
  }
  const edit=(item,area="Account")=>setEditor({id:item.id,type:item.type,area});
  return <section className="cdb-root"><style>{cdbStyles}</style>
    <button className="cdb-back" type="button" disabled={navigationLocked} onClick={()=>{if(allowNavigation())onBack();}}>All regulatory services</button>
    <header className="cdb-heading"><div><p className="cdb-eyebrow">CLIENTS / REGULATORY SERVICES / CDB</p><h2>CDB workspace</h2><p>Account due diligence, linked people and risk assessments.</p></div><Badge tone="good">Risk Management</Badge></header>
    <div className="cdb-type-row"><label htmlFor="cdb-account-type">Account type</label><select id="cdb-account-type" disabled={!workspaceReady||navigationLocked} value={type} onChange={chooseType}>{types.map(item => <option key={item.key} value={item.key}>{item.label}</option>)}</select></div>
    <div className="cdb-tabs" role="tablist" aria-label="CDB workspace areas">{["Accounts","Create","Reports","History"].map((item,index) => <button key={item} ref={element=>{tabs.current[index]=element;}} type="button" role="tab" id={`cdb-tab-${item}`} aria-controls="cdb-workspace-panel" aria-selected={tab===item} tabIndex={tab===item?0:-1} disabled={!workspaceReady||navigationLocked||item==="Create"&&!operational} title={item==="Create"&&workspaceReady&&!operational?"Available in the operational phase":undefined} onKeyDown={event=>tabKey(event,index)} onClick={()=>changeTab(item)}>{tabLabels[item]}</button>)}</div>
    <div id="cdb-workspace-panel" role="tabpanel" aria-labelledby={`cdb-tab-${tab}`}>
      {!workspaceReady ? <div className="cdb-panel">
        {status === "failed" ? <div className="cdb-notice cdb-error" role="alert">
          <p>The CDB workspace could not be loaded.</p>
          <button type="button" onClick={onRetry}>Retry</button>
        </div> : <p className="cdb-state" role="status">Loading workspace…</p>}
      </div> : <>
      {entry.error&&<p role="alert" className="cdb-notice cdb-error">{entry.error}</p>}
      {editor||tab==="Create"?<CdbEditor key={`${type}:${editor?.id||'create'}`} apiClient={apiClient} type={type} accountId={editor?.id||null} initialGoldAccountId={editor?null:initialGoldAccountId} initialArea={editor?.area||"Account"} onNavigationChange={onNavigationChange} onClose={()=>{setEditor(null);setInitialGoldAccountId(null);setTab("Accounts");}} onSaved={item=>{setEditor(null);setInitialGoldAccountId(null);setTab("Accounts");if(current?.id===item.id&&current?.type===item.type)detail.retry();else setTrail([{id:item.id,type:item.type}]);}}/>:<>
        {tab === "Accounts" && (!current ? <AccountList key={listType} apiClient={apiClient} type={listType} filters={filters} setFilters={setFilters} offset={offset} setOffset={setOffset} onOpen={open} onEdit={edit} operational={operational}/> : <div className="cdb-panel">
          <div className="cdb-toolbar">
            <button type="button" onClick={()=>setTrail(previous=>previous.slice(0,-1))}>{trail.length>1?"Back to previous account":"Back to accounts"}</button>
            <div className="cdb-buttons">
              {operational?<button type="button" disabled={!account} onClick={()=>edit(current)}>Edit record</button>:<Deferred>Edit record</Deferred>}
              <button type="button" onClick={()=>setTab("History")}>View history</button>
              {Number.isSafeInteger(goldClientId) && goldClientId > 0 && <button type="button" onClick={() => onViewGoldClient(goldClientId)}>View Gold Client</button>}
            </div>
          </div>
          <ResultState result={detail} noun="account"/>
          {account && <AccountDetail account={account} apiClient={apiClient} onOpen={open} selection={selection[key]||{}} updateSelection={updateSelection} operational={operational} onEdit={area=>edit(current,area)}/>}
        </div>)}
        {tab === "Reports" && <Reports key={`${type}:${entry.exportId||''}`} apiClient={apiClient} type={type} initialExportId={entry.type===type?entry.exportId:null}/>}
        {tab === "History" && <History key={`${type}:${current?.id||"all"}`} apiClient={apiClient} type={type} account={account} accountId={current?.id}/>}
      </>}
      </>}
    </div>{workspaceReady && <p className="cdb-footnote">{operational?"CDB changes are audited. GOLD remains read-only.":"Read-only access to CDB and GOLD."}</p>}
  </section>;
}

function AccountList({ apiClient,type,filters,setFilters,offset,setOffset,onOpen,onEdit,operational }) {
  const [draft,setDraft]=useState(filters);
  const [catalogue,setCatalogue]=useState(null);
  const { riskTagIds, ...criteria }=filters;
  const result=useCdbRead(apiClient,"/cdb/accounts",{
    type,...criteria,includeRiskTags:true,riskTags:riskTagIds.length?riskTagIds.join(","):undefined,limit:25,offset
  });
  useEffect(()=>{
    if(Array.isArray(result.data?.riskTags))setCatalogue(result.data.riskTags);
  },[result.data]);
  const set = event => setDraft(previous=>({...previous,[event.target.name]:event.target.value}));
  const applyFilter = (name,value) => {
    setDraft(previous=>({...previous,[name]:value}));
    setFilters(previous=>({...previous,[name]:value}));
    setOffset(0);
  };
  return <div className="cdb-panel"><div className="cdb-panel-heading"><div><h3>{label(type)} accounts</h3><p>Browse CDB records with account information from GOLD.</p></div>{result.data && <span className="cdb-count">{totalText(result.data.total)} records</span>}</div>
    <form onSubmit={event=>{event.preventDefault();setFilters({...draft});setOffset(0);result.retry();}}><label className="cdb-search-label" htmlFor="cdb-search">Search accounts</label><div className="cdb-search-row"><input id="cdb-search" name="query" value={draft.query} onChange={set} maxLength={160} placeholder="Account number, client name or ID number"/><button className="cdb-primary" type="submit">Search</button><button type="button" onClick={()=>{const empty=blankCdbFilters();setDraft(empty);setFilters(empty);setOffset(0);}}>Clear</button></div>
      <div className="cdb-search-tools">{[["aml","AML/CFT risk"],["tax","Tax risk"]].map(([name,title])=><label key={name}>{title}<select name={name} value={draft[name]} onChange={event=>applyFilter(name,event.target.value)}><option value="all">All</option><option value="high">High</option><option value="standard">Standard</option><option value="unknown">Not recorded</option></select></label>)}</div>
    </form>
    <CdbRiskTagFilter tags={result.data?.riskTags ?? catalogue} selected={riskTagIds} loading={result.loading}
      onChange={ids=>applyFilter("riskTagIds",ids)}/>
    <ResultState result={result}/>
    {result.data && <>
      <div className="cdb-table-wrap"><table>
        <caption className="cdb-sr">{label(type)} account results</caption>
        <thead><tr><th>Account number</th><th>Client / account name</th><th>ID number</th><th>AML/CFT</th><th>Tax risk</th><th>People</th><th>Last updated</th><th>Actions</th></tr></thead>
        <tbody>{result.data.items.map(item=><tr key={item.id}>
          <td><button className="cdb-link" type="button" onClick={()=>onOpen(item)}>{text(item.number)}</button></td>
          <td className="cdb-name">{text(item.name)}</td>
          <td>{item.idNumbers?.length?item.idNumbers.map((id,index)=><div key={index}>{text(id)}</div>):"Not recorded"}</td>
          <td><RiskBadge value={item.amlHigh}/><CdbRiskTagMatches matches={item.riskTagMatches} area="AML"/></td>
          <td><RiskBadge value={item.taxHigh}/><CdbRiskTagMatches matches={item.riskTagMatches} area="TAX"/></td>
          <td>{item.peopleCount ?? item.idNumbers?.length ?? "Not recorded"}</td>
          <td>{formatDateTime(item.updatedAt)}<small>{text(item.updatedBy)}</small></td>
          <td><div className="cdb-buttons"><button type="button" aria-label={`View account ${item.number||item.id}`} onClick={()=>onOpen(item)}>View</button>{operational?<button type="button" onClick={()=>onEdit(item)}>Edit</button>:<Deferred>Edit</Deferred>}</div></td>
        </tr>)}</tbody>
      </table>{!result.data.items.length && <p className="cdb-state">No accounts match these criteria.</p>}</div>
      <Pager data={result.data} loading={result.loading} offset={offset} setOffset={setOffset}/>
    </>}
  </div>;
}

function AccountDetail({ account,apiClient,onOpen,selection,updateSelection,onEdit,operational }) {
  const people=[...account.owners,...account.people];
  const person=people.find(item=>personKey(item)===selection.person)||people[0];
  const subject=account.riskSubjects.find(item=>personKey(item)===selection.risk)||account.riskSubjects[0];
  const holder=account.owners.find(item=>item.id===selection.holder)||account.owners[0];
  return <div><div className="cdb-panel-heading"><div><h3>{text(account.name)}</h3><p>{label(account.type)} · Account {text(account.number)}{account.daKind?` · ${account.daKind}`:""}</p></div><Badge tone="gold">CDB record</Badge></div>
    <div className="cdb-notice">Account details come from GOLD. CDB holds due-diligence decisions and linked people.</div>
    <div className="cdb-subheading"><h3>Account information</h3><Badge tone="gold">GOLD first</Badge></div>
    <Fields values={[["Account number",account.number],["ID number",account.idNumbers],["Account / client name",account.name],["Trading representative",[account.dealerCode,account.dealerName].filter(Boolean)],["Account opened date",day(account.openedDate)],["Account status in GOLD",account.goldStatus],["Mailing address",account.mailingAddress],["Mailing postal code",account.mailingPostalCode],["Mailing country",account.mailingCountry],["ED in charge",account.edInCharge],["Account suspension date",day(account.suspensionDate)],["Last trade date",day(account.lastTradeDate)],["POA expiry date",day(account.poaExpiryDate)],["Special indicators",account.specialIndicators],["CDB record status",account.status],["Remarks",account.remarks]]}/>
    {account.numberParts && <div className="cdb-notice">DA source components: {account.numberParts.map(text).join(" / ")}. These do not establish trading-account membership.</div>}
    <div className="cdb-subheading"><h3>Due diligence</h3></div><Declarations values={account.declarations} showYoungInvestor={['individual','joint'].includes(account.type)} youngInvestor={account.youngInvestor}/>
    {(account.type==="corporate"||account.daKind==="CORPORATE")&&<><div className="cdb-subheading"><h3>Corporate details</h3></div><Fields values={[["Countries where business is conducted",account.businessCountries],["Vulnerable business sectors",account.vulnerableBusinesses],["Former company names",account.formerNames]]}/>{account.shareholdings?.length>0&&<div className="cdb-table-wrap"><table><caption>Shareholdings · recorded ownership links</caption><thead><tr><th>Type</th><th>Source value</th><th>Unit</th><th>Owner reference</th><th>Owned account reference</th></tr></thead><tbody>{account.shareholdings.map(item=><tr key={item.shareholding_id}><td>{text(item.label)}</td><td>{text(item.source_value_text ?? item.numeric_value)}</td><td>{item.value_unit==="PERCENT"?"Percent":text(item.value_unit)}</td><td>{text(item.ownerName||item.owner_corporate_person_id||item.owner_gold_customer_id)}</td><td>{text(item.ownedName||item.owned_corporate_account_id||item.owned_gold_customer_id)}</td></tr>)}</tbody></table></div>}</>}
    <div className="cdb-subheading"><h3>{account.type==="joint"?"Holders":account.type==="third-party"?"Account holder & authorised third parties":account.type==="estate-trustee"?"Estate subject & authorised people":account.type==="da-sub"?"DA applicants & corporate people":account.type==="corporate"?"Applicant & corporate people":"Account holder"}</h3>{account.type!=="individual"&&(operational?<button type="button" onClick={()=>onEdit("People")}>{account.type==="joint"?"Edit holders":"Edit / add people"}</button>:<Deferred>Edit people</Deferred>)}</div>
    <div className="cdb-people" role="group" aria-label="Linked profiles">{people.map(item=><button type="button" key={personKey(item)} aria-pressed={personKey(item)===personKey(person)} onClick={()=>updateSelection({person:personKey(item)})}>{text(item.name)}<small>{item.role}</small></button>)}</div>
    {person && <PersonProfile person={person}/>}
    {account.relationships?.length>0&&<><div className="cdb-subheading"><h3>Relationships</h3></div><div className="cdb-table-wrap"><table><thead><tr><th>Context</th><th>Relationship</th><th>Related party</th><th>Resolution</th></tr></thead><tbody>{account.relationships.map(item=><tr key={item.relationship_id}><td>{text(item.relationship_context_code).replaceAll("_"," ")}</td><td>{text(item.relationship_text||item.label)}</td><td>{text(item.relatedName||item.relatedDealerName||item.related_holder_id||item.related_gold_customer_id||item.related_gold_dealer_id)}</td><td>{text(item.endpoint_resolution_status)}</td></tr>)}</tbody></table></div></>}
    {account.linkedAccounts?.length>0&&<><div className="cdb-subheading"><h3>Declared account links</h3></div><p className="cdb-muted">These are recorded authorisation links, separate from ID-derived Multiple accounts.</p><div className="cdb-table-wrap"><table><thead><tr><th>Link type</th><th>Account number / source reference</th><th>Remarks</th></tr></thead><tbody>{account.linkedAccounts.map(item=><tr key={item.linked_account_id}><td>{text(item.link_kind)}</td><td>{text(item.accountNumber||item.gold_market_business_key||item.linked_account_id_ref||item.linked_gold_account_id)}</td><td>{text(item.remarks)}</td></tr>)}</tbody></table></div></>}
    <div className="cdb-subheading"><h3>Risk assessments</h3>{operational?<button type="button" onClick={()=>onEdit("Risk assessments")}>Edit risks</button>:<Deferred>Edit risks</Deferred>}</div><div className="cdb-risk-status"><span>Account AML/CFT <RiskBadge value={account.amlHigh}/></span><span>Account tax <RiskBadge value={account.taxHigh}/></span></div><p className="cdb-muted cdb-small">Classifications use the recorded high-risk flags: High = true; Standard = false; Not recorded = missing. Linked risk reasons are recorded separately. No new risk score is calculated.</p>
    <label className="cdb-field">Assessment subject<select value={subject?personKey(subject):""} onChange={event=>updateSelection({risk:event.target.value})}>{account.riskSubjects.map(item=><option key={personKey(item)} value={personKey(item)}>{text(item.name)} · {item.role}{item.idNumber?` · ${item.idNumber}`:""}</option>)}</select></label>
    <div className="cdb-two-columns"><RiskPanel title="AML/CFT risk assessment" risks={subject?.amlRisks||[]}/><RiskPanel title="Tax risk assessment" risks={subject?.taxRisks||[]}/></div>
    <div className="cdb-subheading"><h3>Multiple accounts</h3></div><p className="cdb-muted">Other accounts sharing the selected legal holder or applicant’s ID number. This relationship is derived when you read it.</p>
    <label className="cdb-field">Match accounts for<select value={holder?.id||""} onChange={event=>updateSelection({holder:event.target.value})}>{account.owners.map(item=><option key={item.id} value={item.id}>{text(item.name)} · {text(item.idNumber)}</option>)}</select></label>
    <RelatedAccounts key={holder?.id||"none"} apiClient={apiClient} account={account} holder={holder} onOpen={onOpen}/>
  </div>;
}
function Declarations({ values = {},showYoungInvestor=false,youngInvestor }) { return <Fields values={[["Is ex-delinquent",values.exDelinquent],["Is ex-bankrupt",values.exBankrupt],["Is delinquent",values.delinquent],["Is bankrupt",values.bankrupt],...(showYoungInvestor?[["Young investor",youngInvestor]]:[])]}/>; }
function PersonProfile({person}) { const organisation=person.kind==="ORGANISATION";return <article className="cdb-compact"><div className="cdb-panel-heading"><div><h4>{text(person.name)}</h4><p>{person.role}</p></div><Badge tone={person.source==="GOLD"?"gold":"manual"}>{sourceLabel(person.source)}</Badge></div>
  <Fields sources={person.sources} values={[
    ["Full name", person.name, "full_name"],
    ["ID / registration number", person.idNumber, "id_number"],
    ...(organisation ? [
      ["Date of incorporation", day(person.incorporationDate), "date_of_incorporation"],
      ["Place of incorporation", person.incorporationCountry, "incorporation_country_code"],
    ] : [
      ["Date of birth", day(person.birthDate), "date_of_birth"],
      ["Gender", person.gender, "gender_code"],
      ["Nationality", person.nationality, "nationality"],
      ["Country of birth", person.birthCountry, "country_of_birth_code"],
      ["Country of residence", person.residenceCountry, "country_of_residence_code"],
      ["PR status", person.prStatus, "pr_status"],
    ]),
    ["Email address", person.email, "email_address"],
    ["Telephone country code", person.telephoneCountry, "telephone_country_code"],
    ["Contact number", person.telephone, "contact_number"],
    ["ID expiry", day(person.idExpiry), "id_expiry_date"],
    ["ID expiry availability", person.expiryStatus],
    ["Residential / mailing address", person.address, "address"],
    ["Postal code", person.postalCode, "address_postal_code"],
    ["Address country", person.addressCountry, "address_country"],
    ["Address state", person.addressState, "address_state"],
    ...(organisation ? [
      ["Registered address", person.registeredAddress, "registered_address"],
      ["Registered address country", person.registeredCountry, "registered_country"],
      ["Registered postal code", person.registeredPostalCode, "registered_postal_code"],
      ["Registered state", person.registeredState, "registered_state"],
      ["Nature of business", person.natureOfBusiness, "nature_of_business"],
    ] : [
      ["Occupation", person.occupation, "occupation"],
      ["Employer name", person.employer, "employer_name"],
      ["Employer address", person.employerAddress, "employer_address"],
      ["Employer address country", person.employerCountry, "employer_address_country"],
      ["Employer postal code", person.employerPostalCode, "employer_postal_code"],
      ["Employer state", person.employerState, "employer_state"],
    ]),
    ["Former / other names", person.formerNames],
    ["Appointments / authorisation types", person.appointments],
    ["Beneficial owner's sources of funds", person.fundSources],
    ["Authorisation status", person.authorisationStatus],
    ["Power of attorney", person.powerOfAttorney],
    ["Pershing reference", person.pershingReference],
    ["Remarks", person.remarks],
  ]}/>
  {person.emailAddresses?.length>0&&<div className="cdb-emails"><h4>Recorded email addresses</h4>{person.emailAddresses.map(item=><p key={item.email_id}>{item.email_address} {item.is_primary&&<Badge>Primary</Badge>} {item.source&&<Badge tone={item.source==="GOLD"?"gold":"manual"}>{sourceLabel(item.source)}</Badge>}</p>)}</div>}
  {person.access?.length>0&&<Fields values={[["UTrade / access grants",person.access.map(item=>[item.label,item.source_access_text,item.is_login_enabled===true?"Login enabled":item.is_login_enabled===false?"Login disabled":null].filter(Boolean).join(" · "))]]}/>}
  <div className="cdb-subheading"><h4>Person declarations</h4></div><Declarations values={person.declarations}/></article>; }
function RiskPanel({title,risks}) {
  return <section className="cdb-compact"><h4>{title}</h4>{risks.length ? <ul className="cdb-risk-list">{risks.map(risk => {
    const code=typeof risk.code === "string" ? risk.code.trim() : "";
    const remarks=typeof risk.remarks === "string" && risk.remarks.trim() ? risk.remarks : "None recorded";
    return <li key={risk.id} className="cdb-risk-card">
      <div className="cdb-risk-card-header"><Badge tone="warn">{text(risk.label)}</Badge><span className="cdb-risk-code">Risk code: <strong>{code || "Not recorded"}</strong></span></div>
      <dl className="cdb-risk-remarks"><dt>Remarks</dt><dd>{remarks}</dd></dl>
    </li>;
  })}</ul> : <p className="cdb-muted">No assignments recorded for this subject. An empty list does not establish an assessment outcome.</p>}</section>;
}
function RelatedAccounts({apiClient,account,holder,onOpen}) { const [offset,setOffset]=useState(0);const result=useCdbRead(apiClient,holder?`${route(account)}/related`:null,{holder:holder?.id,limit:25,offset});return <><ResultState result={result} noun="related accounts"/>{!holder&&<p className="cdb-muted">No legal holder is recorded for matching.</p>}{result.data&&<><div className="cdb-table-wrap"><table><thead><tr><th>Account number</th><th>Account type</th><th>Client / account name</th><th>Matched ID number</th><th>Action</th></tr></thead><tbody>{result.data.items.map(item=><tr key={`${item.type}:${item.id}`}><td>{text(item.number)}</td><td>{label(item.type)}</td><td>{text(item.name)}</td><td>{text(item.matchedIdNumber)}</td><td><button type="button" aria-label={`View related account ${item.number||item.id}`} onClick={()=>onOpen(item)}>View</button></td></tr>)}</tbody></table>{!result.data.items.length&&<p className="cdb-state">No other accounts share this holder’s usable ID number.</p>}</div><Pager data={result.data} loading={result.loading} offset={offset} setOffset={setOffset}/></>}</>;}

function History({apiClient,type,account,accountId}) {
  const [event,setEvent]=useState("all"),[scope,setScope]=useState(accountId?"account":"type"),[offset,setOffset]=useState(0),[cutoff,setCutoff]=useState(null);
  const [from,setFrom]=useState(""),[to,setTo]=useState("");
  const invalidRange=Boolean(from&&to&&from>to);
  const result=useCdbRead(apiClient,invalidRange?null:"/cdb/history",{
    type,accountId:scope==="account"?accountId:undefined,event,subject:"all",
    from:from||undefined,to:to||undefined,offset,limit:25,grouped:true,cutoff:cutoff||undefined
  });
  const reset=()=>{setOffset(0);setCutoff(null);};
  const page=next=>{setCutoff(result.data?.cutoff||null);setOffset(next);};
  return <div className="cdb-panel"><div className="cdb-panel-heading"><div><h3>History log</h3><p>{scope==="account"?`Account ${text(account?.number)} · ${text(account?.name)}`:`${label(type)} accounts`} · Singapore time (GMT+8)</p></div>{result.data&&<Badge tone="good">{totalText(result.data.total)} matching {result.data.total===1?'account':'accounts'}</Badge>}</div>
    <div className="cdb-search-tools">
      <label>Event type<select value={event} onChange={e=>{setEvent(e.target.value);reset();}}>
        <option value="all">All events</option><option value="business">Business changes</option><option value="migration">Migration / maintenance</option>
      </select></label>
      {accountId&&<label>Account scope<select value={scope} onChange={e=>{setScope(e.target.value);reset();}}>
        <option value="account">This account</option><option value="type">All {label(type).toLowerCase()} accounts</option>
      </select></label>}
      <label>From date<input type="date" value={from} max={to||undefined} aria-invalid={invalidRange} onChange={e=>{setFrom(e.target.value);reset();}}/></label>
      <label>To date<input type="date" value={to} min={from||undefined} aria-invalid={invalidRange} onChange={e=>{setTo(e.target.value);reset();}}/></label>
    </div>
    {invalidRange&&<p className="cdb-notice cdb-error" role="alert">To date must be on or after From date.</p>}
    <p className="cdb-muted cdb-small">One row per account. Expand its changes to read the original individual audit events and before/after snapshots. Migration baselines and maintenance remain separate from business changes.</p><ResultState result={result} noun="history"/>{result.data&&<><div className="cdb-table-wrap"><table className="cdb-report-table"><thead><tr><th>Account number</th><th>Changes</th><th>Latest change</th><th>Updated by</th></tr></thead><tbody>{result.data.items.map(item=><tr key={item.id}><td>{text(item.accountNumber)}</td><td><ReportAccountChanges account={item} showAuditEvents/></td><td>{formatDateTime(item.lastOccurredAt)}</td><td>{text(item.actors)}</td></tr>)}</tbody></table>{!result.data.items.length&&<p className="cdb-state">No accounts match this history scope.</p>}</div><Pager data={result.data} loading={result.loading} offset={offset} setOffset={page}/></>}
  </div>;
}
function AuditEvent({event}) { const changed=Array.isArray(event.changedFields)&&event.changedFields.length?event.changedFields:null;return <article className="cdb-event"><div className="cdb-event-top"><Badge tone="gold">{["MIGRATION","MAINTENANCE"].includes(event.operationKind)&&event.action!=="MIGRATION_BASELINE"?`${event.operationKind} · ${event.action}`:event.action.replaceAll("_"," ")}</Badge><strong>{event.entityTable?.split(".").at(-1)?.replaceAll("_"," ")}</strong>{event.accountNumber&&<span>Account {event.accountNumber}</span>}</div><p className="cdb-muted cdb-small">{formatDateTime(event.occurredAt)} · {text(event.actor)}</p>{event.action==="MIGRATION_BASELINE"&&<p>Starting snapshot from the legacy import.</p>}{event.reason&&<p className="cdb-muted">Reason: {event.reason}</p>}<details><summary>View changed fields</summary><div className="cdb-diff">{[["Before",event.before],["After",event.after]].map(([name,snapshot])=><div key={name}><strong>{name}</strong>{snapshot?<dl>{Object.entries(snapshot).filter(([field])=>!changed||changed.includes(field)).map(([field,value])=><React.Fragment key={field}><dt>{field}</dt><dd>{typeof value==="object"&&value!==null?JSON.stringify(value,null,2):text(value)}</dd></React.Fragment>)}</dl>:<p>No prior snapshot recorded.</p>}</div>)}</div></details>{(event.sourceCreatedAt||event.sourceUpdatedAt)&&<p className="cdb-muted cdb-small">Legacy source created: {text(event.sourceCreatedAt).replace("T"," ")} · Updated: {text(event.sourceUpdatedAt).replace("T"," ")} (source wall time, unconverted)</p>}<small>Audit reference {event.id} · Operation {event.operationId}</small></article>;}
function Reports({apiClient,type,initialExportId}) {
  const today=new Intl.DateTimeFormat("en-CA",{timeZone:"Asia/Singapore",year:"numeric",month:"2-digit",day:"2-digit"}).format(new Date());
  const [draft,setDraft]=useState({event:"created",from:`${today.slice(0,7)}-01`,to:today});const [applied,setApplied]=useState(null),[offset,setOffset]=useState(0);
  const exported=useCdbReportExport(apiClient,initialExportId);
  const exportLabel=exported.job?.format==='xlsx'?'Excel workbook':'CSV';
  const [previewPending,setPreviewPending]=useState(false);
  const result=useCdbRead(apiClient,applied?"/cdb/reports":null,{type,...applied,subject:"all",offset,limit:25});
  useEffect(()=>{if(!result.loading&&(result.data||result.error))setPreviewPending(false);},[result.loading,result.data,result.error]);
  const set=e=>{if(exported.busy)return;setDraft(previous=>({...previous,[e.target.name]:e.target.value}));setApplied(null);setOffset(0);setPreviewPending(false);exported.reset();};
  const previewReady=!!applied&&!!result.data?.parameters&&!previewPending&&!result.loading&&!result.error;
  const page=next=>{setPreviewPending(true);setApplied(previous=>({...previous,cutoff:result.data?.parameters?.cutoff||previous.cutoff}));setOffset(next);};
  return <div className="cdb-panel">
    <div className="cdb-panel-heading"><div><h3>CDB reports</h3><p>Preview the selected scope from CDB audit history.</p></div></div>
    <form onSubmit={e=>{e.preventDefault();if(exported.busy||previewPending)return;setPreviewPending(true);exported.reset();setApplied({...draft});setOffset(0);result.retry();}}>
      <fieldset className="cdb-editor-fieldset" disabled={exported.busy}>
        <div className="cdb-form-grid">
          <label>Account type<input value={label(type)} readOnly/></label>
          <label>Report type<select name="event" value={draft.event} onChange={set}>
            <option value="created">Created</option>
            <option value="amended">Amended</option>
            {type==="third-party"&&<option value="closed">Closed</option>}
            <option value="archived">Archived / deleted history</option>
          </select></label>
          <label>From date<input required name="from" type="date" value={draft.from} max={draft.to} onChange={set}/></label>
          <label>To date<input required name="to" type="date" value={draft.to} min={draft.from} onChange={set}/></label>
        </div>
        <p className="cdb-muted cdb-small">Dates use Singapore time.</p>
        <div className="cdb-buttons"><button type="submit" className="cdb-primary" disabled={previewPending}>Preview report</button><button type="button" disabled={!previewReady||exported.busy} title={previewReady?"Export all matching accounts as an Excel workbook":"Preview the current report filters first"} onClick={()=>exported.start(result.data.parameters)}>{exported.starting?"Starting export…":pendingExport(exported.job)?"Exporting…":"Export"}</button></div>
      </fieldset>
    </form>
    {exported.error&&<p className="cdb-notice cdb-error" role="alert">{exported.error}</p>}
    {exported.job&&<div className="cdb-export-status"><p role="status">{pendingExport(exported.job)?`Preparing export · ${totalText(exported.job.processedRows)} rows processed${exported.job.estimatedRows!=null?` of ${totalText(exported.job.estimatedRows)}`:""}.`:exported.job.status==='completed'?`${exportLabel} ready · ${totalText(exported.job.rowCount)} rows. Available for download for one hour.`:exported.job.error==='Cancelled by user'?"Export cancelled.":exported.job.error||"The export could not be completed."}</p>
      {pendingExport(exported.job)&&<><div className="cdb-export-progress" role="progressbar" aria-label="CDB CSV export progress" aria-valuemin={0} aria-valuemax={100} aria-valuenow={exported.job.estimatedRows>0?Math.min(99,Math.floor(exported.job.processedRows/exported.job.estimatedRows*100)):undefined} aria-valuetext={exported.job.estimatedRows>0?undefined:"Preparing the report; total not yet available"}><span style={{width:exported.job.estimatedRows>0?`${Math.min(99,Math.floor(exported.job.processedRows/exported.job.estimatedRows*100))}%`:"20%"}}/></div><button type="button" disabled={exported.cancelling} onClick={exported.cancel}>{exported.cancelling?"Cancelling…":"Cancel export"}</button></>}
      {exported.job.status==='completed'&&<button type="button" disabled={exported.downloading||Date.parse(exported.job.expiresAt)<=Date.now()} onClick={exported.download}>{exported.downloading?"Downloading…":exported.job.format==='xlsx'?"Download Excel":"Download CSV"}</button>}
    </div>}
    {applied&&<><div className="cdb-subheading"><h3>Report preview</h3>{result.data&&<Badge tone="good">{totalText(result.data.total)} matching accounts</Badge>}</div><p className="cdb-muted cdb-small">One row per account for the selected criteria. Expand an account to see each matching change, its before/after values and audit note. Names marked current GOLD are live reference details.</p><ResultState result={result} noun="report"/>{result.data&&<><div className="cdb-table-wrap"><table className="cdb-report-table"><thead><tr><th>Account number</th><th>Changes</th><th>Latest change</th><th>Updated by</th></tr></thead><tbody>{result.data.items.map(item=><tr key={item.id}><td>{text(item.accountNumber)}</td><td><ReportAccountChanges account={item}/></td><td>{formatDateTime(item.lastOccurredAt)}</td><td>{text(item.actors)}</td></tr>)}</tbody></table>{!result.data.items.length&&<p className="cdb-state">No accounts match these report criteria.</p>}</div><Pager data={result.data} loading={result.loading||previewPending||exported.busy} offset={offset} setOffset={page}/></>}</>}
  </div>;
}

function ReportAccountChanges({account,showAuditEvents=false}) {
  const titles=[...new Set(account.changes.map(change=>change.title))];
  return <div className="cdb-report-changes"><p className="cdb-muted cdb-small">{totalText(account.operationCount)} saved change{account.operationCount===1?'':'s'} · {totalText(account.eventCount)} audit event{account.eventCount===1?'':'s'}</p><ul className="cdb-report-summary">{titles.slice(0,3).map(title=><li key={title}>{title}</li>)}</ul>{titles.length>3&&<p className="cdb-muted cdb-small">{titles.length-3} more change summaries</p>}<details><summary>View all changes for account {text(account.accountNumber)}</summary><div className="cdb-report-events">{account.changes.map(change=><article key={change.id} className="cdb-event"><strong>{change.title}</strong><p className="cdb-muted cdb-small">{formatDateTime(change.occurredAt)} · {text(change.actor)}</p>{change.reason&&<p>Audit note: {change.reason}</p>}{change.action==='MIGRATION_BASELINE'&&<p className="cdb-muted cdb-small">Legacy starting snapshot; this is not a new business change.</p>}{change.fields.length>0&&<dl className="cdb-report-fields">{change.fields.map(field=><div key={field.label}><dt>{field.label}</dt><dd><span className="cdb-muted">{field.before}</span><span aria-label="changed to"> → </span><span>{field.after}</span></dd></div>)}</dl>}{showAuditEvents?<details className="cdb-original-event"><summary>View original audit event</summary><AuditEvent event={change}/></details>:<details className="cdb-small"><summary>Audit references</summary><p>Audit {change.id}<br/>Operation {change.operationId}</p></details>}</article>)}</div></details></div>;
}





