import { authoringApi } from '../../../../flowable-shared-components/src/api/client'
import type { AuthoringKind, PersonalSummary } from '../../../../flowable-shared-components/src/api/authoringTypes'

/** Small owner-scoped projections, paged at the API; no XML or other users' drafts are fetched. */
export async function personalSummaries(kind: AuthoringKind, signal?: AbortSignal) {
  const summaries = new Map<string, PersonalSummary>()
  for (let page = 0; ; page++) {
    const result = await authoringApi.owned(kind, page, true, signal)
    for (const item of result.items) summaries.set(item.definitionId, item)
    if ((page + 1) * result.size >= result.totalElements) return summaries
  }
}
