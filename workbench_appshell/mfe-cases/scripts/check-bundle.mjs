import {readFile} from 'node:fs/promises'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
import {pathToFileURL} from 'node:url'
import {createServer} from 'node:http'
const dependencies = createRequire(new URL('../../frontend/package.json', import.meta.url))
const {JSDOM} = await import(pathToFileURL(dependencies.resolve('jsdom')).href)
const {default:axios} = await import(pathToFileURL(dependencies.resolve('axios')).href)
const output = new URL('../dist/',import.meta.url)
const manifest=JSON.parse(await readFile(new URL('manifest.json',output),'utf8'))
const sri=bytes=>'sha384-'+createHash('sha384').update(bytes).digest('base64')
const bundle=await readFile(new URL(manifest.entry,output))
assert.equal(sri(bundle),manifest.integrity,'Cases JS must match its manifest')
assert.equal(bundle.toString().includes('/workflow/workflows/new'),false,'Cases must not bundle local designer routes')
let styles=''
for(const style of manifest.styles) {
  const bytes=await readFile(new URL(style.file,output))
  assert.equal(sri(bytes),style.integrity,'Cases CSS must match its manifest')
  styles+=bytes.toString()
}
assert.match(styles,/data:.*base64/,'Cases fonts must survive verified-blob loading without relative asset fetches')
const dom=new JSDOM('<!doctype html><div id="cases"></div>',{url:'http://localhost:5173/workflow/cases',pretendToBeVisual:true})
for(const name of ['window','document','navigator','HTMLElement','Element','Node','MutationObserver','getComputedStyle','requestAnimationFrame','cancelAnimationFrame'])
  Object.defineProperty(globalThis,name,{value:typeof dom.window[name]==='function'&&['getComputedStyle','requestAnimationFrame','cancelAnimationFrame'].includes(name)?dom.window[name].bind(dom.window):dom.window[name],configurable:true})
globalThis.ResizeObserver=class {observe(){} disconnect(){}}
const remote=await import(new URL(manifest.entry,output).href)
assert.equal(remote.contractVersion,1)
assert.equal(typeof remote.mount,'function');assert.equal(typeof remote.unmount,'function')
const container=document.getElementById('cases')
const calls=[],navigation=[]
const apiClient={request:async config=>{
  calls.push(config)
  assert.match(config.url,/^\/services\/workflow-platform(?:-cases|-notifications)?\/api\/v1\//)
  assert.equal(config.method,'GET','Artifact smoke test cannot mutate external data')
  const data=config.url.includes('/cases/page')?{items:[],totalElements:0,totalPages:0,page:0,size:25}:[]
  return {status:200,data,headers:{'content-type':'application/json'}}
}}
async function until(condition,label) {
  const deadline=Date.now()+5000
  while(!condition()) {if(Date.now()>deadline)throw new Error(label);await new Promise(resolve=>setTimeout(resolve,10))}
}
const props={apiClient,roles:['sup'],pathname:'/workflow/cases?view=list',navigate:path=>navigation.push(path),styleText:styles}
remote.mount(container,props)
await until(()=>container.shadowRoot?.querySelector('h1')?.textContent==='Cases'&&calls.some(call=>call.url.includes('/cases/page')),'Built Cases list did not render')
const create=container.shadowRoot.querySelector('a[href="/workflow/cases/new"]')
assert.ok(create,'Built Cases must use its full Workbench create route')
create.dispatchEvent(new dom.window.MouseEvent('click',{bubbles:true,cancelable:true,button:0}))
await until(()=>navigation.includes('/workflow/cases/new'),'Cases navigation was not delegated to Workbench')
remote.unmount(container)
assert.ok(calls.every(call=>call.signal?.aborted),'Unmount must abort all Cases HTTP requests')
assert.equal(container.shadowRoot.childNodes.length,0,'Cases must remove the root and injected style on unmount')
remote.unmount(container)
remote.mount(container,{...props,pathname:'/workflow/cases/new?origin=deep-link'})
await until(()=>container.shadowRoot?.querySelector('h1')?.textContent==='Create case','Cases deep link did not render')
remote.unmount(container)
assert.equal(container.shadowRoot.childNodes.length,0)

// Exercise the actual host HTTP bridge, SSE parser and row refresh together.
// This loopback server contains only fixtures; no application data is changed.
let pendingApproval=false, liveResponse, liveClosed=false, failNextSnapshot=false
let totalCases=60, snapshotSequence=0
const browseSnapshots=new Map()
const revision=()=> (pendingApproval?'b':'a').repeat(64)
const liveCalls=[]
const sample=(approval=pendingApproval,page=0)=>({id:1+page*25,caseNumber:'CA-LIVE-FIXTURE-'+page,requestTypeName:'Fixture request',
  status:approval?'PENDING_APPROVAL':'SUBMITTED',createdAt:'2026-10-01T00:00:00Z',
  workflow:{workflowDefinitionKey:'fixture',status:approval?'RUNNING':'PENDING_START',
    ...(approval?{workflowInstanceId:'fixture-process'}:{})}})
const server=createServer((request,response)=>{
  assert.equal(request.headers.authorization,'Bearer fixture-token')
  assert.equal(request.headers['x-session-id'],'fixture-session')
  if(request.url.includes('/cases/changes')) {
    response.writeHead(200,{'content-type':'text/event-stream'})
    response.flushHeaders()
    liveResponse=response
    response.on('close',()=>{liveClosed=true})
    response.write('event: change\ndata: '+JSON.stringify({protocol:2,revision:revision(),changed:true})+'\n\n')
    return
  }
  let data=[]
  if(request.url.includes('/cases/page')&&failNextSnapshot) {
    failNextSnapshot=false
    response.writeHead(503,{'content-type':'application/json'})
    response.end(JSON.stringify({message:'Fixture snapshot unavailable',code:'FIXTURE_UNAVAILABLE'}));return
  }
  let snapshotRevision=revision()
  if(request.url.includes('/cases/page')) {
    const query=new URL(request.url,'http://fixture').searchParams,page=Number(query.get('page')||0)
    const token=query.get('snapshot')||'fixture-snapshot-'+(++snapshotSequence)
    if(!browseSnapshots.has(token))browseSnapshots.set(token,{approval:pendingApproval,total:totalCases,revision:revision()})
    const saved=browseSnapshots.get(token);snapshotRevision=saved.revision
    data={items:[sample(saved.approval,page)],totalElements:saved.total,totalPages:Math.ceil(saved.total/25),page,size:25,snapshotToken:token,snapshotRevision}
  }
  else if(request.url.includes('/workflow/sync')) data=sample()
  else if(request.url.includes('/tasks/case-page')) data=[{processInstanceId:'fixture-process',available:true,tasks:[]}]
  else if(request.url.includes('/diagram')) data={childProcesses:[]}
  response.writeHead(200,{'content-type':'application/json','x-case-revision':snapshotRevision})
  response.end(JSON.stringify(data))
})
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
try {
  const client=axios.create({baseURL:`http://127.0.0.1:${server.address().port}`})
  client.interceptors.request.use(config=>{
    config.headers.Authorization='Bearer fixture-token'
    config.headers['x-session-id']='fixture-session'
    liveCalls.push(config)
    return config
  })
  remote.mount(container,{...props,pathname:'/workflow/cases',apiClient:client})
  await until(()=>container.shadowRoot.textContent.includes('SUBMITTED')&&liveResponse,'Initial live Cases row did not render')
  pendingApproval=true
  failNextSnapshot=true
  liveResponse.write('event: revi')
  liveResponse.write('sion\ndata: '+JSON.stringify({protocol:2,revision:revision(),changed:true})+'\n\n')
  await until(()=>container.shadowRoot.textContent.includes("We couldn't load the cases"),'Failed snapshot must show an understandable error')
  await until(()=>container.shadowRoot.textContent.includes('PENDING_APPROVAL'),'Cases row did not refresh while SSE remained open')
  assert.equal(liveResponse.writableEnded,false,'Refresh must occur before the stream ends')
  assert.ok(liveCalls.some(call=>call.url.includes('stable=true')),'Case list must request stable authorized browsing')
  await until(()=>!container.shadowRoot.textContent.includes('may be out of date'),'Successful retry must clear stale state')
  const snapshots=liveCalls.filter(call=>call.url.includes('/cases/page')).length
  liveResponse.write('event: revision\ndata: '+JSON.stringify({protocol:2,revision:revision(),changed:true})+'\n\n')
  await new Promise(resolve=>setTimeout(resolve,350))
  assert.equal(liveCalls.filter(call=>call.url.includes('/cases/page')).length,snapshots,'Matching revision must not reload case data')
  const button=name=>[...container.shadowRoot.querySelectorAll('button')].find(node=>node.getAttribute('aria-label')===name||node.textContent.trim()===name)
  button('Next Page').click()
  await until(()=>container.shadowRoot.textContent.includes('CA-LIVE-FIXTURE-1'),'Second snapshot page did not load')
  const beforeNotice=liveCalls.filter(call=>call.url.includes('/cases/page')).length
  pendingApproval=false;totalCases=80
  liveResponse.write('event: revision\ndata: '+JSON.stringify({protocol:2,revision:revision(),changed:true})+'\n\n')
  await until(()=>button('Refresh'),'Later page must offer Refresh for new scoped data')
  await new Promise(resolve=>setTimeout(resolve,350))
  assert.equal(liveCalls.filter(call=>call.url.includes('/cases/page')).length,beforeNotice,'Prompt must not fetch new data without consent')
  button('Next Page').click()
  await until(()=>container.shadowRoot.textContent.includes('CA-LIVE-FIXTURE-2'),'Next snapshot page did not load')
  assert.ok(container.shadowRoot.textContent.includes('PENDING_APPROVAL'),'Navigation must retain old snapshot row state')
  assert.ok(container.shadowRoot.textContent.includes('51–60 of 60 cases'),'Navigation must retain old snapshot count')
  await until(()=>button('Refresh')&&!button('Refresh').disabled,'Refresh must become available after page loading finishes')
  button('Refresh').click()
  await until(()=>container.shadowRoot.textContent.includes('Page 1 of 4')&&container.shadowRoot.textContent.includes('SUBMITTED'),'Refresh must reset paging and use new data')
  assert.ok(!button('Refresh'),'Successful Refresh must clear the update prompt')
  assert.ok(liveCalls.some(call=>call.url.includes('/tasks/case-page')),'Current server must use one page task-summary request')
  assert.ok(!liveCalls.some(call=>call.url.includes('/diagram')),'Case list task discovery must not download BPMN diagrams')
  remote.unmount(container)
  await until(()=>liveClosed,'Unmount did not close the live HTTP connection')
  assert.ok(liveCalls.every(call=>call.signal.aborted),'Unmount must abort live and REST requests')
} finally {
  remote.unmount(container)
  server.closeAllConnections()
  await new Promise((resolve,reject)=>server.close(error=>error?reject(error):resolve()))
}
dom.window.close()
console.log('Cases built artifact: integrity, authenticated recovery, stable paging/update prompt/explicit Refresh reset, revision suppression and abort cleanup passed.')
