import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import type { AuthoringKind } from '../../../../flowable-shared-components/src/api/authoringTypes'
import { followModuleChanges } from '../../../../flowable-shared-components/src/platform/live'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'

export const catalogueKeys = { WORKFLOW: ['workflow-catalogue'], DECISION: ['decision-catalogue'] } as const
export const catalogueDraftKeys = { WORKFLOW: ['workflow-personal-summaries'], DECISION: ['decision-personal-summaries'] } as const
export const cataloguePublicationKey = (kind: AuthoringKind) => ['awaiting-publication', kind] as const
export const catalogueRefreshOptions = { refetchInterval: 60000, refetchIntervalInBackground: false, refetchOnWindowFocus: false, retry: 1 } as const
export const catalogueReadSignal = (signal: AbortSignal) => AbortSignal.any([signal, AbortSignal.timeout(20000)])

/** One definition-only feed per mounted catalogue. Reads retain their own authorization. */
export function useAuthoringCatalogueUpdates(kind: AuthoringKind) {
  const client = useQueryClient()
  const canSubscribe = workflowPlatformRuntime().roles.some(role =>
    ['workflow-editor', 'workflow-publisher', 'decision-editor', 'decision-publisher'].includes(role))
  useEffect(() => {
    const lifetime = new AbortController()
    const keys = [catalogueKeys[kind], catalogueDraftKeys[kind], cataloguePublicationKey(kind)]
    let pending = false
    let refreshing = false
    const hidden = () => document.visibilityState === 'hidden'
    async function flush() {
      if (refreshing || hidden()) return
      refreshing = true
      try {
        while (pending && !lifetime.signal.aborted && !hidden()) {
          pending = false
          // Do not let a read started before this event swallow the new change.
          const alreadyReading = keys.some(queryKey => client.isFetching({ queryKey }) > 0)
          await Promise.allSettled(keys.map(queryKey => client.invalidateQueries({ queryKey }, { cancelRefetch: false })))
          if (alreadyReading) pending = true
        }
      } finally { refreshing = false }
    }
    const refresh = () => {
      if (lifetime.signal.aborted) return
      pending = true
      void flush()
    }
    const visible = () => { if (!hidden()) refresh() }
    document.addEventListener('visibilitychange', visible)
    if (canSubscribe) void followModuleChanges('workflow', 'kind=authoring', lifetime.signal, refresh)
    return () => {
      pending = false
      lifetime.abort()
      document.removeEventListener('visibilitychange', visible)
    }
  }, [client, kind, canSubscribe])
}
