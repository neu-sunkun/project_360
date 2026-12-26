import { useEffect, useRef, useState } from 'react'
import { followModuleChanges, type LiveSignal } from '../platform/live'

export type CaseRefreshResult = { success: boolean; revision?: string; denied?: boolean; superseded?: boolean }

/** Cases-only recovery: no healthy protocol-2 polling; retries retain intent until a read succeeds. */
export function useCaseLiveRefresh(refresh: () => Promise<CaseRefreshResult>, options: { busy?: boolean; revision?: string; caseId?: number; onDenied?: () => void; deferUpdates?: boolean } = {}) {
  const latest = useRef(refresh)
  const busy = useRef(options.busy)
  const applied = useRef(options.revision)
  const onDenied = useRef(options.onDenied)
  const deferred = useRef(options.deferUpdates)
  const acknowledge = useRef<() => void>(() => {})
  const requestRefresh = useRef<() => void>(() => {})
  const [updateAvailable, setUpdateAvailable] = useState(false)
  const [stale, setStale] = useState(false)
  const [disconnected, setDisconnected] = useState(false)
  const [blocked, setBlocked] = useState(false)
  const [connectionGeneration, reconnect] = useState(0)
  useEffect(() => { latest.current = refresh; busy.current = options.busy; applied.current = options.revision; onDenied.current = options.onDenied }, [refresh, options.busy, options.revision, options.onDenied])
  useEffect(() => { deferred.current = options.deferUpdates; acknowledge.current() }, [options.deferUpdates, options.revision])
  const caseId = options.caseId
  useEffect(() => {
    const lifetime = new AbortController()
    let running = false, pending = false, denied = false, versioned = false
    let sequence = 0, attempts = 0
    let announced: string | undefined, pendingChange = false, userRequested = connectionGeneration > 0
    let timer: ReturnType<typeof setTimeout> | undefined
    let compatibility: ReturnType<typeof setTimeout> | undefined
    const schedule = (delay: number) => {
      clearTimeout(timer)
      if (!lifetime.signal.aborted && !denied) timer = setTimeout(() => void update(), delay)
    }
    const update = async () => {
      if (lifetime.signal.aborted || denied) return
      if (deferred.current && !userRequested) { if (pendingChange) setUpdateAvailable(true); return }
      if (running) { pending = true; return }
      if (document.visibilityState === 'hidden') { pending = true; return }
      if (busy.current) { pending = true; schedule(250); return }
      running = true; pending = false
      const started = sequence
      let result: CaseRefreshResult
      try { result = await latest.current() } catch { result = { success: false } }
      running = false
      if (lifetime.signal.aborted) return
      if (result.superseded) { if (pending) schedule(150); return }
      if (result.denied) { denied = true; setStale(true); setBlocked(true); onDenied.current?.(); return }
      if (!result.success) {
        pending = true; setStale(true)
        schedule(Math.min(30_000, 1000 * 2 ** Math.min(attempts++, 5)))
        return
      }
      applied.current = result.revision
      attempts = 0; setStale(false); setBlocked(false)
      userRequested = false
      if (started === sequence || (announced && announced === result.revision)) {
        pending = false; pendingChange = false; setUpdateAvailable(false)
      }
      // A snapshot sampled after the triggering event may be newer than that event.
      if (pending || started !== sequence) schedule(150)
    }
    const changed = (event?: LiveSignal) => {
      if (event?.protocol === 2) { versioned = true; clearTimeout(compatibility) }
      if (event?.revision && event.revision === applied.current) return
      announced = event?.revision; pendingChange = true
      sequence++; pending = true
      if (deferred.current && !userRequested) { setUpdateAvailable(true); return }
      schedule(150)
    }
    const fallback = () => {
      if (versioned || lifetime.signal.aborted) return
      changed(); compatibility = setTimeout(fallback, 60_000)
    }
    // Rolling compatibility only. Cleared as soon as the server advertises revisions.
    compatibility = setTimeout(fallback, 60_000)
    acknowledge.current = () => {
      if (!running && announced && announced === applied.current) {
        pending = false; pendingChange = false; setUpdateAvailable(false); setStale(false); clearTimeout(timer)
      } else if (!deferred.current && pending) schedule(0)
    }
    requestRefresh.current = () => { if (!denied) { userRequested = true; pending = true; schedule(0) } }
    // Retry belongs to the new connection lifetime; its timer must survive reconnect cleanup.
    if (connectionGeneration > 0) { pending = true; schedule(0) }
    void followModuleChanges('cases', caseId ? 'caseIds=' + caseId : '', lifetime.signal, changed, state => {
      if (lifetime.signal.aborted) return
      setDisconnected(state !== 'live')
      if (state === 'denied') { denied = true; setStale(true); setBlocked(true); onDenied.current?.() }
      if (state === 'retrying') { pending = true; schedule(Math.min(30_000, 1000 * 2 ** Math.min(attempts, 5))) }
    })
    const visible = () => { if (document.visibilityState !== 'hidden' && pending) schedule(0) }
    document.addEventListener('visibilitychange', visible)
    return () => {
      lifetime.abort(); clearTimeout(timer); clearTimeout(compatibility)
      document.removeEventListener('visibilitychange', visible)
      acknowledge.current = () => {}; requestRefresh.current = () => {}
    }
  }, [caseId, connectionGeneration])
  return { stale, disconnected, blocked, updateAvailable, refresh: () => requestRefresh.current(), retry: () => { setBlocked(false); reconnect(value => value + 1) } }
}
