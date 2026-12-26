import { useState } from 'react'
import { awaitingPublicationStatus } from '../../../../flowable-shared-components/src/components/awaitingPublicationStatus'
import { Link } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { DecisionDefinition } from '../../../../flowable-shared-components/src/api/types'
import { CatalogSearch, type CatalogFilters } from '../components/CatalogSearch'
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { personalSummaries } from './authoringSummaries'
import { catalogueKeys, catalogueDraftKeys, catalogueRefreshOptions, catalogueReadSignal, useAuthoringCatalogueUpdates } from './useAuthoringCatalogueUpdates'
import { publicationDraftsPath, useAwaitingPublication } from './awaitingPublication'

export function DecisionsPage() {
  const [client] = useState(() => new QueryClient())
  return <QueryClientProvider client={client}><DecisionsContent /></QueryClientProvider>
}
function DecisionsContent() {
  const canEdit = workflowPlatformRuntime().roles.includes('decision-editor')
  const publication = useAwaitingPublication('DECISION')
  const myDrafts = useQuery({ queryKey: catalogueDraftKeys.DECISION, enabled: canEdit, queryFn: ({ signal }) => personalSummaries('DECISION', catalogueReadSignal(signal)), ...catalogueRefreshOptions })
  useAuthoringCatalogueUpdates('DECISION')
  const baseStatus = (decision: DecisionDefinition) => {
    const mine = myDrafts.data?.get(decision.id)
    return mine ? mine.staleBase || mine.baseVersion < (decision.latestPublishedVersion ?? 0) ? 'Outdated' : mine.state : (decision.latestDraftVersion ? 'DRAFT' : decision.status)
  }
  const [search, setSearch] = useState<CatalogFilters>({ name: '', status: '' })
  const [error, setError] = useState('')
  const catalogue = useQuery({ queryKey: catalogueKeys.DECISION, queryFn: ({ signal }) => api.listDecisions(signal), ...catalogueRefreshOptions })
  const decisions = catalogue.data ?? []
  const status = (decision: DecisionDefinition) => {
    const base = baseStatus(decision)
    return publication.counts.has(decision.id) || base === 'SUBMITTED' ? awaitingPublicationStatus : base
  }
  const publicationUnknown = publication.canPublish && !publication.hasData
  const waitingForPublicationData = publicationUnknown && search.status === awaitingPublicationStatus
  const statuses = [...new Set([
    ...decisions.map(status), ...(publicationUnknown ? [awaitingPublicationStatus] : []),
  ])].sort()
  const statusRank = (decision: DecisionDefinition) => baseStatus(decision) === 'DRAFT' ? 0 : baseStatus(decision) === 'PUBLISHED' ? 2 : 1
  const visibleDecisions = decisions.filter((decision) => decision.name.toLowerCase().includes(search.name)
    && (!search.status || status(decision) === search.status))
    .sort((a, b) => Number(publication.counts.has(b.id)) - Number(publication.counts.has(a.id)) || statusRank(a) - statusRank(b))
  async function deleteDecision(decision: DecisionDefinition) {
    if (decision.latestPublishedVersion) return
    if (!window.confirm(`Permanently delete draft decision "${decision.name}"?`)) return
    setError('')
    try { await api.deleteDecision(decision.id); await catalogue.refetch() }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Could not delete decision') }
  }
  return <main className="page responsive-page decisions-page">
    <div className="page-heading"><div><div className="eyebrow">Decision management</div><h1>Decisions</h1><p>Design, version and publish reusable DMN Decision Tables.</p></div>
      {(canEdit || publication.canPublish) && <div className="heading-actions">
        {publication.canPublish && <Link className="primary-button" to="/workflow/decisions/review">Awaiting Publication{publication.hasData && !publication.query.isError && ` (${publication.total})`}</Link>}
        {canEdit && <Link className="primary-button" to="/workflow/decisions/new">Create decision</Link>}
      </div>}
    </div>
    <CatalogSearch nameLabel="Name" statuses={statuses} onSearch={setSearch} preserveStatus />
    {catalogue.isPending && <p role="status">Loading decisions…</p>}
    {waitingForPublicationData && (publication.query.isError
      ? <div className="alert error" role="alert">Submitted drafts could not be loaded. <button type="button" onClick={() => void publication.query.refetch()}>Retry</button></div>
      : <p role="status">Loading submitted drafts…</p>)}

    {catalogue.error && <div className="alert error" role="alert">The decision list could not be refreshed. {decisions.length > 0 && 'Showing the last loaded results. '}<button onClick={() => void catalogue.refetch()}>Retry decision list</button></div>}
    {error && <div className="alert error">{error}</div>}
    {myDrafts.error && <div className="alert error" role="alert">Personal draft status is unavailable. <button onClick={() => void myDrafts.refetch()}>Retry</button></div>}
    <div className="workflow-table responsive-data-list definition-list-table" role="table" aria-label="Decisions" tabIndex={0}>
      <div className="table-row decision-row table-head" role="row"><span>Name</span><span>Status</span><span>Version</span><span /></div>
      {visibleDecisions.map((decision) => {
        const rowStatus = status(decision)
        const canOpenPublished = !canEdit || baseStatus(decision) === 'PUBLISHED'
        const published = canOpenPublished ? decision.latestPublishedVersion : undefined
        const editPath = `/workflow/decisions/${decision.id}/edit`
        return <div className="table-row decision-row" role="row" key={decision.id}>
          <span role="cell" data-label="Name"><strong>{decision.name}</strong><small>{decision.key}</small></span>
          <span role="cell" data-label="Status">{rowStatus}</span>
          <span role="cell" data-label="Version">{[decision.latestPublishedVersion && `Published ${decision.latestPublishedVersion}`, decision.latestDraftVersion && `Draft ${decision.latestDraftVersion}`].filter(Boolean).join(' · ')}</span>
          <span className="row-actions">
            {published ? <Link to={`/workflow/decisions/${decision.id}/versions/${published}?from=decisions`}>Open</Link>
              : canEdit ? <Link to={editPath}>Edit</Link>
                : publication.canPublish && <Link to={publicationDraftsPath('DECISION', decision.id)}>Open</Link>}
            <Link to={`/workflow/decisions/${decision.id}/versions`}>Versions</Link>
            {canEdit && <button className="danger-link" disabled={Boolean(decision.latestPublishedVersion || myDrafts.data?.has(decision.id))} title="Definitions with saved personal history are protected" onClick={() => deleteDecision(decision)}>Delete</button>}
          </span>
        </div>
      })}
      {!waitingForPublicationData && !error && !catalogue.isPending && !catalogue.error && decisions.length === 0 && <div className="empty-state">No decisions yet. Create the Approval Routing decision.</div>}
      {!waitingForPublicationData && !error && decisions.length > 0 && visibleDecisions.length === 0 && <div className="empty-state" role="status">No decisions match your search.</div>}
    </div>
  </main>
}
