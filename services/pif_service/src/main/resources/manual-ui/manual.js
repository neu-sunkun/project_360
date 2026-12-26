'use strict';
const $ = id => document.getElementById(id);
let config, view, preview, dirty = false, busy = false;
function el(tag, text, cls) { const node = document.createElement(tag); if (text != null) node.textContent = text; if (cls) node.className = cls; return node; }
function message(text, error = false) { $('status').textContent = text; $('status').className = error ? 'error' : ''; $('status').hidden = !text; }
async function api(path, body) {
  const response = await fetch('/manual/api/' + path, body === undefined ? {} : {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(body)});
  const result = await response.json(); if (!response.ok) throw new Error(result.message || 'The request could not be completed.'); return result;
}
async function run(task) { if (busy) return; busy = true; controls(); message('Working…'); try { await task(); } catch (error) { message(error.message, true); } finally { busy = false; controls(); } }
function controls() {
  document.querySelectorAll('button').forEach(button => button.disabled = busy);
  const closed = view && view.draft.stage !== 'REVIEW';
  ['save','preview','return','add-client','add-underlying'].forEach(id => $(id).disabled = busy || !!closed);
  $('capture').disabled = busy || !preview || dirty || !view?.canCapture || (!!view?.draft.report.warnings.length && !$('ack').checked);
  if (view) $('review').querySelectorAll('input,select,textarea').forEach(input => input.disabled = busy || !!closed);
  if (view) $('review').querySelectorAll('.row button').forEach(button => button.disabled = busy || !!closed);
}
function step(number) { document.querySelectorAll('[data-step]').forEach(node => node.classList.toggle('active', Number(node.dataset.step) <= number)); }
function providerNote() { $('provider-note').textContent = $('provider').value === 'BEDROCK' ? (config.bedrockEnabled ? `${config.model} · ${config.region}. The email subject and body are sent to AWS Bedrock using your AWS identity. Use data approved for this account and region.` : `${config.model} · ${config.region}. Live AI extraction is disabled pending approved model access in Singapore. No email content will be sent to AWS.`) : 'Offline parser for supported quote labels and account references. This is not an AI accuracy test. No data is sent to AWS.'; }
function markDirty() { dirty = true; preview = null; $('preview-panel').hidden = true; $('ack').checked = false; step(2); controls(); }
function input(label, value, max = 500) { const wrap = el('label', label); const node = el('input'); node.value = value ?? ''; node.maxLength = max; wrap.append(node); return [wrap,node]; }
function renderView(next) {
  view = next; dirty = false; $('paste').hidden = true; $('review').hidden = false;
  const order = view.draft.order, report = view.draft.report, closed = view.draft.stage !== 'REVIEW';
  $('order-meta').textContent = `${order.trCode} · DRAFT V${order.version} · ${report.provider === 'BEDROCK' ? report.model : 'OFFLINE PARSER'} · ${(report.elapsedMs/1000).toFixed(1)}s${report.inputTokens ? ` · ${report.inputTokens + report.outputTokens} tokens` : ''}`;
  $('stage').textContent = view.draft.stage; $('fields').replaceChildren(); $('internal-fields').replaceChildren();
  view.fields.forEach(field => {
    const wrap = el('label', null, field.mandatory && !field.value ? 'missing' : ''); const title = el('span', null, 'field-label');
    title.append(el('span', field.label + (field.mandatory ? ' *' : '')), el('span', field.source?.replaceAll('_',' ') || '—', 'provenance'));
    const node = el('input'); node.value = field.value ?? ''; node.maxLength = 500; node.dataset.field = field.key; node.title = report.evidence[field.key] || '';
    wrap.append(title,node); $(field.internal ? 'internal-fields' : 'fields').append(wrap);
  });
  $('fees').value = order.feeRemarks ?? ''; $('underlyings').replaceChildren(); order.underlyings.forEach(addUnderlying);
  $('clients').replaceChildren(); order.clients.forEach(addClient);
  $('checks').replaceChildren();
  if (!view.flags.length) $('checks').append(el('p','All required checks passed. Confirm the terms against the source.','check pass'));
  view.flags.forEach(flag => $('checks').append(el('p', flag.message, 'check' + (flag.blocking ? ' blocking' : ''))));
  $('warnings').replaceChildren(); report.warnings.forEach(warning => $('warnings').append(el('p',warning,'check')));
  $('ack-row').hidden = !report.warnings.length || closed;
  $('source-subject').textContent = view.draft.subject || '(No subject)'; $('source-body').textContent = view.draft.body;
  $('history').replaceChildren(); view.draft.history.forEach(event => {const li = el('li');li.append(el('strong',event.type),document.createTextNode(new Date(event.at).toLocaleTimeString() + ' · ' + event.detail));$('history').append(li);});
  $('return-panel').hidden = closed; controls();
}
function addUnderlying(item = {}) {
  const row = el('div',null,'row underlying');
  [['Ticker',item.ticker,40,'ticker'],['Name',item.name,200,'name'],['Initial spot',item.spot,40,'spot']].forEach(([label,value,max,key]) => {const [wrap,node] = input(label,value,max);node.dataset.key=key;row.append(wrap);});
  const remove = el('button','Remove','secondary small');remove.type='button';remove.onclick=()=>{row.remove();markDirty();};row.append(remove);$('underlyings').append(row);
}
function addClient(item = {}) {
  const row = el('div',null,'row client-row'); const wrap = el('label','Registered account'), select = el('select'); select.dataset.key='accountNumber';
  select.append(new Option('Choose account…',''));
  if (item.accountNumber && !config.clients.some(c=>c.accountNumber===item.accountNumber)) select.append(new Option(item.accountNumber+' · unresolved',item.accountNumber));
  config.clients.forEach(c=>select.append(new Option(`${c.accountNumber} · ${c.name} · ${c.trCode}`,c.accountNumber))); select.value=item.accountNumber??'';wrap.append(select);row.append(wrap);
  [['Currency',item.currency,3,'currency'],['Amount',item.amount,30,'amount']].forEach(([label,value,max,key]) => {const [labelNode,node]=input(label,value,max);node.dataset.key=key;if(key==='amount')node.inputMode='decimal';row.append(labelNode);});
  const remove = el('button','Remove','secondary small');remove.type='button';remove.onclick=()=>{row.remove();markDirty();};row.append(remove);
  const identity = el('p',null,'help');const update=()=>{const c=config.clients.find(c=>c.accountNumber===select.value);identity.textContent=c?`${c.name} · ${c.email} · ${c.trCode}`:'Select an account from the register.';};select.onchange=update;update();row.append(identity);$('clients').append(row);
}
function changes() {
  const fields={};document.querySelectorAll('[data-field]').forEach(input=>fields[input.dataset.field]=input.value);
  const rows=selector=>[...document.querySelectorAll(selector)].map(row=>Object.fromEntries([...row.querySelectorAll('[data-key]')].map(input=>[input.dataset.key,input.value])));
  const clients=rows('#clients .row').map(c=>{if(c.amount.trim() && !/^\d+(\.\d+)?$/.test(c.amount.trim()))throw new Error('Use a plain positive number for each client amount, without commas.');return {...c,amount:c.amount.trim()||null};});
  return {fields,underlyings:rows('#underlyings .row'),clients,feeRemarksChanged:true,feeRemarks:$('fees').value};
}
function renderPreview(result) {
  renderView(result.view); preview=result; $('preview-panel').hidden=false;
  const closed=view.draft.stage!=='REVIEW'; $('preview-title').textContent=closed?'Captured emails · no delivery':'Email preview';
  $('capture').hidden=closed; $('capture-note').textContent=closed?'Captured in this tab. Download the test result to keep a copy. No email was sent.':'Inspect every email before capturing. Editing the order requires a new preview.';
  $('email-tabs').replaceChildren();result.emails.forEach((email,index)=>{const button=el('button',email.kind==='CLIENT_PIF'?`Client · ${email.accountNumber}`:email.kind==='PRODUCTS_DESK'?'Products Desk':'Return to TR');button.type='button';button.setAttribute('role','tab');button.onclick=()=>showEmail(index);$('email-tabs').append(button);});
  showEmail(0);step(closed?4:3); controls(); $('preview-panel').scrollIntoView({behavior:'smooth',block:'start'});
}
function showEmail(index) {
  [...$('email-tabs').children].forEach((button,i)=>button.setAttribute('aria-selected',i===index?'true':'false'));
  const email=preview.emails[index];$('email-detail').replaceChildren();if(!email)return;
  const headers=el('dl',null,'email-headers');const addresses=list=>list.map(a=>a.name?`${a.name} <${a.email}>`:a.email).join('; ');
  [['To',addresses(email.to)],['Cc',addresses(email.cc)],['Subject',email.subject],['Template',`${email.templateKey} · local v${email.templateVersion}`]].forEach(([key,value])=>headers.append(el('dt',key),el('dd',value||'—')));
  $('email-detail').append(headers,el('pre',email.textBody,'email-body'));
}
$('provider').onchange=providerNote;
$('sample').onclick=()=>{$('sender').value='marcus.tan@example.com';$('subject').value='Order placement · synthetic FCN';$('body').value=config.sample;$('provider').value='RULE_BASED';providerNote();message('Synthetic example loaded. Extract it to start the offline test.');};
$('extract').onclick=()=>run(async()=>{if(!$('body').value.trim())throw new Error('Paste an email or load the synthetic example first.');const result=await api('extract',{sender:$('sender').value,subject:$('subject').value,body:$('body').value,provider:$('provider').value});renderView(result);step(2);message('Extraction ready. Check each term, underlying and client allocation against the source.');});
$('review').addEventListener('input',event=>{if(!['ack','return-note'].includes(event.target.id))markDirty();});
$('review').addEventListener('change',event=>{if(!['ack','return-note'].includes(event.target.id))markDirty();});
$('ack').onchange=controls;
$('add-underlying').onclick=()=>{addUnderlying();markDirty();};$('add-client').onclick=()=>{addClient();markDirty();};
$('save').onclick=()=>run(async()=>{renderView(await api('review',{draft:view.draft,changes:changes()}));preview=null;$('preview-panel').hidden=true;message('Draft saved in this tab. Validation checks refreshed.');});
$('preview').onclick=()=>run(async()=>{renderPreview(await api('preview',{draft:view.draft,changes:changes()}));message(view.canCapture?'Preview ready. Inspect the client and internal emails.':'Preview ready. Resolve the blocking checks before capturing.');});
$('capture').onclick=()=>run(async()=>{renderPreview(await api('capture',{draft:view.draft,previewHash:preview.previewHash,warningsReviewed:$('ack').checked}));message(`${preview.emails.length} emails captured for inspection. No emails were sent.`);});
$('return').onclick=()=>run(async()=>{if(!$('return-note').value.trim())throw new Error('Enter a return note first.');if(dirty)renderView(await api('review',{draft:view.draft,changes:changes()}));renderPreview(await api('return',{draft:view.draft,note:$('return-note').value}));message('Return email captured for inspection. No email was sent.');});
$('new-test').onclick=()=>{if(view&&!confirm('Clear this test? Download the result first if you want to keep it.'))return;location.reload();};
$('download').onclick=()=>{const url=URL.createObjectURL(new Blob([JSON.stringify(preview,null,2)],{type:'application/json'}));const link=el('a');link.href=url;link.download=`pif-test-${view.draft.order.id}.json`;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
run(async()=>{config=await api('config');config.trs.forEach(tr=>$('sender').append(new Option(`${tr.name} · ${tr.code}`,tr.email)));providerNote();step(1);message('');});
