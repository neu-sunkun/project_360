import { useState } from 'react'
import { awaitingPublicationStatus } from '../../../../flowable-shared-components/src/components/awaitingPublicationStatus'
import { Link, useNavigate } from 'react-router-dom'
import { api } from '../../../../flowable-shared-components/src/api/client'
import type { WorkflowDefinition, WorkflowType } from '../../../../flowable-shared-components/src/api/types'
import { CatalogSearch, type CatalogFilters } from '../components/CatalogSearch'
import './dependencyReview.css'
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { workflowPlatformRuntime } from '../../../../flowable-shared-components/src/platform/runtime'
import { personalSummaries } from './authoringSummaries'
import { catalogueKeys, catalogueDraftKeys, catalogueRefreshOptions, catalogueReadSignal, useAuthoringCatalogueUpdates } from './useAuthoringCatalogueUpdates'
import { publicationDraftsPath, useAwaitingPublication } from './awaitingPublication'

export function WorkflowsPage() {
  const [client] = useState(() => new QueryClient())
  return <QueryClientProvider client={client}><WorkflowsContent /></QueryClientProvider>
}
function WorkflowsContent() {
  const canEdit = workflowPlatformRuntime().roles.includes('workflow-editor')
  const publication = useAwaitingPublication('WORKFLOW')
  const myDrafts = useQuery({ queryKey: catalogueDraftKeys.WORKFLOW, enabled: canEdit, queryFn: ({ signal }) => personalSummaries('WORKFLOW', catalogueReadSignal(signal)), ...catalogueRefreshOptions })
  useAuthoringCatalogueUpdates('WORKFLOW')
  const baseStatus = (workflow: WorkflowDefinition) => {
    const mine = myDrafts.data?.get(workflow.id)
    return mine ? mine.staleBase || mine.baseVersion < (workflow.latestPublishedVersion ?? 0) ? 'Outdated' : mine.needsReview ? 'Needs review' : mine.state === 'SUBMITTED' ? 'Submitted' : 'Draft' : workflowStatus(workflow)
  }
  const navigate = useNavigate()
  const [filter, setFilter] = useState<WorkflowType | ''>('MAIN')
  const [search, setSearch] = useState<CatalogFilters>({ name: '', status: '' })
  const [error, setError] = useState('')
  const [copySource, setCopySource] = useState<WorkflowDefinition | null>(null)
  const [copyName, setCopyName] = useState('')
  const [copying, setCopying] = useState(false)

  const catalogue = useQuery({ queryKey: [...catalogueKeys.WORKFLOW, filter], queryFn: ({ signal }) => api.listWorkflows(filter || undefined, signal), ...catalogueRefreshOptions })
  const workflows = catalogue.data ?? []
  const status = (workflow: WorkflowDefinition) => {
    const base = baseStatus(workflow)
    if (canEdit && myDrafts.data?.has(workflow.id) && (base === 'Needs review' || base === 'Outdated')) return base
    return publication.counts.has(workflow.id) || base === 'Submitted' ? awaitingPublicationStatus : base
  }
  const publicationUnknown = publication.canPublish && !publication.hasData
  const waitingForPublicationData = publicationUnknown && search.status === awaitingPublicationStatus
  const statuses = [...new Set([
    ...workflows.map(status), ...(publicationUnknown ? [awaitingPublicationStatus] : []),
  ])].sort()
  const visibleWorkflows = workflows.filter((workflow) => workflow.name.toLowerCase().includes(search.name)
    && (!search.status || status(workflow) === search.status))
  const rank = (workflow: WorkflowDefinition) => baseStatus(workflow) === 'Needs review' ? 0 : ['Draft', 'Submitted'].includes(baseStatus(workflow)) ? 1 : 2
  visibleWorkflows.sort((a, b) =>
    Number(publication.counts.has(b.id)) - Number(publication.counts.has(a.id)) || rank(a) - rank(b))

  async function deleteWorkflow(workflow: WorkflowDefinition) {
    if (workflow.latestPublishedVersion) return
    if (!window.confirm(`Permanently delete draft workflow "${workflow.name}"?`)) return
    setError('')
    try {
      await api.deleteWorkflow(workflow.id)
      await catalogue.refetch()
    }
    catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not delete workflow')
    }
  }

  function openCopy(workflow: WorkflowDefinition) {
    setError('')
    setCopySource(workflow)
    setCopyName('')
  }

  function closeCopy() {
    if (copying) return
    setCopySource(null)
    setCopyName('')
  }

  async function copyWorkflow(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!copySource || !copyName.trim()) return
    setCopying(true)
    setError('')
    try {
      const copy = await api.copyWorkflow(copySource.id, { name: copyName.trim() })
      setCopySource(null)
      navigate(`/workflow/workflows/${copy.definition.id}/edit`)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not copy workflow')
    } finally {
      setCopying(false)
    }
  }

  return (
    <main className="page responsive-page workflows-page">
      <div className="page-heading">
        <div><div className="eyebrow">Design time</div><h1>Workflows</h1><p>Design, validate and publish executable BPMN processes.</p></div>
        {(canEdit || publication.canPublish) && <div className="heading-actions">
          {publication.canPublish && <Link className="primary-button" to="/workflow/workflows/review">Awaiting Publication{publication.hasData && !publication.query.isError && ` (${publication.total})`}</Link>}
          {canEdit && <Link className="primary-button" to="/workflow/workflows/new">Create workflow</Link>}
        </div>}
      </div>
      <fieldset className='filter-bar'>
        <legend className='sr-only'>workflow type filter</legend>
        {(['', 'MAIN', 'REUSABLE'] as const).map((value) => (<button className={ filter === value ? 'selected' : 'link-button' } key={ value || 'ALL' } onClick={() => setFilter(value)}>
          {value || 'ALL'}
        </button>
      ))}
      </fieldset>
      <CatalogSearch nameLabel="Workflow Name" statuses={statuses} onSearch={setSearch} preserveStatus />
      {catalogue.isPending && <p role="status">Loading workflows…</p>}
      {waitingForPublicationData && (publication.query.isError
        ? <div className="alert error" role="alert">Submitted drafts could not be loaded. <button type="button" onClick={() => void publication.query.refetch()}>Retry</button></div>
        : <p role="status">Loading submitted drafts…</p>)}

      {catalogue.error && <div className="alert error" role="alert">The workflow list could not be refreshed. {workflows.length > 0 && 'Showing the last loaded results. '}<button onClick={() => void catalogue.refetch()}>Retry workflow list</button></div>}
      {error && <div className="alert error">{error}</div>}
      {myDrafts.error && <div className="alert error" role="alert">Personal draft status is unavailable. <button onClick={() => void myDrafts.refetch()}>Retry</button></div>}
      <div className="workflow-table responsive-data-list definition-list-table" role="table" aria-label="Workflows" tabIndex={0}>
        <div className="table-row table-head" role="row"><span>Name</span><span>Type</span><span>Status</span><span>Version</span><span /></div>
        {visibleWorkflows.map((workflow) => {
          const rowStatus = status(workflow)
          const canOpenPublished = !canEdit || baseStatus(workflow) === 'Published'
          const published = canOpenPublished ? workflow.latestPublishedVersion : undefined
          const editPath = `/workflow/workflows/${workflow.id}/edit`
          return (
            <div className="table-row" role="row" key={workflow.id}>
              <span role="cell" data-label="Name"><strong>{workflow.name}</strong><small>{workflow.key}</small></span>
              <span role="cell" data-label="Type"><span className={`badge ${workflow.workflowType.toLowerCase()}`}>{workflow.workflowType}</span></span>
              <span role="cell" data-label="Status"><span>
                {rowStatus === 'Needs review' ? <strong className="needs-review-status">{rowStatus}</strong> : rowStatus}
              </span></span>
              <span role="cell" data-label="Version">{[workflow.latestPublishedVersion && `Published ${workflow.latestPublishedVersion}`, workflow.latestDraftVersion && `Draft ${workflow.latestDraftVersion}`].filter(Boolean).join(' · ')}</span>
              <span className="row-actions">
                {published ? <Link to={`/workflow/workflows/${workflow.id}/versions/${published}?from=workflows`}>Open</Link>
                  : canEdit ? <Link to={editPath}>Edit</Link>
                    : publication.canPublish && <Link to={publicationDraftsPath('WORKFLOW', workflow.id)}>Open</Link>}
                <Link to={`/workflow/workflows/${workflow.id}/versions`}>Versions</Link>
                {canEdit && <>
                  <button type="button" className="text-button" aria-label={`Copy ${workflow.name}`} onClick={() => openCopy(workflow)}>Copy</button>
                  <button type="button" className="danger-link" disabled={Boolean(workflow.latestPublishedVersion || myDrafts.data?.has(workflow.id))} title="Definitions with saved personal history are protected" onClick={() => deleteWorkflow(workflow)}>Delete</button>
                </>}
              </span>
            </div>
          )
        })}
        {!waitingForPublicationData && !error && !catalogue.isPending && !catalogue.error && workflows.length === 0 && <div className="empty-state">No workflows yet. Start with a reusable approval flow.</div>}
        {!waitingForPublicationData && !error && workflows.length > 0 && visibleWorkflows.length === 0 && <div className="empty-state" role="status">No workflows match your search.</div>}
      </div>
      {copySource && (
        <div className="modal-backdrop" onMouseDown={(event) => event.target === event.currentTarget && closeCopy()}>
          <section className="copy-workflow-dialog" role="dialog" aria-modal="true" aria-labelledby="copy-workflow-title">
            <div className="eyebrow">{copySource.workflowType} workflow</div>
            <h2 id="copy-workflow-title">Copy {copySource.name}</h2>
            <p>The copy will be a separate version 1 draft. The original workflow will not change.</p>
            {error && <div className="alert error">{error}</div>}
            <form onSubmit={copyWorkflow}>
              <label>
                New workflow name
                <input autoFocus required maxLength={200} value={copyName} onChange={(event) => setCopyName(event.target.value)} placeholder={`${copySource.name} Copy`} />
              </label>
              <div className="dialog-actions">
                <button type="button" onClick={closeCopy} disabled={copying}>Cancel</button>
                <button type="submit" className="primary-button" disabled={copying || !copyName.trim()}>{copying ? 'Copying…' : 'Copy workflow'}</button>
              </div>
            </form>
          </section>
        </div>
      )}
    </main>
  )
}

function workflowStatus(workflow: WorkflowDefinition) {
  if (workflow.needsReview) return 'Needs review'
  if (workflow.latestDraftVersion || workflow.status === 'DRAFT') return 'Draft'
  return workflow.status === 'PUBLISHED' ? 'Published' : workflow.status
}
