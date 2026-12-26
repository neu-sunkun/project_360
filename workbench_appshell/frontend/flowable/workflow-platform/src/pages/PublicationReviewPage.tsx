import { useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { AuthoringKind } from '../../../../flowable-shared-components/src/api/authoringTypes'
import { WorkflowBackLink } from '../components/WorkflowBackLink'
import { publicationCatalogue, publicationDraftsPath, useAwaitingPublication } from './awaitingPublication'
import { useAuthoringCatalogueUpdates } from './useAuthoringCatalogueUpdates'

export function PublicationReviewPage({ kind }: { kind: AuthoringKind }) {
  const [client] = useState(() => new QueryClient())
  return <QueryClientProvider client={client}><PublicationReviewContent kind={kind} /></QueryClientProvider>
}

function PublicationReviewContent({ kind }: { kind: AuthoringKind }) {
  const { canPublish, items, query } = useAwaitingPublication(kind)
  useAuthoringCatalogueUpdates(kind)
  const root = publicationCatalogue(kind)
  if (!canPublish) return <Navigate to={root} replace />
  const rows = items.map(item => ({ item, submittedAt: Date.parse(item.latestSubmittedAt) }))
    .sort((a, b) => (b.submittedAt || 0) - (a.submittedAt || 0))
  return <main className="page responsive-page">
    <div className="page-heading"><div>
      <WorkflowBackLink to={root}>← {kind === 'WORKFLOW' ? 'Workflows' : 'Decisions'}</WorkflowBackLink>
      <h1>Awaiting publication</h1>
    </div></div>
    {query.isPending && <p role="status">Loading submitted drafts…</p>}
    {query.isError && <div className="alert error" role="alert">Submitted drafts could not be loaded. <button type="button" onClick={() => void query.refetch()}>Retry</button></div>}
    {query.isSuccess && rows.length === 0 && <p className="empty-state" role="status">No drafts are waiting for publication.</p>}
    {rows.length > 0 && <div className="workflow-table responsive-data-list definition-list-table" role="table" aria-label="Drafts waiting for publication" tabIndex={0}>
      <div className="table-row table-head" role="row"><span role="columnheader">Name</span><span role="columnheader">Type</span><span role="columnheader">Submitted drafts</span><span role="columnheader">Latest submission</span><span role="columnheader">Action</span></div>
      {rows.map(({ item, submittedAt }) => {
        const type = item.type === 'MAIN' || item.type === 'REUSABLE' || item.type === 'DECISION' ? item.type : null
        return <div className="table-row" role="row" key={item.definitionId}>
          <span role="cell" data-label="Name"><strong>{item.definitionName}</strong></span>
          <span role="cell" data-label="Type"><span className={type ? `badge ${type.toLowerCase()}` : 'badge'}>{type ?? 'Unknown type'}</span></span>
          <span role="cell" data-label="Submitted drafts">{item.count}</span>
          <span role="cell" data-label="Latest submission">{Number.isFinite(submittedAt)
            ? <time dateTime={item.latestSubmittedAt}>{new Date(submittedAt).toLocaleString()}</time> : <span>—</span>}</span>
          <span role="cell" data-label="Action" className="row-actions">
            <Link to={publicationDraftsPath(kind, item.definitionId)} aria-label={`Review ${item.definitionName}`}>Review</Link>
          </span>
        </div>
      })}
    </div>}
  </main>
}
