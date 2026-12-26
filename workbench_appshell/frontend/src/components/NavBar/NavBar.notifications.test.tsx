import React from 'react'
import {afterEach,beforeEach,expect,it,vi} from 'vitest'
import {act,cleanup,fireEvent,render,screen,waitFor} from '@testing-library/react'
import {MemoryRouter,useLocation} from 'react-router-dom'
import NavBar from './NavBar'
const streams=vi.hoisted(()=>[] as any[])
vi.mock('../../notifications/stream',()=>({followNotifications:vi.fn((_api:any,options:any)=>{streams.push(options);return new Promise(()=>{})})}))
const item=(id:number)=>({id:String(id),title:'Case alert '+id,preview:'Approval needed',createdAt:new Date().toISOString(),readAt:null,targetPath:'/workflow/cases/'+id})
const user={provider:'entra',oid:'alice',name:'Alice',roles:['ta']}
const modules=[{path:'/workflow/cases',label:'Cases',key:'cases'}]
function Location(){return <output data-testid="location">{useLocation().pathname}</output>}
beforeEach(()=>{streams.length=0})
afterEach(()=>cleanup())

it('shows the published business date and reloads it when Workbench regains focus', async () => {
  let businessDate = '2026-12-10';
  const api = { get: vi.fn(async (path: string) => ({ data: path === '/business-date'
    ? { businessDate } : { unreadCount: 0, items: [] } })) };
  render(<MemoryRouter><NavBar apiClient={api} modules={modules} user={user}/></MemoryRouter>);
  expect(await screen.findByText('10 Dec 2026')).toBeInTheDocument();
  businessDate = '2026-12-11';
  fireEvent.focus(window);
  expect(await screen.findByText('11 Dec 2026')).toBeInTheDocument();
});

it('updates the bell and reconciles bursts larger than the summary before opening a case',async()=>{
 let items:any[]=[]
 const api={get:vi.fn(async(path:string)=>({data:path.endsWith('/summary')?{unreadCount:0,items:[]}:{items}})),patch:vi.fn(async()=>({data:{}}))}
 render(<MemoryRouter><NavBar apiClient={api} modules={modules} user={user}/><Location/></MemoryRouter>)
 await waitFor(()=>expect(streams.length).toBe(1))
 fireEvent.click(screen.getByRole('button',{name:'Notifications'}))
 await screen.findByText('No notifications yet.')
 items=Array.from({length:12},(_,i)=>item(i+1))
 await act(async()=>{streams[0].onSummary({unreadCount:12,items:items.slice(0,8)})})
 expect(screen.getByRole('button',{name:'Notifications, 12 unread'})).toBeInTheDocument()
 await screen.findByText('Case alert 12')
 fireEvent.click(screen.getByText('Case alert 12'))
 expect(screen.getByTestId('location')).toHaveTextContent('/workflow/cases/12')
})
it('aborts the old account stream and ignores its late snapshots',async()=>{
 const api={get:vi.fn(async()=>({data:{unreadCount:0,items:[]}}))}
 const view=render(<MemoryRouter><NavBar apiClient={api} modules={modules} user={user}/></MemoryRouter>)
 await waitFor(()=>expect(streams.length).toBe(1))
 const old=streams[0]
 view.rerender(<MemoryRouter><NavBar apiClient={api} modules={modules} user={{...user,oid:'bob'}}/></MemoryRouter>)
 await waitFor(()=>expect(streams.length).toBe(2))
 expect(old.signal.aborted).toBe(true)
 act(()=>old.onSummary({unreadCount:99,items:[item(99)]}))
 expect(screen.getByRole('button',{name:'Notifications'})).toBeInTheDocument()
 view.unmount();expect(streams[1].signal.aborted).toBe(true)
})

for (const [title,path] of [
 ['CSV export ready','/clients/master-search/exports/11111111-1111-4111-8111-111111111111'],
 ['PDPA consent creation confirmed','/clients/inhouse-systems/pdpa/history/11111111-1111-4111-8111-111111111111'],
 ['PDPA consent update confirmed','/clients/inhouse-systems/pdpa/history/22222222-2222-4222-8222-222222222222'],
 ['PDPA consent deletion confirmed','/clients/inhouse-systems/pdpa/history/33333333-3333-4333-8333-333333333333'],
 ['PDPA report downloaded','/clients/inhouse-systems/pdpa/reports/exports/44444444-4444-4444-8444-444444444444'],
]) {
 it('shows '+title+' immediately from the shared stream and preserves its client link',async()=>{
  let items:any[]=[]
  const api={get:vi.fn(async(path:string)=>({data:path.endsWith('/summary')?{unreadCount:0,items:[]}:{items}})),
   patch:vi.fn(async()=>({data:{}}))}
  const clientModules=[{path:'/clients/360',key:'client-360'},
   {path:'/clients/master-search',key:'master-search'},
   {path:'/clients/inhouse-systems',key:'inhouse-systems'}]
  const interval=vi.spyOn(globalThis,'setInterval')
  try {
   render(<MemoryRouter><NavBar apiClient={api} modules={clientModules} user={user}/><Location/></MemoryRouter>)
   await waitFor(()=>expect(streams.length).toBe(1))
   items=[{...item(1),title,targetPath:path}]
   await act(async()=>streams[0].onSummary({unreadCount:1,items}))
   expect(screen.getByRole('button',{name:'Notifications, 1 unread'})).toBeInTheDocument()
   expect(interval.mock.calls.some(([,delay])=>delay===30_000)).toBe(false)
   expect(api.get.mock.calls.filter(([path])=>path==='/notifications/summary')).toHaveLength(1)
   fireEvent.click(screen.getByRole('button',{name:'Notifications, 1 unread'}))
   const notification=await screen.findByText(title)
   await waitFor(()=>expect(api.patch).toHaveBeenCalledWith('/notifications/read-all'))
   items=items.map(value=>({...value,readAt:new Date().toISOString()}))
   await act(async()=>streams[0].onSummary({unreadCount:0,items}))
   await waitFor(()=>expect(notification.closest('button')).toHaveClass('wb-topbar__notification-item--unread'))
   fireEvent.click(notification)
   expect(screen.getByTestId('location')).toHaveTextContent(path)
  } finally { interval.mockRestore() }
 })
}
