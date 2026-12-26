import { useEffect, useState, type ReactNode } from 'react'
import { useQuery } from '@tanstack/react-query'
import type { StructuredApi, StructuredDraft } from '../api/structuredAuthoring'
import { DirectoryUserName, DirectoryUserNames } from './DirectoryUserName'
import { StructuredPagination, StructuredTableLabel, useStructuredAuthoringAccess } from './StructuredAuthoringWorkspace'

function useCandidates<T>(api: StructuredApi<T>, page: number, enabled: boolean) {
  return useQuery({
    queryKey: ['structured-candidates', api.cacheKey(), page],
    queryFn: ({ signal }) => api.candidates(page, signal),
    enabled,
  })
}

export function useStructuredAwaitingCount<T>(api: StructuredApi<T>, enabled = true) {
  const access = useStructuredAuthoringAccess(api)
  const canPublish = access.data?.publisher === true
  const first = useCandidates(api, 0, canPublish && enabled)
  const totalPages = first.data?.totalPages ?? 0
  const scope = api.cacheKey()
  const remaining = useQuery<Set<string>>({
    queryKey: ['structured-catalogue-candidate-keys', scope, first.dataUpdatedAt],
    enabled: canPublish && enabled && totalPages > 1,
    placeholderData: (previous, query) => query?.queryKey[1] === scope ? previous : undefined,
    gcTime: 0,
    queryFn: async ({ signal }) => {
      const keys = new Set<string>()
      // shortcut: read each candidate page until the API exposes all submitted resource keys in one response.
      for (let page = 1; page < totalPages; page++) {
        for (const key of submittedKeys((await api.candidates(page, signal)).items)) keys.add(key)
      }
      return keys
    },
  })
  const additionalKeys = totalPages <= 1 ? [] : remaining.isError ? undefined : remaining.data
  return {
    canPublish,
    total: canPublish && !first.isError ? first.data?.totalElements : undefined,
    keys: canPublish && first.data && additionalKeys
      ? new Set([...submittedKeys(first.data.items), ...additionalKeys])
      : undefined,
  }
}

function submittedKeys(drafts: StructuredDraft[]) {
  return drafts.filter(draft => draft.state === 'SUBMITTED').map(draft => draft.resourceKey)
}

export function StructuredAwaitingPublication<T>({ api, resourceLabel, onReview, onBack,
  renderUserName = id => <DirectoryUserName id={id} hideId />,
}: {
  api: StructuredApi<T>; resourceLabel: string; onReview(draft: StructuredDraft): void; onBack(): void
  renderUserName?(id: string): ReactNode
}) {
  const access = useStructuredAuthoringAccess(api)
  const [page, setPage] = useState(0)
  const candidates = useCandidates(api, page, access.data?.publisher === true)
  const totalPages = candidates.data?.totalPages
  useEffect(() => {
    if (access.data && !access.data.publisher) onBack()
  }, [access.data, onBack])
  useEffect(() => {
    if (totalPages !== undefined && page >= totalPages && page > 0) setPage(Math.max(0, totalPages - 1))
  }, [page, totalPages])

  if (access.isPending) return <p role="status">Checking authoring permissions…</p>
  if (access.isError && !access.data) return <p><button type="button" onClick={() => void access.refetch()}>Retry permissions</button> <button type="button" onClick={onBack}>Back to catalogue</button></p>
  if (!access.data?.publisher) return null
  const drafts = candidates.data?.items ?? []
  return <section className="structured-authoring">
    <header className="structured-heading">
      <div><h1>Awaiting publication</h1></div>
      <button type="button" className="structured-control link-button" onClick={onBack}>Back to catalogue</button>
    </header>
    {candidates.isPending && <p role="status">Loading submitted drafts…</p>}
    {candidates.isError && <p className="structured-error" role="alert">Submitted drafts could not be loaded. <button type="button" onClick={() => void candidates.refetch()}>Retry</button></p>}
    {candidates.isSuccess && drafts.length === 0 && page === 0 && <p className="structured-empty" role="status">No drafts are waiting for publication.</p>}
    {drafts.length > 0 && <DirectoryUserNames><div className="structured-table-frame">
      <table className="structured-table" aria-label="Drafts waiting for publication" role="table">
        <thead role="rowgroup"><tr role="row">{[resourceLabel, 'Owner', 'Submitted', 'Action'].map(label =>
          <th key={label} role="columnheader" scope="col">{label}</th>)}</tr></thead>
        <tbody role="rowgroup">{drafts.map(draft => {
          const submittedAt = Date.parse(draft.updatedAt)
          return <tr key={draft.id} role="row">
            <th role="rowheader" scope="row">{draft.resourceKey}</th>
            <td role="cell"><StructuredTableLabel>Owner</StructuredTableLabel>{renderUserName(draft.owner)}</td>
            <td role="cell"><StructuredTableLabel>Submitted</StructuredTableLabel>{Number.isFinite(submittedAt)
              ? <time dateTime={draft.updatedAt}>{new Date(submittedAt).toLocaleString()}</time> : <span>—</span>}</td>
            <td role="cell">
              <button type="button" className="structured-control link-button" aria-label={`Review ${draft.resourceKey}`}
                onClick={() => onReview(draft)}>Review</button>
            </td>
          </tr>
        })}</tbody>
      </table>
    </div></DirectoryUserNames>}
    <StructuredPagination label="submitted drafts" page={page} data={candidates.data} busy={candidates.isFetching} onPage={setPage} />
  </section>
}
