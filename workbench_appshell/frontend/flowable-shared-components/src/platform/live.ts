import { workflowPlatformRuntime, type PlatformFetch } from './runtime'

function pause(ms: number, signal: AbortSignal) {
  return new Promise<void>(resolve => {
    const done = () => { clearTimeout(timer); signal.removeEventListener('abort', done); resolve() }
    const timer = setTimeout(done, ms)
    signal.addEventListener('abort', done, { once: true })
    if (signal.aborted) done()
  })
}

/** Invalidations contain no records. Every refresh goes through the normal authorized read API. */
export type LiveSignal = { kind: 'change' | 'revision'; protocol?: number; revision?: string }
export type LiveState = 'connecting' | 'live' | 'retrying' | 'denied'
export async function followChangeEvents(fetcher: PlatformFetch, url: string, signal: AbortSignal, changed: (event?: LiveSignal) => void,
  state?: (value: LiveState) => void) {
  let failures = 0
  while (!signal.aborted) {
    let reader: ReadableStreamDefaultReader<Uint8Array> | undefined
    const connection = new AbortController()
    let watchdog: ReturnType<typeof setTimeout> | undefined
    const touch = () => { clearTimeout(watchdog); watchdog = setTimeout(() => connection.abort(), 45_000) }
    const cancel = () => { void reader?.cancel().catch(() => {}) }
    signal.addEventListener('abort', cancel, { once: true })
    connection.signal.addEventListener('abort', cancel, { once: true })
    try {
      state?.('connecting'); touch()
      const response = await fetcher(url, { headers: { Accept: 'text/event-stream' }, signal: AbortSignal.any([signal, connection.signal]) })
      if ([401, 403, 404].includes(response.status)) { state?.('denied'); return }
      if (!response.ok || !response.headers.get('content-type')?.includes('text/event-stream') || !response.body) throw new Error('Live updates unavailable')
      reader = response.body.getReader()
      state?.('live')
      const decoder = new TextDecoder()
      let pending = ''
      while (!signal.aborted) {
        const chunk = await reader.read()
        if (chunk.done) break
        touch()
        pending = (pending + decoder.decode(chunk.value, { stream: true })).replace(/\r\n/g, '\n')
        if (pending.length > 65536) throw new Error('Live frame too large')
        let boundary: number
        while ((boundary = pending.indexOf('\n\n')) >= 0) {
          const frame = pending.slice(0, boundary); pending = pending.slice(boundary + 2)
          const kind = /^event:\s*(change|revision)\s*$/m.exec(frame)?.[1]
          if (kind) {
            failures = 0
            let metadata: { protocol?: number; revision?: string } = {}
            try {
              const data = JSON.parse(frame.split('\n').filter(line => line.startsWith('data:')).map(line => line.slice(5).trimStart()).join('\n'))
              if (data.protocol === 2 && typeof data.revision === 'string' && /^[a-f0-9]{64}$/.test(data.revision)) metadata = { protocol: 2, revision: data.revision }
            } catch { /* Older feeds carry only a generic invalidation. */ }
            changed({ kind: kind as LiveSignal['kind'], ...metadata })
          }
        }
      }
    } catch { failures++ }
    finally { clearTimeout(watchdog); signal.removeEventListener('abort', cancel); connection.signal.removeEventListener('abort', cancel); await reader?.cancel().catch(() => {}); reader?.releaseLock() }
    if (!signal.aborted) { state?.('retrying'); await pause(Math.min(30000, 1000 * 2 ** Math.min(failures, 5)), signal) }
  }
}

export function followModuleChanges(source: 'workflow' | 'cases', params: string, signal: AbortSignal, changed: (event?: LiveSignal) => void, state?: (value: LiveState) => void) {
  const runtime = workflowPlatformRuntime()
  const base = source === 'cases' ? runtime.caseApiBasePath + '/cases/changes' : runtime.workflowApiBasePath + '/changes'
  return followChangeEvents(runtime.fetcher, base + (params ? '?' + params : ''), signal, changed, state)
}
