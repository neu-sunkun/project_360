import { useState } from 'react'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { configureWorkflowPlatformRuntime } from '../platform/runtime'
import { useCaseLiveRefresh } from './useCaseLiveRefresh'

describe('Cases revision recovery', () => {
  const a='a'.repeat(64), b='b'.repeat(64)
  let streams: ReadableStreamDefaultController<Uint8Array>[]
  let requests: string[], version: string, unavailable: boolean
  let cancelled = vi.fn<() => void>()
  const flush=async()=>{for(let i=0;i<20;i++)await Promise.resolve()}
  const signal=(revision: string,kind='revision')=>streams.at(-1)!.enqueue(new TextEncoder().encode(`event: ${kind}\ndata: {"protocol":2,"revision":"${revision}"}\n\n`))
  const reads=()=>requests.filter(path=>path==='/snapshot').length
  let fetcher: (path:string)=>Promise<Response>
  function Fixture({ deferUpdates = false, superseded = false }: { deferUpdates?: boolean; superseded?: boolean }) {
    const [shown,setShown]=useState(a)
    const recovery=useCaseLiveRefresh(async()=>{
      const result=await fetcher('/snapshot')
      if(superseded)return {success:false,superseded:true}
      if(!result.ok)return {success:false}
      const data=await result.json();setShown(data.revision)
      return {success:true,revision:data.revision}
    },{revision:shown, deferUpdates})
    return <><output aria-label="Revision">{shown}</output><output aria-label="Stale">{String(recovery.stale)}</output><output aria-label="Blocked">{String(recovery.blocked)}</output><output aria-label="Update available">{String(recovery.updateAvailable)}</output><button onClick={recovery.refresh}>Refresh</button><button onClick={recovery.retry}>Retry</button></>
  }
  beforeEach(()=>{
    vi.useFakeTimers();streams=[];requests=[];version=a;unavailable=false;cancelled=vi.fn<() => void>()
    Object.defineProperty(document,'visibilityState',{configurable:true,value:'visible'})
    fetcher=async path=>{
      requests.push(path)
      if(path.includes('/cases/changes'))return new Response(new ReadableStream<Uint8Array>({start(controller){streams.push(controller)},cancel:()=>{cancelled()}}),{headers:{'content-type':'text/event-stream'}})
      return new Response(JSON.stringify({revision:version}),{status:unavailable?503:200})
    }
    configureWorkflowPlatformRuntime({fetcher,caseApiBasePath:'/fixture'})
  })
  afterEach(async()=>{cleanup();await act(flush);vi.useRealTimers();configureWorkflowPlatformRuntime({})})
  it('does not mark a superseded page request stale or retry it',async()=>{
    render(<Fixture superseded/>);await act(flush)
    await act(async()=>{signal(b);await flush();await vi.advanceTimersByTimeAsync(200);await flush()})
    expect(reads()).toBe(1)
    expect(screen.getByLabelText('Stale')).toHaveTextContent('false')
    await act(async()=>{await vi.advanceTimersByTimeAsync(5000);await flush()})
    expect(reads()).toBe(1)
  })
  it('does not reread unchanged cases after sixty seconds with healthy revision signals',async()=>{
    render(<Fixture/>);await act(flush)
    for(let i=0;i<8;i++)await act(async()=>{signal(a);await flush();await vi.advanceTimersByTimeAsync(15000);await flush()})
    expect(reads()).toBe(0);expect(streams).toHaveLength(1)
  })
  it('detects a silently missed change from the next revision signal',async()=>{
    render(<Fixture/>);await act(flush);version=b
    await act(async()=>{signal(b);await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(reads()).toBe(1);expect(screen.getByLabelText('Revision')).toHaveTextContent(b)
  })
  it('retains repeated revision signals without fetching while browsing until explicit Refresh',async()=>{
    render(<Fixture deferUpdates/>);await act(flush);version=b
    await act(async()=>{signal(b);signal(b);await flush();await vi.advanceTimersByTimeAsync(1000);await flush()})
    expect(reads()).toBe(0);expect(screen.getByLabelText('Update available')).toHaveTextContent('true')
    await act(async()=>{fireEvent.click(screen.getByRole('button',{name:'Refresh'}));await vi.advanceTimersByTimeAsync(1);await flush()})
    expect(reads()).toBe(1);expect(screen.getByLabelText('Update available')).toHaveTextContent('false')
  })
  it('does not report a matching revision as new data while browsing',async()=>{
    render(<Fixture deferUpdates/>);await act(flush)
    await act(async()=>{signal(a);await flush();await vi.advanceTimersByTimeAsync(1000);await flush()})
    expect(reads()).toBe(0);expect(screen.getByLabelText('Update available')).toHaveTextContent('false')
  })
  it('does not fetch on focus when the displayed revision is current',async()=>{
    render(<Fixture/>);await act(flush)
    await act(async()=>{signal(a);window.dispatchEvent(new Event('focus'));await flush();await vi.advanceTimersByTimeAsync(200);await flush()})
    expect(reads()).toBe(0)
  })
  it('ignores focus with a pending update and resumes it on visibility return',async()=>{
    render(<Fixture/>);await act(flush);version=b
    Object.defineProperty(document,'visibilityState',{configurable:true,value:'hidden'})
    await act(async()=>{signal(b);await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(reads()).toBe(0)
    Object.defineProperty(document,'visibilityState',{configurable:true,value:'visible'})
    await act(async()=>{window.dispatchEvent(new Event('focus'));await vi.advanceTimersByTimeAsync(1);await flush()})
    expect(reads()).toBe(0)
    await act(async()=>{document.dispatchEvent(new Event('visibilitychange'));await vi.advanceTimersByTimeAsync(1);await flush()})
    expect(reads()).toBe(1);expect(screen.getByLabelText('Revision')).toHaveTextContent(b)
    await act(async()=>{window.dispatchEvent(new Event('focus'));await vi.advanceTimersByTimeAsync(200);await flush()})
    expect(reads()).toBe(1)
  })
  it('retries a failed notification-triggered read without waiting sixty seconds',async()=>{
    render(<Fixture/>);await act(flush);version=b;unavailable=true
    await act(async()=>{signal(b);await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(screen.getByLabelText('Stale')).toHaveTextContent('true');expect(reads()).toBe(1)
    unavailable=false
    await act(async()=>{await vi.advanceTimersByTimeAsync(1000);await flush()})
    expect(reads()).toBe(2);expect(screen.getByLabelText('Revision')).toHaveTextContent(b);expect(screen.getByLabelText('Stale')).toHaveTextContent('false')
  })
  it('coalesces duplicate and old invalidations without rolling data backward or looping',async()=>{
    render(<Fixture/>);await act(flush);version=b
    await act(async()=>{signal(b);signal(a);signal(b);await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(reads()).toBe(1)
    await act(async()=>{signal(a);await flush();await vi.advanceTimersByTimeAsync(150);await flush();await vi.advanceTimersByTimeAsync(5000);await flush()})
    expect(reads()).toBe(2);expect(screen.getByLabelText('Revision')).toHaveTextContent(b)
  })
  it('reconnects a stream that stops producing frames and reads the recovered revision',async()=>{
    render(<Fixture/>);await act(flush)
    await act(async()=>{signal(a);await flush();await vi.advanceTimersByTimeAsync(47000);await flush()})
    expect(cancelled).toHaveBeenCalled();expect(streams.length).toBeGreaterThan(1);version=b
    await act(async()=>{signal(b,'change');await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(screen.getByLabelText('Revision')).toHaveTextContent(b)
  })
  it('defers refresh while hidden and performs pending work on return',async()=>{
    render(<Fixture/>);await act(flush);version=b
    Object.defineProperty(document,'visibilityState',{configurable:true,value:'hidden'})
    await act(async()=>{signal(b);await flush();await vi.advanceTimersByTimeAsync(150);await flush()});expect(reads()).toBe(0)
    Object.defineProperty(document,'visibilityState',{configurable:true,value:'visible'})
    await act(async()=>{document.dispatchEvent(new Event('visibilitychange'));await vi.advanceTimersByTimeAsync(1);await flush()});expect(reads()).toBe(1)
  })
  it('retains a sixty-second compatibility fallback only for an old unversioned server',async()=>{
    render(<Fixture/>);await act(flush)
    await act(async()=>{for(let i=0;i<4;i++){streams.at(-1)!.enqueue(new TextEncoder().encode(': heartbeat\n\n'));await flush();await vi.advanceTimersByTimeAsync(15000)}await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(reads()).toBe(1)
  })
  it('manual Retry fetches pending state and unmount stops all recovery',async()=>{
    const view=render(<Fixture/>);await act(flush);version=b
    await act(async()=>{fireEvent.click(screen.getByRole('button',{name:'Retry'}));await flush()})
    await act(async()=>{await vi.advanceTimersByTimeAsync(1);await flush()})
    expect(reads()).toBe(1)
    expect(screen.getByLabelText('Revision')).toHaveTextContent(b)
    // Manual Retry reads even before the new stream sends any frame.
    await act(async()=>{signal(b,'change');await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(screen.getByLabelText('Revision')).toHaveTextContent(b)
    const count=reads();await act(async()=>{view.unmount();await flush();await vi.advanceTimersByTimeAsync(120000);await flush()});expect(reads()).toBe(count)
  })
  it('retains a change arriving while an earlier snapshot is in flight',async()=>{
    const normal=fetcher, c='c'.repeat(64)
    let complete: (value:Response)=>void = ()=>{}
    let first=true
    fetcher=async path=>{
      if(path==='/snapshot'&&first){first=false;requests.push(path);return new Promise<Response>(resolve=>{complete=resolve})}
      return normal(path)
    }
    render(<Fixture/>);await act(flush);version=b
    await act(async()=>{signal(b);await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    version=c
    await act(async()=>{signal(c);await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    await act(async()=>{complete(new Response(JSON.stringify({revision:b})));await flush();await vi.advanceTimersByTimeAsync(150);await flush()})
    expect(reads()).toBe(2);expect(screen.getByLabelText('Revision')).toHaveTextContent(c)
  })
  it('stops automatic reads and reconnection after the live endpoint denies access',async()=>{
    fetcher=async path=>{requests.push(path);return new Response('',{status:403})}
    configureWorkflowPlatformRuntime({fetcher,caseApiBasePath:'/fixture'})
    render(<Fixture/>);await act(flush)
    expect(screen.getByLabelText('Blocked')).toHaveTextContent('true')
    await act(async()=>{window.dispatchEvent(new Event('focus'));await vi.advanceTimersByTimeAsync(120000);await flush()})
    expect(reads()).toBe(0);expect(requests).toHaveLength(1)
  })
})
