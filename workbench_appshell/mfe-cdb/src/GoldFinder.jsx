import React, { useEffect, useId, useState } from 'react';
import FieldHelp from './FieldHelp';
import { createLookupSearch, LOOKUP_MIN_CHARACTERS } from './utils/cdbLookup';

export default function GoldFinder({apiClient,kind,title,selected,onSelect,onClear,disabled=false,required=false,help,accountType}) {
  const id=useId(),[query,setQuery]=useState(''),[expanded,setExpanded]=useState(false),[active,setActive]=useState(-1),[retry,setRetry]=useState(0);
  const [state,setState]=useState({query:'',loading:false,items:[],error:null});
  const search=query.trim(),eligible=!disabled&&expanded&&search.length>=LOOKUP_MIN_CHARACTERS;
  const current=state.query===search?state:{loading:eligible,items:[],error:null};
  const items=eligible?current.items:[],visible=eligible&&items.length>0;
  useEffect(()=>{const finder=createLookupSearch(apiClient,kind,setState,accountType);finder.update(query,!disabled&&expanded);return finder.dispose;},[apiClient,kind,query,disabled,expanded,retry,accountType]);
  useEffect(()=>setActive(-1),[kind,query,accountType]);
  const choose=item=>{setQuery(item.number?`${item.number} · ${item.name||item.idNumber||''}`:item.name||item.idNumber||'');setExpanded(false);setActive(-1);onSelect(item);};
  const keyDown=event=>{
    if(event.key==='Escape'){event.preventDefault();setExpanded(false);setActive(-1);}
    if(event.key==='ArrowDown'||event.key==='ArrowUp'){event.preventDefault();setExpanded(true);if(items.length)setActive(n=>n<0?(event.key==='ArrowDown'?0:items.length-1):(n+(event.key==='ArrowDown'?1:-1)+items.length)%items.length);}
    if(event.key==='Enter'&&expanded){event.preventDefault();if(items[active])choose(items[active]);}
  };
  const source=kind==='cdb-accounts'?'CDB':'GOLD';
  return <div className="cdb-gold-finder" onBlur={event=>{if(!event.currentTarget.contains(event.relatedTarget))setExpanded(false);}}>
    <div className="cdb-label-row"><label htmlFor={id}>{title}{required&&<span className="cdb-required" aria-hidden="true"> *</span>}</label>{help&&<FieldHelp label={title}>{help}</FieldHelp>}</div>
    <input id={id} className="cdb-lookup-input" role="combobox" aria-label={title} aria-required={required} aria-autocomplete="list" aria-expanded={visible} aria-controls={visible?`${id}-results`:undefined} aria-activedescendant={visible&&active>=0?`${id}-option-${active}`:undefined} aria-describedby={`${id}-hint`} autoComplete="off" value={query} disabled={disabled} maxLength={160} onFocus={()=>{if(!selected)setExpanded(true);}} onKeyDown={keyDown} onChange={event=>{setQuery(event.target.value);setExpanded(true);onClear?.();}} placeholder={kind==='customers'?'ID number or name':kind==='dealers'?'Dealer code or name':'Account number, ID or name'}/>
    <p id={`${id}-hint`} className="cdb-field-hint">Type at least 3 characters to see suggestions.{selected&&<> Selected: <strong>{selected.number||selected.name||selected.idNumber}</strong>{selected.number&&selected.name?` · ${selected.name}`:''}</>}</p>
    <div className="cdb-lookup-status" role="status" aria-live="polite">{eligible&&current.loading?'Searching…':eligible&&!current.error&&!current.loading&&!items.length?`No matching ${source} records found.`:''}</div>
    {eligible&&current.error&&<p role="alert" className="cdb-field-hint">The lookup failed. <button type="button" onClick={()=>setRetry(n=>n+1)}>Retry</button></p>}
    {visible&&<><div id={`${id}-results`} role="listbox" aria-label={`${title} suggestions`} className="cdb-lookup-results">{items.map((item,index)=><button key={item.id} id={`${id}-option-${index}`} type="button" role="option" aria-selected={index===active} onMouseDown={event=>event.preventDefault()} onClick={()=>choose(item)}>{item.number&&<strong>{item.number} · </strong>}{item.name||item.idNumber}{item.idNumber&&<small>{item.idNumber}</small>}</button>)}</div>{items.length>=25&&<p className="cdb-field-hint">Showing 25 suggestions. Type more characters to narrow the matches.</p>}</>}
  </div>;
}
