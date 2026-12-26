import { useEffect, useRef } from 'react'
import { followModuleChanges } from '../platform/live'

/** Live invalidations plus visible-page recovery; preserve server paging. */
export function useStatusRefresh(refresh: () => Promise<void>, busy = false, options: { source?: 'workflow' | 'cases'; processInstanceId?: string; caseIds?: string; enabled?: boolean } = {}) {
  const latest = useRef(refresh)
  const working = useRef(busy)
  useEffect(() => { latest.current = refresh; working.current = busy }, [refresh, busy])
  const source = options.source ?? 'workflow'
  const enabled = options.enabled !== false
  const params = options.caseIds ? 'caseIds=' + encodeURIComponent(options.caseIds) : options.processInstanceId ? 'processInstanceId=' + encodeURIComponent(options.processInstanceId) : ''
  useEffect(() => {
    if (!enabled) return
    const lifetime = new AbortController()
    let running = false
    let queued = false
    let timer: ReturnType<typeof setTimeout> | undefined
    const update = async () => {
      if (running || working.current || document.visibilityState === 'hidden') {
        queued = true
        if (!running && document.visibilityState !== 'hidden') timer = setTimeout(() => void update(), 250)
        return
      }
      running = true
      queued = false
      try { await latest.current() } finally { running = false; if (queued && !lifetime.signal.aborted) timer = setTimeout(() => void update(), 250) }
    }
    const changed = () => { clearTimeout(timer); timer = setTimeout(() => void update(), 150) }
    void followModuleChanges(source, params, lifetime.signal, changed)
    const fallback = window.setInterval(() => void update(), 60_000)
    window.addEventListener('focus', update)
    const visible = () => { if (document.visibilityState !== 'hidden') void update() }
    document.addEventListener('visibilitychange', visible)
    return () => { lifetime.abort(); clearTimeout(timer); window.clearInterval(fallback); window.removeEventListener('focus', update); document.removeEventListener('visibilitychange', visible) }
  }, [source, params, enabled])
}
