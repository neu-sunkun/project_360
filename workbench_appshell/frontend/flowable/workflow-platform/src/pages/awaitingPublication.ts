import { useQuery } from '@tanstack/react-query'
import { authoringApi } from '../../../../flowable-shared-components/src/api/client'
import type { AuthoringKind } from '../../../../flowable-shared-components/src/api/authoringTypes'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { cataloguePublicationKey, catalogueReadSignal, catalogueRefreshOptions } from './useAuthoringCatalogueUpdates'

export const publicationCatalogue = (kind: AuthoringKind) => kind === 'WORKFLOW' ? '/workflow/workflows' : '/workflow/decisions'
export const publicationDraftsPath = (kind: AuthoringKind, id: string) => `${publicationCatalogue(kind)}/${encodeURIComponent(id)}/edit?tab=publish`

export function useAwaitingPublication(kind: AuthoringKind) {
  const canPublish = workflowPlatformRuntime().roles.includes(kind === 'WORKFLOW' ? 'workflow-publisher' : 'decision-publisher')
  const query = useQuery({
    queryKey: cataloguePublicationKey(kind),
    enabled: canPublish,
    queryFn: ({ signal }) => authoringApi.awaitingPublication(kind, catalogueReadSignal(signal)),
    ...catalogueRefreshOptions,
  })
  const hasData = canPublish && query.data !== undefined
  const items = canPublish ? query.data?.items ?? [] : []
  const counts = new Map(items.map(item => [item.definitionId, item.count]))
  return { canPublish, hasData, query, items, counts, total: items.reduce((total, item) => total + item.count, 0) }
}
