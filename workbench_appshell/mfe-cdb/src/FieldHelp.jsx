import React, { useEffect, useId, useState } from 'react';
import { createPortal } from 'react-dom';

export default function FieldHelp({ label, children }) {
  const id = useId();
  const [position,setPosition]=useState(null);
  const show=event=>{const rect=event.currentTarget.getBoundingClientRect();setPosition({left:Math.max(12,Math.min(rect.left,window.innerWidth-292)),top:rect.bottom+150<window.innerHeight?rect.bottom+8:Math.max(12,rect.top-142)});};
  useEffect(()=>{if(!position)return;const close=()=>setPosition(null);window.addEventListener('scroll',close,true);window.addEventListener('resize',close);return ()=>{window.removeEventListener('scroll',close,true);window.removeEventListener('resize',close);};},[position]);
  return <span className="cdb-help"><button type="button" className="cdb-help-button" aria-label={`About ${label}`} aria-describedby={position?id:undefined} onFocus={show} onBlur={()=>setPosition(null)} onMouseEnter={show} onMouseLeave={event=>{if(document.activeElement!==event.currentTarget)setPosition(null);}} onClick={show} onKeyDown={event=>{if(event.key==='Escape'){event.stopPropagation();setPosition(null);}}}>i</button>{position&&createPortal(<span id={id} role="tooltip" className="cdb-tooltip" style={position}>{children}</span>,document.body)}</span>;
}
